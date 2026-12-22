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
import com.thinkxecai.rag.retrieval.RetrievedChunk;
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
 * Scores a completed agent run's cases (ADR 099, 100), on the run executor's thread, from what the run stored: each
 * case's session and retrieval log. An answer is its conversation's last reply, and what it was given is that of all
 * its turns: an Agentic case's tool results, a Naive or Hybrid case's retrieved sections. A Naive or Hybrid case's
 * retrieval is fixed, so its trajectory is not measured: no tools, steps, wasted calls or support-case flag. The
 * agent is never asked again and no model is called. A case that did not fail is scored
 * by rule; one that ended with an answer gets a row for each of its statements, its required ones checked by word
 * overlap, and waits for a judge outside the application. Each case is stored with the scoring's count in one
 * transaction, so a scoring that ends early keeps the cases it scored and can go on with the others. A stop ends it
 * before the next case; a case that cannot be scored fails it, naming the case.
 */
@Slf4j
@Component
public class AnswerScorer {

    private static final Set<String> ANSWERS = Set.of(AgentCaseOutcome.ANSWERED.name(),
            AgentCaseOutcome.TERMINATED.name());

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
     * @param fixedPipeline  whether the run's agent is Naive or Hybrid: its retrieval is fixed, so no trajectory is
     *                       measured
     */
    public record Plan(UUID scoringId, UUID runId, Map<UUID, String> searchToolByKb, @Nullable Set<UUID> supportKbs,
                       List<DataTool> dataTools, boolean fixedPipeline) {
    }

    public AnswerScorer(EvalScoringMapper scoringMapper, EvalCaseMapper caseMapper,
                        ChatMessageMapper messageMapper, ChatMessageConverter messageConverter,
                        RetrievalLogService retrievalLog, ObjectMapper objectMapper,
                        PlatformTransactionManager transactionManager) {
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
     * What a scored case shows its judges, read again from what the run stored.
     *
     * @param required    the case's required statements, by position
     * @param forbidden   its forbidden statements, by position
     * @param answer      the run's answer; null when it has none
     * @param toolResults what its knowledge and data tool calls returned, oldest first; for a Naive or Hybrid case,
     *                    each section its retrievals returned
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
        List<String> given = plan.fixedPipeline() ? sections(retrievalLog.listBySession(session))
                : toolResults(expected, messages);
        return new Shown(evalCase.getQuestion(), texts(evalCase.getRequiredAssertions()),
                texts(evalCase.getNegativeAssertions()), answer(messages), given);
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

        EvalAnswerScoreEntity.EvalAnswerScoreEntityBuilder row = EvalAnswerScoreEntity.builder()
                .scoringId(plan.scoringId()).caseId(evalCase.getId()).answered(answer != null);
        if (!plan.fixedPipeline()) {
            Trajectory trajectory = Trajectory.of(expected, messages, log, answer != null);
            row.toolsUsed(json(trajectory.tools())).steps(json(trajectory.steps()))
                    .callsWasted(json(trajectory.calls())).onlySupportCases(trajectory.onlySupportCases());
        }
        List<EvalVerdictEntity> verdicts = new ArrayList<>();
        if (answer != null) {
            List<String> required = texts(evalCase.getRequiredAssertions());
            for (int i = 0; i < required.size(); i++) {
                verdicts.add(statement(plan, evalCase, EvalVerdictEntity.Kind.REQUIRED, i,
                        WordOverlap.supports(answer, required.get(i))));
            }
            int forbidden = texts(evalCase.getNegativeAssertions()).size();
            for (int i = 0; i < forbidden; i++) {
                verdicts.add(statement(plan, evalCase, EvalVerdictEntity.Kind.FORBIDDEN, i, null));
            }
        }
        EvalAnswerScoreEntity score = row.build();
        transaction.executeWithoutResult(status -> {
            scoringMapper.insertAnswerScore(score);
            verdicts.forEach(scoringMapper::insertVerdict);
            scoringMapper.countCaseDone(plan.scoringId());
        });
    }

    /**
     * A statement's row before it is judged.
     *
     * @param overlap word overlap's verdict, for a required statement; null for a forbidden one
     */
    private static EvalVerdictEntity statement(Plan plan, EvalCaseEntity evalCase, EvalVerdictEntity.Kind kind,
                                               int position, @Nullable Boolean overlap) {
        return EvalVerdictEntity.builder()
                .scoringId(plan.scoringId()).caseId(evalCase.getId()).kind(kind.name()).position(position)
                .overlap(overlap)
                .build();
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

    /**
     * The sections a Naive or Hybrid case's retrievals returned, oldest first, each as the model was shown it: its
     * title, then its text.
     */
    private static List<String> sections(List<RetrievalLogEntry> log) {
        List<String> sections = new ArrayList<>();
        for (RetrievalLogEntry entry : log) {
            if (entry.kind() == RetrievalLogEntry.Kind.RETRIEVAL) {
                for (RetrievedChunk chunk : entry.chunks()) {
                    sections.add(chunk.title() == null || chunk.title().isBlank() ? chunk.content()
                            : chunk.title() + "\n\n" + chunk.content());
                }
            }
        }
        return sections;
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
