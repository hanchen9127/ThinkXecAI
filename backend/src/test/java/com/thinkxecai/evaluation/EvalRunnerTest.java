package com.thinkxecai.evaluation;

import com.thinkxecai.agent.RunClockFactory;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.mapper.EvalDatasetMapper;
import com.thinkxecai.mapper.EvalResultMapper;
import com.thinkxecai.mapper.EvalRunMapper;
import com.thinkxecai.model.entity.EvalCaseEntity;
import com.thinkxecai.rag.embedding.EmbeddingIdentitySource;
import com.thinkxecai.rag.retrieval.RetrievalStrategy;
import com.thinkxecai.rag.retrieval.RetrievalStrategyRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.client.ResourceAccessException;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The runner's steps before its first case failing: every collaborator is mocked. */
class EvalRunnerTest {

    private static final UUID RUN = UUID.randomUUID();

    private final RetrievalStrategy naive = mock(RetrievalStrategy.class);
    private final EmbeddingIdentitySource identity = mock(EmbeddingIdentitySource.class);
    private final EvalRunMapper runMapper = mock(EvalRunMapper.class);
    private final EvalResultMapper resultMapper = mock(EvalResultMapper.class);
    private final ChunkMapper chunkMapper = mock(ChunkMapper.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);

    @BeforeEach
    void name() {
        when(naive.name()).thenReturn("naive");
    }

    @Test
    void aRunWhoseInputsCannotBeReadFailsAndRetrievesNothing() {
        when(identity.current()).thenThrow(new ResourceAccessException("I/O error: Connection refused"));

        run();

        assertFailedBeforeTheFirstCase("Failed while reading the embedding identity and chunk counts: "
                + "a service did not answer (is the embedding model running?)");
    }

    // Scenario: The index cannot be rebuilt
    @Test
    void aRunWhoseKeywordIndexCannotBeRebuiltFailsAndRetrievesNothing() {
        doThrow(new CannotAcquireLockException("lock timeout")).when(chunkMapper).rebuildKeywordIndex();

        run();

        assertFailedBeforeTheFirstCase(
                "Failed while rebuilding the keyword index: another operation kept the data locked; try again");
        // The rebuild's lock limit lasts as long as its transaction.
        InOrder order = inOrder(transactions, chunkMapper);
        order.verify(transactions).getTransaction(any());
        order.verify(chunkMapper).rebuildKeywordIndex();
        order.verify(transactions).rollback(any());
    }

    private void run() {
        EvalCaseEntity evalCase = EvalCaseEntity.builder().id(UUID.randomUUID()).externalId("Q-1").question("q")
                .expectedEvidence("{\"documents\": [], \"records\": []}").build();
        new EvalRunner(new RetrievalStrategyRegistry(List.of(naive)), new RankingScorer(List.of()),
                mock(AgentCaseRunner.class), new RunClockFactory(""), identity, runMapper, resultMapper,
                mock(EvalDatasetMapper.class), chunkMapper, transactions)
                .run(new EvalRunner.Plan(RUN, UUID.randomUUID(), List.of(UUID.randomUUID()), List.of(evalCase), null,
                        List.of("naive"), List.of(3), 1, null), () -> false);
    }

    private void assertFailedBeforeTheFirstCase(String reason) {
        verify(runMapper).fail(RUN, reason);
        verify(naive, never()).retrieve(any());
        verifyNoInteractions(resultMapper);
        verify(runMapper, never()).countCaseDone(any());
        verify(runMapper, never()).complete(any());
        verify(runMapper, never()).recordInputs(any(), any(), any());
    }
}
