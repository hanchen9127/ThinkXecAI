package com.thinkxecai.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.converter.DocumentConverter;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.exception.UnreadableMarkdownException;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.mapper.DocumentMapper;
import com.thinkxecai.mapper.KnowledgeBaseMapper;
import com.thinkxecai.model.FrontMatter;
import com.thinkxecai.model.MarkdownSection;
import com.thinkxecai.model.ParsedMarkdown;
import com.thinkxecai.model.dto.DocumentDTO;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.model.entity.DocumentEntity;
import com.thinkxecai.model.entity.KnowledgeBaseIdentityEntity;
import com.thinkxecai.model.request.CreateDocumentRequest;
import com.thinkxecai.model.request.RequestLimits;
import com.thinkxecai.model.request.UpdateDocumentRequest;
import com.thinkxecai.model.vo.DocumentVO;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import com.thinkxecai.rag.embedding.EmbeddingIdentitySource;
import com.thinkxecai.rag.embedding.EmbeddingInput;
import com.thinkxecai.service.DocumentFacadeService;
import com.thinkxecai.service.DocumentStorageService;
import com.thinkxecai.service.MarkdownParserService;
import com.thinkxecai.service.EmbeddingService;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentFacadeServiceImpl implements DocumentFacadeService {

    /** The stored file's extension always comes from this list, never from the client's file name. */
    private static final Set<String> MARKDOWN_EXTENSIONS = Set.of("md", "markdown");
    /** Sections per upload (ADR 036): one embedding request carries every section. */
    private static final int MAX_SECTIONS = EmbeddingService.MAX_TEXTS;

    private final DocumentMapper documentMapper;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final ChunkMapper chunkMapper;
    private final DocumentConverter documentConverter;
    private final DocumentStorageService documentStorageService;
    private final MarkdownParserService markdownParserService;
    private final EmbeddingService embeddingService;
    private final EmbeddingIdentitySource embeddingIdentitySource;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public List<DocumentVO> listDocuments() {
        return toVOs(documentMapper.listAll());
    }

    @Override
    public List<DocumentVO> listDocumentsByKb(UUID kbId) {
        if (knowledgeBaseMapper.selectById(kbId) == null) {
            throw new BizException(404, "Knowledge base not found");
        }
        return toVOs(documentMapper.listByKbId(kbId));
    }

    @Override
    @Transactional
    public DocumentVO createDocument(CreateDocumentRequest request) {
        // FOR SHARE: the knowledge base cannot be deleted before this document is saved (ADR 037).
        if (knowledgeBaseMapper.selectByIdForShare(request.getKbId()) == null) {
            throw new BizException(400, "kbId: unknown knowledge base " + request.getKbId());
        }
        DocumentDTO dto = documentConverter.fromCreateRequest(request);
        DocumentEntity entity = documentConverter.toEntity(dto);
        documentMapper.insert(entity);
        return toVO(findExisting(entity.getId()));
    }

    /**
     * Everything that can fail on bad input, and the slow embedding call, happens before the
     * transaction; the transaction then only writes (ADR 025).
     */
    @Override
    public DocumentVO uploadDocument(UUID kbId, String fileName, byte[] content) {
        if (knowledgeBaseMapper.selectById(kbId) == null) {
            throw new BizException(400, "kbId: unknown knowledge base " + kbId);
        }
        ParsedUpload upload = parseUpload(fileName, content);
        FrontMatter frontMatter = upload.frontMatter();
        String docId = frontMatter == null ? null : frontMatter.docId();
        // Read without a lock, to refuse before the embedding call; under a race the unique index decides (below).
        if (docId != null && documentMapper.existsByDocId(kbId, docId)) {
            throw docIdTaken(docId);
        }
        String sourceMetadata = frontMatter == null ? null : toJson(frontMatter);
        // Read before the embedding call, so a knowledge base of another identity is refused without embedding.
        EmbeddingIdentity identity = embeddingIdentitySource.current();
        checkIdentity(kbId, identity);
        List<float[]> embeddings = embed(identity, upload.sections());
        return toVO(store(kbId, identity, upload, sourceMetadata, docId, embeddings, content));
    }

    /** An upload as checked and parsed: what the embedding call and the transaction need of the file. */
    private record ParsedUpload(String name, String extension, List<MarkdownSection> sections,
                                @Nullable FrontMatter frontMatter) {
    }

    /** The file's checks, in their order, and its sections; another file type is read here (ADR 107). */
    private ParsedUpload parseUpload(String fileName, byte[] content) {
        String name = baseName(fileName);
        if (name.indexOf('\u0000') >= 0) {
            // A percent-encoded filename*= can carry one; the name is stored as text, which cannot hold it.
            throw new BizException(400, "file: name must not contain NUL characters");
        }
        if (name.length() > RequestLimits.NAME) {
            throw new BizException(400, "file: name is longer than " + RequestLimits.NAME + " characters");
        }
        String extension = markdownExtension(name);
        if (content.length == 0) {
            throw new BizException(400, "file: is empty");
        }
        String text = decodeUtf8(content);
        if (text.indexOf('\u0000') >= 0) {
            // Valid UTF-8, but PostgreSQL text cannot hold it: the chunk insert would fail after the embedding call.
            throw new BizException(400, "file: must not contain NUL characters");
        }
        ParsedMarkdown parsed = parse(text);
        List<MarkdownSection> sections = parsed.sections();
        if (sections.isEmpty()) {
            throw new BizException(400, "file: has no heading with text; at least one is needed to create searchable sections");
        }
        if (sections.size() > MAX_SECTIONS) {
            // All sections go to Ollama in one request and every section becomes a row (ADR 036).
            throw new BizException(400, "file: has more than " + MAX_SECTIONS + " sections (headings with text)");
        }
        return new ParsedUpload(name, extension, sections, parsed.frontMatter());
    }

    /** Embedded from the identity's input, so the recorded identity always says what was embedded (ADR 081). */
    private List<float[]> embed(EmbeddingIdentity identity, List<MarkdownSection> sections) {
        EmbeddingInput input = EmbeddingInput.fromConfigName(identity.input());
        return embeddingService.embed(sections.stream()
                .map(section -> input.text(section.title(), section.headingPath(), section.content()))
                .toList());
    }

    /** The document, its file and its chunks, in one transaction that only writes (ADR 025). */
    private DocumentEntity store(UUID kbId, EmbeddingIdentity identity, ParsedUpload upload,
                                 @Nullable String sourceMetadata, @Nullable String docId, List<float[]> embeddings,
                                 byte[] content) {
        String name = upload.name();
        String extension = upload.extension();
        List<MarkdownSection> sections = upload.sections();
        try {
            return transactionTemplate.execute(status -> {
                // Checked again with a lock: the knowledge base may have been deleted during the embedding call,
                // and now it cannot be until this upload is saved (ADR 037). FOR UPDATE, not FOR SHARE: two
                // uploads into an empty knowledge base wait for each other here, so only one identity is recorded.
                if (knowledgeBaseMapper.selectByIdForUpdate(kbId) == null) {
                    throw new BizException(400, "kbId: unknown knowledge base " + kbId);
                }
                if (checkIdentity(kbId, identity) == null) {
                    // The first chunks of an empty (or emptied) knowledge base: they set its identity (ADR 078).
                    knowledgeBaseMapper.updateIdentity(kbId, identity);
                }
                DocumentEntity document = DocumentEntity.builder()
                        .kbId(kbId).name(name).sourceMetadata(sourceMetadata).build();
                documentMapper.insert(document);
                UUID documentId = document.getId();
                // Registered before the file is written, so a rollback also removes a partly written directory.
                FileCleanup.unlessCommitted("failed upload " + documentId,
                        () -> documentStorageService.deleteDocumentFiles(kbId, documentId));

                String filePath = documentStorageService.save(kbId, documentId, extension, content);
                DocumentDTO withMetadata = DocumentDTO.builder().id(documentId).metadata(Map.of("filePath", filePath)).build();
                documentMapper.update(documentConverter.toEntity(withMetadata));

                for (int i = 0; i < sections.size(); i++) {
                    MarkdownSection section = sections.get(i);
                    chunkMapper.insert(ChunkEntity.builder()
                            .kbId(kbId).docId(documentId)
                            .title(section.title()).content(section.content())
                            .sectionNo(section.sectionNo()).headingPath(section.headingPath().toArray(String[]::new))
                            .embedding(embeddings.get(i))
                            .build());
                }
                return findExisting(documentId);
            });
        } catch (DuplicateKeyException e) {
            // The only unique key an upload can hit is document_kb_doc_id (V6): a racing upload with the same doc_id
            // committed first. The rollback has removed this one's file.
            throw docIdTaken(docId);
        }
    }

    @Override
    @Transactional
    public DocumentVO updateDocument(UUID documentId, UpdateDocumentRequest request) {
        DocumentDTO existing = documentConverter.toDTO(findExisting(documentId));
        DocumentDTO updated = documentConverter.applyUpdateRequest(existing, request);
        documentMapper.update(documentConverter.toEntity(updated));
        return toVO(findExisting(documentId));
    }

    @Override
    @Transactional
    public void deleteDocument(UUID documentId) {
        UUID kbId = findExisting(documentId).getKbId();
        // Waits for an upload or a re-embed of its knowledge base to commit, and they for it (ADR 081); without it the
        // cascade and a re-embed could lock the same chunks in opposite orders. Gone by then: deleted with its
        // knowledge base while this waited.
        if (knowledgeBaseMapper.selectByIdForUpdate(kbId) == null) {
            throw notFound();
        }
        documentMapper.deleteById(documentId);
        FileCleanup.afterCommit("document " + documentId, () -> documentStorageService.deleteDocumentFiles(kbId, documentId));
    }

    /** Browsers send a bare file name, but some clients include a path; only the last segment is kept. */
    private static String baseName(String fileName) {
        if (fileName == null) {
            return "";
        }
        return fileName.substring(Math.max(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\')) + 1).strip();
    }

    private static String markdownExtension(String name) {
        int dot = name.lastIndexOf('.');
        String extension = dot > 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
        if (!MARKDOWN_EXTENSIONS.contains(extension)) {
            throw new BizException(400, "file: only Markdown files (.md, .markdown) are accepted");
        }
        return extension;
    }

    /**
     * A document nested too deeply to read, or whose front matter cannot be accepted, is refused like the other
     * checks, before the embedding call (ADR 075).
     */
    private ParsedMarkdown parse(String text) {
        try {
            return markdownParserService.parse(text);
        } catch (UnreadableMarkdownException e) {
            throw new BizException(400, "file: " + e.getMessage());
        }
    }

    private String toJson(FrontMatter frontMatter) {
        try {
            return objectMapper.writeValueAsString(frontMatter.values());
        } catch (JsonProcessingException e) {
            throw new BizException("Failed to serialize front matter: " + e.getOriginalMessage());
        }
    }

    /**
     * Refuses with {@code 409} when the knowledge base holds chunks of another, or no recorded, identity; the user is
     * told how to recover and the log gets every value (ADR 078). Returns the recorded identity, or null when the
     * knowledge base has no chunks, whatever it recorded.
     */
    private EmbeddingIdentity checkIdentity(UUID kbId, EmbeddingIdentity current) {
        KnowledgeBaseIdentityEntity knowledgeBase = knowledgeBaseMapper.selectIdentities(new UUID[]{kbId}).stream()
                .findFirst()
                .orElseThrow(() -> new BizException(400, "kbId: unknown knowledge base " + kbId));
        List<String> mismatches = knowledgeBase.mismatches(current);
        if (!mismatches.isEmpty()) {
            log.warn("Upload refused: knowledge base {} holds chunks of another embedding identity: {}",
                    knowledgeBase.label(), String.join("; ", mismatches));
            throw new BizException(409, "kbId: this knowledge base holds sections embedded with a different embedding "
                    + "model or input; re-embed the knowledge base, delete its documents and upload them again, "
                    + "or use a new knowledge base");
        }
        return knowledgeBase.isHasChunks() ? knowledgeBase.recorded() : null;
    }

    private static BizException docIdTaken(String docId) {
        return new BizException(409, "file: a document with doc_id " + docId + " already exists in this knowledge base");
    }

    private static String decodeUtf8(byte[] content) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new BizException(400, "file: must be UTF-8 encoded text");
        }
    }

    private DocumentEntity findExisting(UUID documentId) {
        DocumentEntity entity = documentMapper.selectById(documentId);
        if (entity == null) {
            throw notFound();
        }
        return entity;
    }

    private List<DocumentVO> toVOs(List<DocumentEntity> entities) {
        return entities.stream().map(this::toVO).toList();
    }

    private DocumentVO toVO(DocumentEntity entity) {
        return documentConverter.toVO(documentConverter.toDTO(entity));
    }

    private static BizException notFound() {
        return new BizException(404, "Document not found");
    }

}
