package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.model.entity.ChunkMatchEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;

import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChunkMapperTest extends MapperTestSupport {

    private static final int DIMENSIONS = 1024;

    @Autowired
    private ChunkMapper mapper;

    @Test
    void insertReadsBackIdAndTheExactEmbedding() {
        UUID kb = insertKnowledgeBase("kb");
        float[] embedding = new float[DIMENSIONS];
        Random random = new Random(42);
        for (int i = 0; i < DIMENSIONS; i++) {
            embedding[i] = random.nextFloat() * 2 - 1;
        }

        ChunkEntity chunk = insert(kb, insertDocument(kb, "doc.md"), "Refunds", "Refunds take 5 days.", embedding);

        ChunkEntity found = mapper.selectById(chunk.getId());
        assertThat(chunk.getId()).isNotNull();
        assertThat(chunk.getCreatedAt()).isNotNull();
        assertThat(found.getEmbedding()).containsExactly(embedding);
        assertThat(found.getContent()).isEqualTo("Refunds take 5 days.");
    }

    @Test
    void insertStoresTheSectionNumberAndHeadingPath() {
        UUID kb = insertKnowledgeBase("kb");
        ChunkEntity chunk = ChunkEntity.builder()
                .kbId(kb).docId(insertDocument(kb, "doc.md")).title("Linux").content("Run it.").embedding(unit(0))
                .sectionNo(3).headingPath(new String[]{"Guide", "Install", "Linux"})
                .build();
        mapper.insert(chunk);

        ChunkEntity found = mapper.selectById(chunk.getId());

        assertThat(found.getSectionNo()).isEqualTo(3);
        assertThat(found.getHeadingPath()).containsExactly("Guide", "Install", "Linux");
    }

    @Test
    void aChunkWithoutItsPlaceKeepsItNull() {
        UUID kb = insertKnowledgeBase("kb");
        ChunkEntity chunk = insert(kb, insertDocument(kb, "doc.md"), "Intro", "Hi.", unit(0));

        ChunkEntity found = mapper.selectById(chunk.getId());

        assertThat(found.getSectionNo()).isNull();
        assertThat(found.getHeadingPath()).isNull();
    }

    @Test
    void searchSimilarReturnsTheNearestChunksNearestFirstAndAtMostLimit() {
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        for (int i = 0; i < 5; i++) {
            insert(kb, doc, "e" + i, "content " + i, unit(i));
        }
        // L2 distances to the query: e2 = 0.54, e3 = 1.14, e4 = 1.37, e0 = e1 = 1.51.
        float[] query = vector(2, 1.0f, 3, 0.5f, 4, 0.2f);

        List<ChunkMatchEntity> results = mapper.searchSimilar(new UUID[]{kb}, query, 3);

        assertThat(results).extracting(ChunkMatchEntity::getTitle).containsExactly("e2", "e3", "e4");
    }

    @Test
    void searchSimilarNeverReturnsChunksFromAnotherKnowledgeBase() {
        UUID kb = insertKnowledgeBase("kb");
        UUID otherKb = insertKnowledgeBase("other");
        insert(kb, insertDocument(kb, "mine.md"), "mine", "mine", unit(0));
        // An exact match for the query, but in a different knowledge base.
        insert(otherKb, insertDocument(otherKb, "theirs.md"), "theirs", "theirs", unit(7));

        List<ChunkMatchEntity> results = mapper.searchSimilar(new UUID[]{kb}, unit(7), 3);

        assertThat(results).extracting(ChunkMatchEntity::getTitle).containsExactly("mine");
    }

    @Test
    void searchSimilarOnAnEmptyKnowledgeBaseReturnsNothing() {
        assertThat(mapper.searchSimilar(new UUID[]{insertKnowledgeBase("empty")}, unit(0), 3)).isEmpty();
    }

    @Test
    void searchSimilarRanksSeveralKnowledgeBasesAsOneListWithTheirNames() {
        UUID first = insertKnowledgeBase("First");
        UUID second = insertKnowledgeBase("Second");
        UUID firstDoc = insertDocument(first, "first.md");
        UUID secondDoc = insertDocument(second, "second.md");
        insert(first, firstDoc, "far", "far", vector(0, 0.6f, 1, 0.8f));
        insert(second, secondDoc, "near", "near", vector(0, 1.0f));
        insert(second, secondDoc, "middle", "middle", vector(0, 0.8f, 1, 0.6f));

        List<ChunkMatchEntity> results = mapper.searchSimilar(new UUID[]{first, second}, unit(0), 2);

        assertThat(results).extracting(ChunkMatchEntity::getTitle).containsExactly("near", "middle");
        assertThat(results.get(0).getKbId()).isEqualTo(second);
        assertThat(results.get(0).getDocId()).isEqualTo(secondDoc);
        assertThat(results.get(0).getKbName()).isEqualTo("Second");
        assertThat(results.get(0).getDocumentName()).isEqualTo("second.md");
    }

    @Test
    void searchSimilarWithNoKnowledgeBasesReturnsNothing() {
        UUID kb = insertKnowledgeBase("kb");
        insert(kb, insertDocument(kb, "doc.md"), "e0", "e0", unit(0));

        assertThat(mapper.searchSimilar(new UUID[0], unit(0), 3)).isEmpty();
    }

    @Test
    void deletingADocumentDeletesOnlyItsChunks() {
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "a.md");
        UUID otherDoc = insertDocument(kb, "b.md");
        insert(kb, doc, "a1", "a1", unit(1));
        insert(kb, otherDoc, "b1", "b1", unit(3));

        jdbcTemplate.update("DELETE FROM document WHERE id = ?", doc);

        assertThat(countRows("chunk_bge_m3", "doc_id = ?", doc)).isZero();
        assertThat(countRows("chunk_bge_m3", "doc_id = ?", otherDoc)).isEqualTo(1);
    }

    @Test
    void listForEmbeddingReadsEachChunksTitlePathAndContentOfOneKnowledgeBaseOnly() {
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        ChunkEntity withPath = ChunkEntity.builder()
                .kbId(kb).docId(doc).title("Linux").content("Use the package.").embedding(unit(0))
                .sectionNo(2).headingPath(new String[]{"Guide", "Linux"})
                .build();
        mapper.insert(withPath);
        ChunkEntity withoutPath = insert(kb, doc, "Intro", "", unit(1));
        UUID other = insertKnowledgeBase("other");
        insert(other, insertDocument(other, "other.md"), "Elsewhere", "Not this one.", unit(2));

        List<ChunkEntity> chunks = mapper.listForEmbedding(kb);

        // PostgreSQL orders uuids by their bytes, as their text sorts; Java's compareTo uses signed longs.
        assertThat(chunks).extracting(ChunkEntity::getId).containsExactlyElementsOf(
                List.of(withPath.getId(), withoutPath.getId()).stream()
                        .sorted(Comparator.comparing(UUID::toString)).toList());
        assertThat(chunks).filteredOn(chunk -> chunk.getId().equals(withPath.getId())).singleElement()
                .satisfies(chunk -> {
                    assertThat(chunk.getTitle()).isEqualTo("Linux");
                    assertThat(chunk.getContent()).isEqualTo("Use the package.");
                    assertThat(chunk.getHeadingPath()).containsExactly("Guide", "Linux");
                    assertThat(chunk.getEmbedding()).isNull();
                });
        assertThat(chunks).filteredOn(chunk -> chunk.getId().equals(withoutPath.getId())).singleElement()
                .satisfies(chunk -> assertThat(chunk.getHeadingPath()).isNull());
    }

    @Test
    void listIdsGivesEveryChunkOfOneKnowledgeBaseOnly() {
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        ChunkEntity first = insert(kb, doc, "Install", "Run it.", unit(0));
        ChunkEntity second = insert(kb, doc, "Usage", "Use it.", unit(1));
        UUID other = insertKnowledgeBase("other");
        insert(other, insertDocument(other, "other.md"), "Elsewhere", "Not this one.", unit(2));

        assertThat(mapper.listIds(kb)).containsExactlyInAnyOrder(first.getId(), second.getId());
        assertThat(mapper.listIds(UUID.randomUUID())).isEmpty();
    }

    @Test
    void updateEmbeddingChangesOnlyThatChunksVector() {
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        ChunkEntity chunk = insert(kb, doc, "Refunds", "Refunds take 5 days.", unit(0));
        ChunkEntity neighbour = insert(kb, doc, "Returns", "Within 30 days.", unit(1));

        assertThat(mapper.updateEmbedding(chunk.getId(), unit(5))).isEqualTo(1);

        ChunkEntity found = mapper.selectById(chunk.getId());
        assertThat(found.getEmbedding()).containsExactly(unit(5));
        assertThat(found.getTitle()).isEqualTo("Refunds");
        assertThat(found.getContent()).isEqualTo("Refunds take 5 days.");
        assertThat(found.getDocId()).isEqualTo(doc);
        assertThat(mapper.selectById(neighbour.getId()).getEmbedding()).containsExactly(unit(1));
    }

    @Test
    void updateEmbeddingOfAChunkNoLongerStoredUpdatesNothing() {
        assertThat(mapper.updateEmbedding(UUID.randomUUID(), unit(0))).isZero();
    }

    @Test
    void embeddingWithWrongDimensionsIsRejected() {
        // Last statement on purpose: a failed statement aborts the rest of the test transaction.
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");

        assertThatThrownBy(() -> insert(kb, doc, "short", "short", new float[]{0.1f, 0.2f, 0.3f}))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("1024");
    }

    private ChunkEntity insert(UUID kbId, UUID docId, String title, String content, float[] embedding) {
        ChunkEntity chunk = ChunkEntity.builder()
                .kbId(kbId).docId(docId).title(title).content(content).embedding(embedding).build();
        mapper.insert(chunk);
        return chunk;
    }

    private static float[] unit(int dimension) {
        return vector(dimension, 1.0f);
    }

    /** A 1024-dimension vector from (dimension, value) pairs; all other entries are 0. */
    private static float[] vector(Object... dimensionValuePairs) {
        float[] v = new float[DIMENSIONS];
        for (int i = 0; i < dimensionValuePairs.length; i += 2) {
            v[(int) dimensionValuePairs[i]] = (float) dimensionValuePairs[i + 1];
        }
        return v;
    }

}
