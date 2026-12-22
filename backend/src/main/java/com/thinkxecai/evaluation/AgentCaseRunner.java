package com.thinkxecai.evaluation;

import com.thinkxecai.agent.AgentRunner;
import com.thinkxecai.agent.AgentRuntime;
import com.thinkxecai.agent.tool.RunClock;
import com.thinkxecai.converter.ChatMessageConverter;
import com.thinkxecai.evaluation.conversation.SimulatedUser;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.AgentMapper;
import com.thinkxecai.mapper.ChatMessageMapper;
import com.thinkxecai.mapper.ChatSessionMapper;
import com.thinkxecai.mapper.EvalAgentCaseMapper;
import com.thinkxecai.mapper.EvalResultMapper;
import com.thinkxecai.mapper.EvalRunMapper;
import com.thinkxecai.model.AgentCaseOutcome;
import com.thinkxecai.model.ChatMessageRole;
import com.thinkxecai.model.dto.ChatMessageDTO;
import com.thinkxecai.model.entity.ChatMessageEntity;
import com.thinkxecai.model.entity.ChatSessionEntity;
import com.thinkxecai.model.entity.EvalAgentCaseEntity;
import com.thinkxecai.model.entity.EvalCaseEntity;
import com.thinkxecai.model.entity.EvalResultEntity;
import com.thinkxecai.service.RetrievalLogService;
import jakarta.annotation.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Asks one repeat of one case of an agent evaluation run (ADR 097, ADR 100): its question, in a chat session of its
 * own that belongs to the run, through the same path as a chat's run of the agent's mode. In a case that holds facts
 * back, each time the agent asks the user, the simulated user's reply is posted as the next user message and the agent
 * runs again, until it answers or the case's turns are spent. What the session then holds, over all its turns, is
 * scored and stored with the run's count, in one transaction: the sections its knowledge tools or its fixed retrieval
 * returned, and the records its data tools returned.
 */
@Component
class AgentCaseRunner {

    private final AgentRunner agentRunner;
    private final AgentMapper agentMapper;
    private final ChatSessionMapper sessionMapper;
    private final ChatMessageMapper messageMapper;
    private final ChatMessageConverter messageConverter;
    private final RetrievalLogService retrievalLog;
    private final RankingScorer scorer;
    private final EvalResultMapper resultMapper;
    private final EvalAgentCaseMapper agentCaseMapper;
    private final EvalRunMapper runMapper;
    private final TransactionTemplate transaction;

    /** The session a case is asked in, and its question's message. */
    private record Asked(UUID sessionId, UUID messageId) {
    }

    AgentCaseRunner(AgentRunner agentRunner, AgentMapper agentMapper, ChatSessionMapper sessionMapper,
                      ChatMessageMapper messageMapper, ChatMessageConverter messageConverter,
                      RetrievalLogService retrievalLog, RankingScorer scorer, EvalResultMapper resultMapper,
                      EvalAgentCaseMapper agentCaseMapper, EvalRunMapper runMapper,
                      PlatformTransactionManager transactionManager) {
        this.agentRunner = agentRunner;
        this.agentMapper = agentMapper;
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.messageConverter = messageConverter;
        this.retrievalLog = retrievalLog;
        this.scorer = scorer;
        this.resultMapper = resultMapper;
        this.agentCaseMapper = agentCaseMapper;
        this.runMapper = runMapper;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /**
     * Runs and stores the case. An agent run that fails, or that a tool broke in for good, is the case's result
     * ({@code FAILED} with its reason); anything else that fails, such as the agent having been deleted, is thrown and
     * is the evaluation run's failure.
     *
     * @param repeat   which repeat of the case, from 1
     * @param runStart the clock of a case without a moment of its own
     * @return false when a stop ended the case: nothing of it is kept
     */
    boolean run(EvalRunner.Plan plan, EvalCaseEntity evalCase, int repeat, RunClock runStart,
                BooleanSupplier stopRequested) {
        Asked asked = transaction.execute(status -> ask(plan, evalCase));
        RunClock clock = evalCase.getAsOf() == null ? runStart
                : RunClock.fixed(evalCase.getAsOf().toInstant(), runStart.zone());
        // A case without a script gives every fact in its first message: nobody answers when its agent asks.
        SimulatedUser user = evalCase.getConversation() == null || plan.userKeywords() == null ? null
                : SimulatedUser.of(evalCase.getConversation(), plan.userKeywords());
        UUID message = asked.messageId();
        while (true) {
            AgentRunner.Ending ending = agentRunner.runForEvaluation(plan.agentId(), asked.sessionId(), message,
                    clock, stopRequested);
            // A model call that fails while a stop waits ends the run before the stop is seen: it is stopped all the
            // same.
            if (ending.outcome() == AgentRuntime.Outcome.STOPPED
                    || ending.outcome() == null && stopRequested.getAsBoolean()) {
                sessionMapper.deleteById(asked.sessionId());
                return false;
            }
            if (ending.outcome() != AgentRuntime.Outcome.ASKED_USER || user == null || !user.hasTurnsLeft()) {
                store(plan, evalCase, repeat, asked.sessionId(), ending, user == null ? 0 : user.turns());
                return true;
            }
            if (stopRequested.getAsBoolean()) {
                sessionMapper.deleteById(asked.sessionId());
                return false;
            }
            String reply = user.answer(lastQuestion(asked.sessionId()));
            message = transaction.execute(status -> reply(asked.sessionId(), reply));
        }
    }

    /** What the agent asked: a run that asked the user saved its question as its reply (ADR 096). */
    private String lastQuestion(UUID sessionId) {
        List<ChatMessageEntity> messages = messageMapper.listBySessionId(sessionId);
        for (int i = messages.size() - 1; i >= 0; i--) {
            ChatMessageEntity message = messages.get(i);
            if (ChatMessageRole.ASSISTANT.toJson().equals(message.getRole()) && message.getContent() != null) {
                return message.getContent();
            }
        }
        return "";
    }

    /** Posts the simulated user's reply as the session's next user message. */
    private UUID reply(UUID sessionId, String reply) {
        ChatMessageEntity message = ChatMessageEntity.builder()
                .sessionId(sessionId).role(ChatMessageRole.USER.toJson()).content(reply).build();
        messageMapper.insert(message);
        return message.getId();
    }

    private Asked ask(EvalRunner.Plan plan, EvalCaseEntity evalCase) {
        // FOR SHARE, as for a new chat: the agent cannot be deleted before the session is saved (ADR 037).
        if (agentMapper.selectByIdForShare(plan.agentId()) == null) {
            throw new BizException(404, "the run's agent was deleted");
        }
        ChatSessionEntity session = ChatSessionEntity.builder()
                .agentId(plan.agentId()).title(evalCase.getExternalId()).evalRunId(plan.runId()).build();
        sessionMapper.insert(session);
        ChatMessageEntity question = ChatMessageEntity.builder()
                .sessionId(session.getId()).role(ChatMessageRole.USER.toJson()).content(evalCase.getQuestion()).build();
        messageMapper.insert(question);
        return new Asked(session.getId(), question.getId());
    }

    private void store(EvalRunner.Plan plan, EvalCaseEntity evalCase, int repeat, UUID sessionId,
                       AgentRunner.Ending ending, int turns) {
        List<ChatMessageDTO> messages = messageMapper.listBySessionId(sessionId).stream()
                .map(messageConverter::toDTO).toList();
        AgenticCaseScore score = AgenticCaseScore.of(messages, retrievalLog.listBySession(sessionId), ending.notice());
        String failure = failure(ending, messages);
        boolean failed = failure != null;
        Set<String> expectedRecords = CaseEvidence.records(evalCase);
        EvalAgentCaseEntity row = EvalAgentCaseEntity.builder()
                .runId(plan.runId()).caseId(evalCase.getId()).repeat(repeat).sessionId(sessionId).turns(turns)
                .outcome(failed ? AgentCaseOutcome.FAILED.name() : ending.outcome().name())
                .reason(failure)
                .modelCalls(score.modelCalls()).toolCalls(score.toolCalls())
                .maxPromptTokens(score.maxPromptTokens()).totalTokens(score.totalTokens())
                .toolResultChars(score.toolResultChars())
                .recordsReturned(EvalJson.write(score.records())).recordsRelevant(EvalJson.write(expectedRecords))
                // A failed case is not measured: what it had found by then says nothing about the agent.
                .recordMetrics(failed ? null : json(score.recordScores(expectedRecords)))
                .sectionMetrics(failed ? null : json(score.sectionScores(CaseEvidence.sections(evalCase))))
                .build();
        transaction.executeWithoutResult(status -> {
            agentCaseMapper.insert(row);
            if (!failed) {
                EvalResultEntity result = scorer.result(plan, evalCase, plan.strategies().get(0), score.sections());
                result.setRepeat(repeat);
                resultMapper.insert(result);
            }
            runMapper.countCaseDone(plan.runId());
        });
    }

    /** Why the case is not measured: its run's error, or the tools that broke and never worked again; null when it is. */
    @Nullable
    private static String failure(AgentRunner.Ending ending, List<ChatMessageDTO> messages) {
        if (ending.outcome() == null) {
            return ending.notice();
        }
        Set<String> broken = AgenticCaseScore.brokenTools(messages);
        return broken.isEmpty() ? null : "A tool broke and did not work again: " + String.join(", ", broken) + ".";
    }

    private static String json(Object value) {
        return value == null ? null : EvalJson.write(value);
    }

}
