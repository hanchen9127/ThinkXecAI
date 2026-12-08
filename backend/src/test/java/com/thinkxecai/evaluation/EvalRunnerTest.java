package com.thinkxecai.evaluation;

import com.thinkxecai.mapper.EvalDatasetMapper;
import com.thinkxecai.mapper.EvalResultMapper;
import com.thinkxecai.mapper.EvalRunMapper;
import com.thinkxecai.model.entity.EvalCaseEntity;
import com.thinkxecai.rag.embedding.EmbeddingIdentitySource;
import com.thinkxecai.rag.retrieval.RetrievalStrategy;
import com.thinkxecai.rag.retrieval.RetrievalStrategyRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.client.ResourceAccessException;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The runner's first step, recording what the run measures with, failing; every collaborator is mocked. */
class EvalRunnerTest {

    @Test
    void aRunWhoseInputsCannotBeReadFailsAndRetrievesNothing() {
        RetrievalStrategy naive = mock(RetrievalStrategy.class);
        when(naive.name()).thenReturn("naive");
        EmbeddingIdentitySource identity = mock(EmbeddingIdentitySource.class);
        when(identity.current()).thenThrow(new ResourceAccessException("I/O error: Connection refused"));
        EvalRunMapper runMapper = mock(EvalRunMapper.class);
        EvalResultMapper resultMapper = mock(EvalResultMapper.class);
        EvalRunner runner = new EvalRunner(new RetrievalStrategyRegistry(List.of(naive)), List.of(), identity,
                runMapper, resultMapper, mock(EvalDatasetMapper.class), mock(PlatformTransactionManager.class));
        UUID runId = UUID.randomUUID();
        EvalCaseEntity evalCase = EvalCaseEntity.builder().id(UUID.randomUUID()).externalId("Q-1").question("q")
                .expectedEvidence("{\"documents\": [], \"records\": []}").build();

        runner.run(new EvalRunner.Plan(runId, UUID.randomUUID(), List.of(UUID.randomUUID()), List.of(evalCase),
                List.of("naive"), List.of(3)), () -> false);

        verify(runMapper).fail(runId, "Failed while reading the embedding identity and chunk counts: "
                + "a service did not answer (is the embedding model running?)");
        verify(naive, never()).retrieve(any());
        verifyNoInteractions(resultMapper);
        verify(runMapper, never()).countCaseDone(any());
        verify(runMapper, never()).complete(any());
        verify(runMapper, never()).recordInputs(any(), any(), any());
    }
}
