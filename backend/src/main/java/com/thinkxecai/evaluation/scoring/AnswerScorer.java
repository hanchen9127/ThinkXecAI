package com.thinkxecai.evaluation.scoring;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.common.FailureReason;
import com.thinkxecai.converter.ChatMessageConverter;
import com.thinkxecai.datatool.DataTool;
import com.thinkxecai.mapper.ChatMessageMapper;
import com.thinkxecai.mapper.EvalCaseMapper;
import com.thinkxecai.mapper.EvalScoringMapper;
import com.thinkxecai.model.AgentCaseOutcome;
import com.thinkxecai.model.ChatMessageRole;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.ToolFailureKind;
import com.thinkxecai.model.ToolResponseMetadata;
import com.thinkxecai.model.dto.ChatMessageDTO;
import com.thinkxecai.model.entity.EvalAgentCaseEntity;
import com.thinkxecai.model.entity.EvalAnswerScoreEntity;
import com.thinkxecai.model.entity.EvalCaseEntity;
import com.thinkxecai.model.entity.EvalVerdictEntity;
import com.thinkxecai.service.RetrievalLogService;
import jakarta.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Scores a completed Agentic run's cases (ADR 099), on the run executor's thread, from what the run stored: each case's
 * session and retrieval log. The agent is never asked again. A case that did not fail is scored by rule; one that ended
 * with an answer is judged too, and its required statements are checked by word overlap. Each case is stored with the
 * scoring's count in one transaction, so a scoring that ends early keeps the cases it scored and can go on with the
 * others. A stop ends it before the next case; a judge that does not answer fails it, naming the case.
 */
@Slf4j
@Component
public class AnswerScorer {

    private static final Set<String> ANSWERS = Set.of(AgentCaseOutcome.ANSWERED.name(),
            AgentCaseOutcome.TERMINATED.name());

    private final Judge judge;
    private final EvalScoringMapper scoringMapper;
    private final EvalCaseMapper caseMapper;
    private final ChatMessageMapper messageMapper;
    private final ChatMessageConverter messageConverter;
    private final RetrievalLogService retrievalLog;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transaction;

    /**
     * What a scoring reads, decided when it was started or resumed.
     *
     * @param searchToolByKb each knowledge base of the run's dataset, with its corpus's search tool
     * @param supportKbs     the support cases' knowledge bases; null when no support corpus is set
     * @param dataTools      the data tools of the packs the run's agent used
     */
    public record Plan(UUID scoringId, UUID runId, Map<UUID, String> searchToolByKb, @Nullable Set<UUID> supportKbs,
                       List<DataTool> dataTools) {
    }

    public AnswerScorer(Judge judge, EvalScoringMapper scoringMapper, EvalCaseMapper caseMapper,
                        ChatMessageMapper messageMapper, ChatMessageConverter messageConverter,
                        RetrievalLogService retrievalLog, ObjectMapper objectMapper,
                        PlatformTransactionManager transactionManager) {
        this.judge = judge;
        this.scoringMapper = scoringMapper;
        this.caseMapper = caseMapper;
        this.messageMapper = messageMapper;
        this.messageConverter = messageConverter;
        this.retrievalLog = retrievalLog;
        this.objectMapper = objectMapper;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** Scores the cases left: COMPLETED, FAILED with the reason, or STOPPED once {@code stopRequested} says so. */
    public void run(Plan plan, BooleanSupplier stopRequested) {
        Map<String, String> operations = Trajectory.operations(plan.dataTools());
        for (EvalAgentCaseEntity agentCase : scoringMapper.listCasesToScore(plan.scoringId(), plan.runId())) {
            if (stopRequested.getAsBoolean()) {
                scoringMapper.stop(plan.scoringId());
                return;
            }
            EvalCaseEntity evalCase = caseMapper.selectById(agentCase.getCaseId());
            String name = evalCase == null ? agentCase.getCaseId().toString() : evalCase.getExternalId();
            try {
                score(plan, operations, agentCase, evalCase);
            } catch (RuntimeException e) {
                log.warn("Scoring {} failed at case {}", plan.scoringId(), name, e);
                scoringMapper.fail(plan.scoringId(), "Case " + name + ": " + FailureReason.of(e));
                return;
            }
        }
        scoringMapper.complete(plan.scoringId());
    }

    /**
     * What a scored case shows the second judge, read again from what the run stored.
     *
     * @param required    the case's required statements, by position
     * @param forbidden   its forbidden statements, by position
     * @param answer      the run's answer; null when it has none
     * @param toolResults what its knowledge and data tool calls returned, oldest first
     */
    public record Shown(String question, List<String> required, List<String> forbidden, @Nullable String answer,
                        List<String> toolResults) {
    }

    /** {@link Shown} for one case of the plan's run; null when the case or its session is gone. */
    @Nullable
    public Shown show(Plan plan, UUID caseId) {
        EvalCaseEntity evalCase = caseMapper.selectById(caseId);
        UUID session = scoringMapper.selectSessionId(plan.runId(), caseId);
        if (evalCase == null || session == null) {
            return null;
        }
        List<ChatMessageDTO> messages = messageMapper.listBySessionId(session).stream()
                .map(messageConverter::toDTO).toList();
        Trajectory.Expected expected = new Trajectory.Expected(List.of(), List.of(), plan.searchToolByKb(), null,
                Trajectory.operations(plan.dataTools()));
        return new Shown(evalCase.getQuestion(), texts(evalCase.getRequiredAssertions()),
                texts(evalCase.getNegativeAssertions()), answer(messages), toolResults(expected, messages));
    }

    private void score(Plan plan, Map<String, String> operations, EvalAgentCaseEntity agentCase,
                       @Nullable EvalCaseEntity evalCase) {
        if (evalCase == null) {
            throw new IllegalStateException("the case was deleted");
        }
        if (agentCase.getSessionId() == null) {
            throw new IllegalStateException("the case's session was deleted");
        }
        List<ChatMessageDTO> messages = messageMapper.listBySessionId(agentCase.getSessionId()).stream()
                .map(messageConverter::toDTO).toList();
        List<RetrievalLogEntry> log = retrievalLog.listBySession(agentCase.getSessionId());
        Trajectory.Expected expected = new Trajectory.Expected(texts(evalCase.getRequiredTools()),
                Hop.parse(evalCase.getExpectedHops()), plan.searchToolByKb(), plan.supportKbs(), operations);
        String answer = ANSWERS.contains(agentCase.getOutcome()) ? answer(messages) : null;
        Trajectory trajectory = Trajectory.of(expected, messages, log, answer != null);

        EvalAnswerScoreEntity.EvalAnswerScoreEntityBuilder row = EvalAnswerScoreEntity.builder()
                .scoringId(plan.scoringId()).caseId(evalCase.getId()).answered(answer != null)
                .toolsUsed(json(trajectory.tools())).steps(json(trajectory.steps()))
                .callsWasted(json(trajectory.calls())).onlySupportCases(trajectory.onlySupportCases());
        List<EvalVerdictEntity> verdicts = new ArrayList<>();
        int calls = 0;
        Long tokens = null;
        if (answer != null) {
            List<String> required = texts(evalCase.getRequiredAssertions());
            List<String> forbidden = texts(evalCase.getNegativeAssertions());
            Judgement judgement = judge.judge(new Judge.Answer(evalCase.getQuestion(), answer, required, forbidden,
                    toolResults(expected, messages)));
            calls = judgement.calls();
            tokens = judgement.tokens() == null ? null : judgement.tokens().longValue();
            for (int i = 0; i < required.size(); i++) {
                verdicts.add(statement(plan, evalCase, EvalVerdictEntity.Kind.REQUIRED, i, judgement.required().get(i),
                        WordOverlap.supports(answer, required.get(i))));
            }
            for (int i = 0; i < forbidden.size(); i++) {
                verdicts.add(statement(plan, evalCase, EvalVerdictEntity.Kind.FORBIDDEN, i,
                        judgement.forbidden().get(i), null));
            }
            if (judgement.claims() == null) {
                verdicts.add(waitingScore(plan, evalCase, EvalVerdictEntity.Kind.RELEVANCY));
            }
            if (judgement.faithfulnessWaits()) {
                verdicts.add(waitingScore(plan, evalCase, EvalVerdictEntity.Kind.FAITHFULNESS));
            }
            row.claims(judgement.claims() == null ? null : json(judgement.claims()))
                    .faithfulness(json(judgement.faithfulness()))
                    .relevancy(json(judgement.relevancy()));
        }
        EvalAnswerScoreEntity score = row.build();
        int judgeCalls = calls;
        Long judgeTokens = tokens;
        transaction.executeWithoutResult(status -> {
            scoringMapper.insertAnswerScore(score);
            verdicts.forEach(scoringMapper::insertVerdict);
            scoringMapper.countCaseDone(plan.scoringId(), judgeCalls, judgeTokens);
        });
    }

    /**
     * A statement's verdict. The judge's stands unless it gave none, or word overlap disagrees on a required
     * statement: then it waits for the second judge.
     *
     * @param overlap word overlap's, for a required statement; null for a forbidden one
     */
    private EvalVerdictEntity statement(Plan plan, EvalCaseEntity evalCase, EvalVerdictEntity.Kind kind, int position,
                                        Judgement.Verdict verdict, @Nullable Boolean overlap) {
        boolean settled = !verdict.waits() && (overlap == null || overlap.equals(verdict.holds()));
        return EvalVerdictEntity.builder()
                .scoringId(plan.scoringId()).caseId(evalCase.getId()).kind(kind.name()).position(position)
                .judgeVerdict(verdict.holds()).judgeReason(verdict.reason()).overlap(overlap)
                .verdict(settled ? json(Map.of("holds", verdict.holds())) : null)
                .reason(settled ? verdict.reason() : null)
                .decidedBy(settled ? judge.model() : null)
                .build();
    }

    private static EvalVerdictEntity waitingScore(Plan plan, EvalCaseEntity evalCase, EvalVerdictEntity.Kind kind) {
        return EvalVerdictEntity.builder()
                .scoringId(plan.scoringId()).caseId(evalCase.getId()).kind(kind.name()).position(0).build();
    }

    /** The run's answer: its last reply with text that is not a question to the user. */
    @Nullable
    static String answer(List<ChatMessageDTO> messages) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            ChatMessageDTO message = messages.get(i);
            boolean question = message.getMetadata() != null && message.getMetadata().askUser() != null;
            if (message.getRole() == ChatMessageRole.ASSISTANT && !question && message.getContent() != null
                    && !message.getContent().isBlank()) {
                return message.getContent();
            }
        }
        return null;
    }

    /**
     * What the session's knowledge and data tool calls returned, as the agent read it, oldest first: a call that failed
     * returned nothing, and one cut at a cap keeps the rows it has.
     */
    static List<String> toolResults(Trajectory.Expected expected, List<ChatMessageDTO> messages) {
        List<String> results = new ArrayList<>();
        for (ChatMessageDTO message : messages) {
            ToolResponseMetadata response = message.getMetadata() == null ? null : message.getMetadata().toolResponse();
            if (message.getRole() == ChatMessageRole.TOOL && response != null
                    && Trajectory.retrieves(expected, response.name())
                    && (response.failure() == null || response.failure() == ToolFailureKind.TRUNCATED)) {
                results.add(message.getContent());
            }
        }
        return results;
    }

    /** A JSON list's texts: strings as they are, objects by their {@code text}. */
    private List<String> texts(String json) {
        JsonNode list;
        try {
            list = objectMapper.readTree(json == null ? "[]" : json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("A case's stored list is not JSON", e);
        }
        List<String> texts = new ArrayList<>();
        for (JsonNode entry : list) {
            texts.add(entry.isTextual() ? entry.asText() : entry.path("text").asText());
        }
        return texts;
    }

    @Nullable
    private String json(@Nullable Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

}
