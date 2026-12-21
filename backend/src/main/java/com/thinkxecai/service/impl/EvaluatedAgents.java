package com.thinkxecai.service.impl;

import com.thinkxecai.converter.AgentConverter;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.AgentMapper;
import com.thinkxecai.mapper.EvalRunMapper;
import com.thinkxecai.model.dto.AgentDTO;
import com.thinkxecai.model.entity.EvalRunEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Keeps an agent as it is while an evaluation run asks its cases of it (ADR 097): every case reads the agent again, so
 * a change would make the later cases measure another agent than the run records. Only a run this backend is working on
 * counts, not a RUNNING row an earlier backend left.
 */
@Component
@RequiredArgsConstructor
class EvaluatedAgents {

    private final BackgroundWork work;
    private final EvalRunMapper runMapper;
    private final AgentMapper agentMapper;
    private final AgentConverter agentConverter;
    private final TransactionTemplate transaction;

    /** Runs {@code change} of the agent in a transaction, or refuses it with 409 while the agent is evaluated. */
    <T> T changeAgent(UUID agentId, Supplier<T> change) {
        return change(agentId::equals,
                "This agent is being evaluated; stop the run or wait until it finishes.", change);
    }

    /**
     * As {@link #changeAgent}, for deleting a knowledge base, which takes it from every agent that lists it, or changing
     * its name or description, which their instructions state.
     */
    <T> T changeKnowledgeBase(UUID kbId, Supplier<T> change) {
        return change(evaluated -> lists(evaluated, kbId),
                "An agent that uses this knowledge base is being evaluated; stop the run or wait until it finishes.",
                change);
    }

    private <T> T change(Predicate<UUID> changesAgent, String refusal, Supplier<T> change) {
        // Committed before a run can start, so a run never reads an agent that is about to change.
        return work.whileNoJobStarts(runId -> {
            EvalRunEntity run = runMapper.selectById(runId);
            if (run != null && run.getAgentId() != null && changesAgent.test(run.getAgentId())) {
                throw new BizException(409, refusal);
            }
        }, () -> transaction.execute(status -> change.get()));
    }

    private boolean lists(UUID agentId, UUID kbId) {
        AgentDTO agent = agentConverter.toDTO(agentMapper.selectById(agentId));
        return agent != null && agent.getAllowedKbs().contains(kbId.toString());
    }

}
