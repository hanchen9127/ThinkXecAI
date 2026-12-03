package com.thinkxecai.converter;

import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.vo.MetadataFilterVO;
import com.thinkxecai.model.vo.ProvenanceVO;
import com.thinkxecai.model.vo.RetrievalLogVO;
import com.thinkxecai.model.vo.RetrievedChunkVO;
import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.Provenance;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Component
public class RetrievalLogConverter {

    public RetrievalLogVO toVO(RetrievalLogEntry entry) {
        return RetrievalLogVO.builder()
                .id(text(entry.id()))
                .sessionId(text(entry.sessionId()))
                .triggerMessageId(text(entry.triggerMessageId()))
                .toolMessageId(text(entry.toolMessageId()))
                .kind(entry.kind())
                .mode(entry.mode())
                .strategy(entry.strategy())
                .toolName(entry.toolName())
                .query(entry.query())
                .filters(toVO(entry.filters()))
                .kbIds(entry.kbIds().stream().map(UUID::toString).toList())
                .chunks(entry.chunks().stream().map(this::toVO).toList())
                .recordIds(entry.recordIds())
                .durationMs(entry.durationMs())
                .createdAt(entry.createdAt())
                .build();
    }

    private MetadataFilterVO toVO(MetadataFilter filter) {
        return MetadataFilterVO.builder()
                .effectiveAt(filter.effectiveAt())
                .apiVersion(filter.apiVersion())
                .docTypes(List.copyOf(filter.docTypes()))
                .errorCodes(List.copyOf(filter.errorCodes()))
                .build();
    }

    private RetrievedChunkVO toVO(RetrievedChunk chunk) {
        Provenance provenance = chunk.provenance();
        return RetrievedChunkVO.builder()
                .chunkId(text(chunk.chunkId()))
                .documentId(text(chunk.documentId()))
                .kbId(text(chunk.kbId()))
                .title(chunk.title())
                .content(chunk.content())
                .documentName(chunk.documentName())
                .kbName(chunk.kbName())
                .rank(chunk.rank())
                .provenance(ProvenanceVO.builder()
                        .denseRank(provenance.denseRank())
                        .keywordRank(provenance.keywordRank())
                        .fusedScore(provenance.fusedScore())
                        .rerankScore(provenance.rerankScore())
                        .build())
                .build();
    }

    private static String text(UUID id) {
        return Objects.toString(id, null);
    }

}
