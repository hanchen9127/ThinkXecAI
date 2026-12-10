package com.thinkxecai.service;

import com.thinkxecai.model.request.CreateKnowledgeBaseRequest;
import com.thinkxecai.model.request.UpdateKnowledgeBaseRequest;
import com.thinkxecai.model.vo.KnowledgeBaseVO;
import com.thinkxecai.model.vo.ReEmbedVO;

import java.util.List;
import java.util.UUID;

public interface KnowledgeBaseFacadeService {

    /** Most recently updated first. */
    List<KnowledgeBaseVO> listKnowledgeBases();

    KnowledgeBaseVO createKnowledgeBase(CreateKnowledgeBaseRequest request);

    /** PATCH semantics. Unknown id → BizException 404. */
    KnowledgeBaseVO updateKnowledgeBase(UUID knowledgeBaseId, UpdateKnowledgeBaseRequest request);

    /**
     * Deletes the knowledge base with its documents and chunks (foreign key cascade) and removes it
     * from every agent's allowedKbs; its stored files go after the commit. Unknown id → BizException 404.
     */
    void deleteKnowledgeBase(UUID knowledgeBaseId);

    /**
     * Embeds every chunk of the knowledge base again with the current embedding identity, keeping each chunk's id,
     * and records that identity (ADR 081). All or nothing: the embedding calls come first, holding no database
     * connection, then every vector and the identity are written in one transaction under the knowledge base's row
     * lock. A chunk deleted meanwhile is not counted; a chunk added meanwhile → BizException 409, nothing changed. With
     * no chunks nothing is embedded or changed. Unknown id, or deleted meanwhile, → BizException 404.
     */
    ReEmbedVO reEmbed(UUID knowledgeBaseId);

}
