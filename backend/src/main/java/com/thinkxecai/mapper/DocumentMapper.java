package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.DocumentEntity;
import com.thinkxecai.model.entity.DocumentSummaryEntity;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** SQL lives in resources/mapper/DocumentMapper.xml. */
public interface DocumentMapper {

    /** Fills in the database-generated id, createdAt, and updatedAt. {@code metadata} may be null. */
    int insert(DocumentEntity entity);

    DocumentEntity selectById(@Param("id") UUID id);

    /** Whether a document of the knowledge base has this doc_id in its front matter (ADR 075). */
    boolean existsByDocId(@Param("kbId") UUID kbId, @Param("docId") String docId);

    /**
     * The ids of the documents in these knowledge bases whose front matter meets every condition given (ADR 075):
     * in force on {@code effectiveAt} (from inclusive, to exclusive; a missing date does not restrict), covering
     * {@code apiVersion} (listed or all_supported; none listed does not restrict), of one of {@code docTypes},
     * listing any one of {@code errorCodes}. A null or empty condition is not applied; a document without front
     * matter meets only the dates and the API version.
     */
    List<UUID> selectIdsByFilter(@Param("kbIds") UUID[] kbIds, @Param("effectiveAt") LocalDate effectiveAt,
                                 @Param("apiVersion") String apiVersion, @Param("docTypes") String[] docTypes,
                                 @Param("errorCodes") String[] errorCodes);

    /**
     * At most {@code limit} documents of {@code kbIds}, only those of {@code docIds} when it is not null, ordered by
     * name then id, each with its front matter and number of sections.
     */
    List<DocumentSummaryEntity> listSummaries(@Param("kbIds") UUID[] kbIds, @Param("docIds") UUID[] docIds,
                                              @Param("limit") int limit);

    /** Ordered by updated_at DESC. */
    List<DocumentEntity> listAll();

    /** Documents of one knowledge base, ordered by updated_at DESC. */
    List<DocumentEntity> listByKbId(@Param("kbId") UUID kbId);

    /** PATCH semantics: only non-null fields change; updated_at is always set to now(). */
    int update(DocumentEntity entity);

    /** The document's chunks are deleted with it (ON DELETE CASCADE). */
    int deleteById(@Param("id") UUID id);

}
