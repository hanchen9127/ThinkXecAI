package com.thinkxecai.service.impl;

import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.model.entity.ChunkNameEntity;
import com.thinkxecai.model.vo.ChunkRefVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.UUID;

/**
 * Names the chunks an evaluation refers to, in one query: a chunk still stored gets its title, document, and
 * knowledge base; one no longer stored gets nulls, since evaluations keep chunk ids as values (ADR 079).
 */
@Component
@RequiredArgsConstructor
class ChunkNames {

    private final ChunkMapper chunkMapper;

    /** A reference for every given id, stored or not. */
    Map<UUID, ChunkRefVO> byId(Collection<UUID> ids) {
        Map<UUID, ChunkRefVO> refs = new HashMap<>();
        if (ids.isEmpty()) {
            return refs;
        }
        for (ChunkNameEntity row : chunkMapper.listNames(new LinkedHashSet<>(ids).toArray(UUID[]::new))) {
            refs.put(row.getChunkId(), new ChunkRefVO(row.getChunkId().toString(), row.getTitle(),
                    row.getDocumentName(), row.getKbName()));
        }
        for (UUID id : ids) {
            refs.computeIfAbsent(id, gone -> new ChunkRefVO(gone.toString(), null, null, null));
        }
        return refs;
    }
}
