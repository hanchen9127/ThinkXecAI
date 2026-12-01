package com.thinkxecai.service.impl;

import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.NaiveRetrieval;
import com.thinkxecai.rag.retrieval.RetrievalRequest;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import com.thinkxecai.service.RagService;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class RagServiceImpl implements RagService {

    private final EmbeddingModel embeddingModel;
    private final NaiveRetrieval naiveRetrieval;
    private final int k;

    public RagServiceImpl(EmbeddingModel embeddingModel, NaiveRetrieval naiveRetrieval,
                          @Value("${thinkxecai.rag.naive.k}") int k) {
        if (k < 1) {
            throw new IllegalStateException("thinkxecai.rag.naive.k must be at least 1, got " + k);
        }
        this.embeddingModel = embeddingModel;
        this.naiveRetrieval = naiveRetrieval;
        this.k = k;
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        return texts.isEmpty() ? List.of() : embeddingModel.embed(texts);
    }

    @Override
    public List<String> search(UUID kbId, String query) {
        return naiveRetrieval.retrieve(new RetrievalRequest(query, List.of(kbId), MetadataFilter.NONE, k)).stream()
                .map(RetrievedChunk::content)
                .toList();
    }

}
