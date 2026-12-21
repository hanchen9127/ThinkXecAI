package com.thinkxecai.service.impl;

import com.thinkxecai.converter.KnowledgeBaseConverter;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.AgentMapper;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.mapper.KnowledgeBaseMapper;
import com.thinkxecai.model.dto.KnowledgeBaseDTO;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.model.entity.KnowledgeBaseEntity;
import com.thinkxecai.model.request.CreateKnowledgeBaseRequest;
import com.thinkxecai.model.request.UpdateKnowledgeBaseRequest;
import com.thinkxecai.model.vo.KnowledgeBaseVO;
import com.thinkxecai.model.vo.ReEmbedVO;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import com.thinkxecai.rag.embedding.EmbeddingIdentitySource;
import com.thinkxecai.rag.embedding.EmbeddingInput;
import com.thinkxecai.service.DocumentStorageService;
import com.thinkxecai.service.EmbeddingService;
import com.thinkxecai.service.KnowledgeBaseFacadeService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class KnowledgeBaseFacadeServiceImpl implements KnowledgeBaseFacadeService {

    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final AgentMapper agentMapper;
    private final KnowledgeBaseConverter knowledgeBaseConverter;
    private final DocumentStorageService documentStorageService;
    private final ChunkMapper chunkMapper;
    private final EmbeddingService embeddingService;
    private final EmbeddingIdentitySource embeddingIdentitySource;
    private final TransactionTemplate transactionTemplate;
    private final EvaluatedAgents evaluatedAgents;

    @Override
    public List<KnowledgeBaseVO> listKnowledgeBases() {
        return knowledgeBaseMapper.listAll().stream()
                .map(this::toVO)
                .toList();
    }

    @Override
    @Transactional
    public KnowledgeBaseVO createKnowledgeBase(CreateKnowledgeBaseRequest request) {
        KnowledgeBaseDTO dto = knowledgeBaseConverter.fromCreateRequest(request);
        KnowledgeBaseEntity entity = knowledgeBaseConverter.toEntity(dto);
        knowledgeBaseMapper.insert(entity);
        return toVO(findExisting(entity.getId()));
    }

    @Override
    public KnowledgeBaseVO updateKnowledgeBase(UUID knowledgeBaseId, UpdateKnowledgeBaseRequest request) {
        return evaluatedAgents.changeKnowledgeBase(knowledgeBaseId, () -> {
            // FOR UPDATE: a concurrent update waits instead of writing back the fields this one changes (ADR 037).
            KnowledgeBaseEntity locked = knowledgeBaseMapper.selectByIdForUpdate(knowledgeBaseId);
            if (locked == null) {
                throw notFound();
            }
            KnowledgeBaseDTO updated =
                    knowledgeBaseConverter.applyUpdateRequest(knowledgeBaseConverter.toDTO(locked), request);
            knowledgeBaseMapper.update(knowledgeBaseConverter.toEntity(updated));
            return toVO(findExisting(knowledgeBaseId));
        });
    }

    @Override
    public void deleteKnowledgeBase(UUID knowledgeBaseId) {
        evaluatedAgents.changeKnowledgeBase(knowledgeBaseId, () -> {
            if (knowledgeBaseMapper.deleteById(knowledgeBaseId) == 0) {
                throw notFound();
            }
            FileCleanup.afterCommit("knowledge base " + knowledgeBaseId,
                    () -> documentStorageService.deleteKnowledgeBaseFiles(knowledgeBaseId));
            return agentMapper.removeAllowedKb(knowledgeBaseId);
        });
    }

    @Override
    public ReEmbedVO reEmbed(UUID knowledgeBaseId) {
        findExisting(knowledgeBaseId);
        List<ChunkEntity> chunks = chunkMapper.listForEmbedding(knowledgeBaseId);
        if (chunks.isEmpty()) {
            return new ReEmbedVO(knowledgeBaseId.toString(), 0);
        }
        EmbeddingIdentity identity = embeddingIdentitySource.current();
        EmbeddingInput input = EmbeddingInput.fromConfigName(identity.input());
        // Every vector before any write, so a failed call leaves the knowledge base as it was.
        List<float[]> embeddings = new ArrayList<>(chunks.size());
        for (int from = 0; from < chunks.size(); from += EmbeddingService.MAX_TEXTS) {
            List<String> texts = chunks.subList(from, Math.min(from + EmbeddingService.MAX_TEXTS, chunks.size())).stream()
                    .map(chunk -> input.text(chunk.getTitle(), headingPath(chunk), chunk.getContent()))
                    .toList();
            embeddings.addAll(embeddingService.embed(texts));
        }
        Integer stored = transactionTemplate.execute(status -> {
            // The upload's lock (ADR 037, 078): uploads and the knowledge base's deletion wait for this commit, and
            // a knowledge base deleted during the embedding calls is found gone here.
            if (knowledgeBaseMapper.selectByIdForUpdate(knowledgeBaseId) == null) {
                throw notFound();
            }
            // Under the lock no chunk can be added; one added during the embedding calls was not embedded here, and
            // recording the identity over it would mislabel its vector.
            Set<UUID> embedded = chunks.stream().map(ChunkEntity::getId).collect(Collectors.toSet());
            if (!embedded.containsAll(chunkMapper.listIds(knowledgeBaseId))) {
                throw new BizException(409, "kbId: sections were added to this knowledge base during the re-embed; "
                        + "re-embed it again");
            }
            int updated = 0;
            for (int i = 0; i < chunks.size(); i++) {
                // 0 for a chunk whose document was deleted during the embedding calls.
                updated += chunkMapper.updateEmbedding(chunks.get(i).getId(), embeddings.get(i));
            }
            knowledgeBaseMapper.updateIdentity(knowledgeBaseId, identity);
            return updated;
        });
        return new ReEmbedVO(knowledgeBaseId.toString(), stored == null ? 0 : stored);
    }

    private static List<String> headingPath(ChunkEntity chunk) {
        return chunk.getHeadingPath() == null ? null : List.of(chunk.getHeadingPath());
    }

    private KnowledgeBaseEntity findExisting(UUID knowledgeBaseId) {
        KnowledgeBaseEntity entity = knowledgeBaseMapper.selectById(knowledgeBaseId);
        if (entity == null) {
            throw notFound();
        }
        return entity;
    }

    private KnowledgeBaseVO toVO(KnowledgeBaseEntity entity) {
        return knowledgeBaseConverter.toVO(knowledgeBaseConverter.toDTO(entity));
    }

    private static BizException notFound() {
        return new BizException(404, "Knowledge base not found");
    }

}
