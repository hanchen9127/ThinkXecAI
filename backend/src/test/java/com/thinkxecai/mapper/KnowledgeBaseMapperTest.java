package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.KnowledgeBaseEntity;
import com.thinkxecai.model.entity.KnowledgeBaseIdentityEntity;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class KnowledgeBaseMapperTest extends MapperTestSupport {

    @Autowired
    private KnowledgeBaseMapper mapper;

    @Test
    void insertReadsBackGeneratedIdAndTimestamps() {
        KnowledgeBaseEntity kb = KnowledgeBaseEntity.builder().name("Docs").description("Product docs").build();

        assertThat(mapper.insert(kb)).isEqualTo(1);

        assertThat(kb.getId()).isNotNull();
        assertThat(kb.getCreatedAt()).isNotNull();
        assertThat(kb.getUpdatedAt()).isEqualTo(kb.getCreatedAt());
    }

    @Test
    void selectByIdReturnsTheRowOrNull() {
        KnowledgeBaseEntity kb = insert("Docs", "Product docs");

        KnowledgeBaseEntity found = mapper.selectById(kb.getId());

        assertThat(found).isEqualTo(kb);
        assertThat(mapper.selectById(UUID.randomUUID())).isNull();
    }

    @Test
    void listAllOrdersByUpdatedAtDescending() {
        UUID oldest = insert("oldest", null).getId();
        UUID newest = insert("newest", null).getId();
        UUID middle = insert("middle", null).getId();
        // now() is fixed within the test transaction, so give the rows distinct timestamps.
        setUpdatedAt(oldest, LocalDateTime.of(2026, 1, 1, 0, 0));
        setUpdatedAt(newest, LocalDateTime.of(2026, 3, 1, 0, 0));
        setUpdatedAt(middle, LocalDateTime.of(2026, 2, 1, 0, 0));

        List<UUID> ids = mapper.listAll().stream()
                .map(KnowledgeBaseEntity::getId)
                .filter(Set.of(oldest, newest, middle)::contains)
                .toList();

        assertThat(ids).containsExactly(newest, middle, oldest);
    }

    @Test
    void selectByIdsReturnsOnlyExistingRequestedRows() {
        UUID a = insert("a", null).getId();
        UUID b = insert("b", null).getId();
        insert("not requested", null);

        List<KnowledgeBaseEntity> found = mapper.selectByIds(new UUID[]{a, b, UUID.randomUUID()});

        assertThat(found).extracting(KnowledgeBaseEntity::getId).containsExactlyInAnyOrder(a, b);
    }

    @Test
    void selectByIdsBindsAnyNumberOfIdsAsOneArray() {
        UUID a = insert("a", null).getId();
        // more ids than a statement may have parameters (65,535): one per id would be refused by the driver
        UUID[] ids = Stream.concat(Stream.of(a), Stream.generate(UUID::randomUUID).limit(70_000)).toArray(UUID[]::new);

        assertThat(mapper.selectByIds(ids)).extracting(KnowledgeBaseEntity::getId).containsExactly(a);
        // the locking variant the agent check uses binds the same way
        assertThat(mapper.selectByIdsForShare(ids)).extracting(KnowledgeBaseEntity::getId).containsExactly(a);
    }

    @Test
    void selectByIdsWithNoIdsReturnsEmptyList() {
        insert("exists", null);

        assertThat(mapper.selectByIds(new UUID[0])).isEmpty();
    }

    @Test
    void updateChangesOnlyNonNullFieldsAndRefreshesUpdatedAt() {
        KnowledgeBaseEntity kb = insert("Docs", "Product docs");
        LocalDateTime longAgo = LocalDateTime.of(2026, 1, 1, 0, 0);
        setUpdatedAt(kb.getId(), longAgo);

        int updated = mapper.update(KnowledgeBaseEntity.builder().id(kb.getId()).name("Renamed").build());

        KnowledgeBaseEntity found = mapper.selectById(kb.getId());
        assertThat(updated).isEqualTo(1);
        assertThat(found.getName()).isEqualTo("Renamed");
        assertThat(found.getDescription()).isEqualTo("Product docs");
        assertThat(found.getCreatedAt()).isEqualTo(kb.getCreatedAt());
        assertThat(found.getUpdatedAt()).isAfter(longAgo);
    }

    @Test
    void deleteByIdRemovesTheRow() {
        KnowledgeBaseEntity kb = insert("Docs", null);

        assertThat(mapper.deleteById(kb.getId())).isEqualTo(1);
        assertThat(mapper.selectById(kb.getId())).isNull();
        assertThat(mapper.deleteById(kb.getId())).isZero();
    }

    private static final EmbeddingIdentity IDENTITY =
            new EmbeddingIdentity("ollama", "bge-m3", "sha256:one", 1024, "title");

    @Test
    void anIdentityIsRecordedAndReadBack() {
        UUID kb = insert("Docs", null).getId();

        assertThat(mapper.updateIdentity(kb, IDENTITY)).isEqualTo(1);

        assertThat(mapper.selectIdentities(new UUID[]{kb})).singleElement()
                .satisfies(row -> {
                    assertThat(row.getName()).isEqualTo("Docs");
                    assertThat(row.recorded()).isEqualTo(IDENTITY);
                });
    }

    @Test
    void aKnowledgeBaseWithoutAnIdentityReadsAsNone() {
        UUID kb = insert("Docs", null).getId();

        assertThat(mapper.selectIdentities(new UUID[]{kb})).singleElement()
                .extracting(KnowledgeBaseIdentityEntity::recorded).isNull();
    }

    @Test
    void hasChunksTellsAKnowledgeBaseWithChunksFromAnEmptyOne() {
        UUID withChunks = insert("with chunks", null).getId();
        UUID empty = insert("empty", null).getId();
        UUID emptied = insert("only a document", null).getId();
        insertChunk(withChunks, insertDocument(withChunks, "guide.md"));
        insertDocument(emptied, "no sections.md");

        assertThat(mapper.selectIdentities(new UUID[]{withChunks, empty, emptied, UUID.randomUUID()}))
                .extracting(KnowledgeBaseIdentityEntity::getId, KnowledgeBaseIdentityEntity::isHasChunks)
                .containsExactlyInAnyOrder(
                        tuple(withChunks, true),
                        tuple(empty, false),
                        tuple(emptied, false));
    }

    @Test
    void recordingAnIdentityLeavesUpdatedAtAsItIs() {
        UUID kb = insert("Docs", null).getId();
        setUpdatedAt(kb, LocalDateTime.of(2026, 1, 1, 0, 0));

        mapper.updateIdentity(kb, IDENTITY);

        assertThat(mapper.selectById(kb).getUpdatedAt()).isEqualTo(LocalDateTime.of(2026, 1, 1, 0, 0));
    }

    @Test
    void aPartlyRecordedIdentityIsRefused() {
        UUID kb = insert("Docs", null).getId();

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE knowledge_base SET embedding_digest = 'sha256:one' WHERE id = ?", kb))
                .hasMessageContaining("knowledge_base_embedding_identity_whole");
    }

    private void insertChunk(UUID kb, UUID document) {
        float[] vector = new float[1024];
        vector[0] = 1f;
        jdbcTemplate.update("INSERT INTO chunk_bge_m3 (kb_id, doc_id, title, content, embedding) "
                + "VALUES (?, ?, 'Intro', '', ?::vector)", kb, document, Arrays.toString(vector));
    }

    private KnowledgeBaseEntity insert(String name, String description) {
        KnowledgeBaseEntity kb = KnowledgeBaseEntity.builder().name(name).description(description).build();
        mapper.insert(kb);
        return kb;
    }

    private void setUpdatedAt(UUID id, LocalDateTime updatedAt) {
        jdbcTemplate.update("UPDATE knowledge_base SET updated_at = ? WHERE id = ?", updatedAt, id);
    }

}
