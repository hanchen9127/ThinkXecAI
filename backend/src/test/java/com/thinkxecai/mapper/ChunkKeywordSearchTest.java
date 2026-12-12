package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.model.entity.ChunkMatchEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** BM25 keyword search over the index of V11, split by the ICU tokenizer (ADR 085). */
class ChunkKeywordSearchTest extends MapperTestSupport {


    @Autowired
    private ChunkMapper mapper;

    // Scenario: A Chinese word inside a longer phrase is found
    @Test
    void aChineseWordInsideALongerPhraseIsFound() {
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        insert(kb, doc, "说明", "退款失败时请检查订单状态");
        insert(kb, doc, "其他", "发货时间为两天");

        assertThat(titles(search(kb, "退款", 10))).containsExactly("说明");
    }

    // Scenario: A Chinese word inside a longer phrase is found (and split into words, not characters: 款式 shares a
    // character with 退款 but not the word)
    @Test
    void aWordIsNotMatchedByOneOfItsCharacters() {
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        insert(kb, doc, "说明", "这件衣服的款式很好");
        insert(kb, doc, "款式介绍", "颜色和尺码");

        assertThat(search(kb, "退款", 10)).isEmpty();
    }

    // Scenario: Sections with more of the query's terms rank first
    @Test
    void sectionsWithMoreOfTheQuerysTermsRankFirst() {
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        insert(kb, doc, "一个", "退款的说明");
        insert(kb, doc, "两个", "退款失败的说明");

        assertThat(titles(search(kb, "退款失败", 10))).containsExactly("两个", "一个");
    }

    // Scenario: A term in the title is found
    @Test
    void aTermInTheTitleIsFound() {
        UUID kb = insertKnowledgeBase("kb");
        insert(kb, insertDocument(kb, "doc.md"), "错误码说明", "这里列出全部的返回值");

        assertThat(titles(search(kb, "错误码", 10))).containsExactly("错误码说明");
    }

    // Scenario: English terms and codes match whatever their case
    @Test
    void englishTermsAndCodesMatchWhateverTheirCase() {
        UUID kb = insertKnowledgeBase("kb");
        insert(kb, insertDocument(kb, "doc.md"), "codes", "退款失败返回 ERR_4012，请检查 refund_status 字段");

        assertThat(titles(search(kb, "err_4012", 10))).containsExactly("codes");
        assertThat(titles(search(kb, "REFUND_STATUS", 10))).containsExactly("codes");
    }

    // Scenario: Part of a code does not match it
    @Test
    void partOfACodeDoesNotMatchIt() {
        UUID kb = insertKnowledgeBase("kb");
        insert(kb, insertDocument(kb, "doc.md"), "codes", "返回 ERR_4012");

        assertThat(search(kb, "4012", 10)).isEmpty();
    }

    // Scenario: English terms and codes match whatever their case (words joined by a dot stay whole)
    @Test
    void aVersionJoinedByADotIsOneTerm() {
        UUID kb = insertKnowledgeBase("kb");
        insert(kb, insertDocument(kb, "doc.md"), "versions", "请调用 v2.3 的接口");

        assertThat(titles(search(kb, "V2.3", 10))).containsExactly("versions");
        assertThat(search(kb, "v2", 10)).isEmpty();
    }

    // A hyphen splits a code: part of a code joined by a hyphen matches it (ADR 085)
    @Test
    void aCodeJoinedByAHyphenIsSplitIntoItsParts() {
        UUID kb = insertKnowledgeBase("kb");
        insert(kb, insertDocument(kb, "doc.md"), "codes", "返回 E-1001");

        assertThat(titles(search(kb, "1001", 10))).containsExactly("codes");
        assertThat(titles(search(kb, "e-1001", 10))).containsExactly("codes");
    }

    // Scenario: Query syntax is plain text
    @Test
    void querySyntaxIsPlainText() {
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        insert(kb, doc, "退款", "退款的说明");
        insert(kb, doc, "其他", "发货时间");

        assertThat(titles(search(kb, "title:\"退款\" AND (x OR y) -z* \\ '; ", 10))).containsExactly("退款");
    }

    // Scenario: A query without terms returns nothing
    @Test
    void aQueryWithoutTermsReturnsNothing() {
        UUID kb = insertKnowledgeBase("kb");
        insert(kb, insertDocument(kb, "doc.md"), "说明", "退款，失败。");

        assertThat(search(kb, "", 10)).isEmpty();
        assertThat(search(kb, "，。！？", 10)).isEmpty();
    }

    // Scenario: Sections without a shared term are not returned
    @Test
    void sectionsWithoutASharedTermAreNotReturned() {
        UUID kb = insertKnowledgeBase("kb");
        insert(kb, insertDocument(kb, "doc.md"), "说明", "发货时间为两天");

        assertThat(search(kb, "退款", 10)).isEmpty();
    }

    // Scenario: Better matches in another knowledge base do not hide these
    @Test
    void betterMatchesInAnotherKnowledgeBaseDoNotHideThese() {
        UUID crowded = insertKnowledgeBase("crowded");
        UUID crowdedDoc = insertDocument(crowded, "crowded.md");
        for (int i = 0; i < 200; i++) {
            insert(crowded, crowdedDoc, "退款失败 " + i, "退款失败 退款失败 退款失败");
        }
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        for (int i = 0; i < 3; i++) {
            insert(kb, doc, "说明 " + i, "一次退款的说明，后面还有很长很长很长很长的文字");
        }

        List<ChunkMatchEntity> results = mapper.searchKeywords(new UUID[]{kb}, null, "退款失败", 3);

        assertThat(results).hasSize(3).allSatisfy(row -> assertThat(row.getKbId()).isEqualTo(kb));
    }

    // Scenario: Better matches that fail the filter do not hide matching ones (the document ids a filter selected)
    @Test
    void betterMatchesOutsideTheDocumentsDoNotHideMatchingOnes() {
        UUID kb = insertKnowledgeBase("kb");
        UUID rule = insertDocument(kb, "rule.md");
        for (int i = 0; i < 200; i++) {
            insert(kb, rule, "退款失败 " + i, "退款失败 退款失败 退款失败");
        }
        UUID guide = insertDocument(kb, "guide.md");
        for (int i = 0; i < 3; i++) {
            insert(kb, guide, "说明 " + i, "一次退款的说明，后面还有很长很长很长很长的文字");
        }

        List<ChunkMatchEntity> results = mapper.searchKeywords(new UUID[]{kb}, new UUID[]{guide}, "退款失败", 3);

        assertThat(results).hasSize(3).allSatisfy(row -> assertThat(row.getDocId()).isEqualTo(guide));
    }

    @Test
    void noDocumentsMatchNothing() {
        UUID kb = insertKnowledgeBase("kb");
        insert(kb, insertDocument(kb, "doc.md"), "说明", "退款");

        assertThat(mapper.searchKeywords(new UUID[]{kb}, new UUID[0], "退款", 3)).isEmpty();
    }

    @Test
    void noKnowledgeBasesMatchNothing() {
        UUID kb = insertKnowledgeBase("kb");
        insert(kb, insertDocument(kb, "doc.md"), "说明", "退款");

        assertThat(mapper.searchKeywords(new UUID[0], null, "退款", 3)).isEmpty();
    }

    @Test
    void severalKnowledgeBasesAreOneListWithTheirNames() {
        UUID first = insertKnowledgeBase("First");
        UUID second = insertKnowledgeBase("Second");
        UUID firstDoc = insertDocument(first, "first.md");
        UUID secondDoc = insertDocument(second, "second.md");
        insert(first, firstDoc, "一个", "退款的说明");
        insert(second, secondDoc, "两个", "退款失败的说明");

        List<ChunkMatchEntity> results = mapper.searchKeywords(new UUID[]{first, second}, null, "退款失败", 1);

        assertThat(titles(results)).containsExactly("两个");
        assertThat(results.get(0).getKbId()).isEqualTo(second);
        assertThat(results.get(0).getDocId()).isEqualTo(secondDoc);
        assertThat(results.get(0).getKbName()).isEqualTo("Second");
        assertThat(results.get(0).getDocumentName()).isEqualTo("second.md");
        assertThat(results.get(0).getContent()).isEqualTo("退款失败的说明");
    }

    // Scenario: Tied sections keep one order
    @Test
    void tiedSectionsAreOrderedByTheirId() {
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            ids.add(insert(kb, doc, "退款", "退款的说明").getId());
        }
        // PostgreSQL orders uuids by their bytes, which is the order of their text.
        ids.sort(Comparator.comparing(UUID::toString));

        for (int repetition = 0; repetition < 5; repetition++) {
            assertThat(search(kb, "退款", 6)).extracting(ChunkMatchEntity::getId).containsExactlyElementsOf(ids);
        }
    }

    // Scenario: Tied sections keep one order (the limit takes the lowest ids among them)
    @Test
    void theLimitTakesTheLowestIdsAmongTiedSections() {
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            ids.add(insert(kb, doc, "退款", "退款的说明").getId());
        }
        ids.sort(Comparator.comparing(UUID::toString));

        assertThat(search(kb, "退款", 3)).extracting(ChunkMatchEntity::getId).containsExactlyElementsOf(ids.subList(0, 3));
    }

    // Scenario: Sections with more of the query's terms rank first (by score, not by id: six sections in random id
    // order, the term once to six times)
    @Test
    void sectionsAreRankedByScoreWhateverTheirIds() {
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        for (int times = 1; times <= 6; times++) {
            insert(kb, doc, "第" + times, "退款 ".repeat(times).trim());
        }

        assertThat(titles(search(kb, "退款", 6))).containsExactly("第6", "第5", "第4", "第3", "第2", "第1");
    }

    // The limit keeps the best-scoring sections, not the first by id
    @Test
    void theLimitKeepsTheBestScoringSections() {
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        for (int times = 1; times <= 10; times++) {
            insert(kb, doc, "第" + times, "退款 ".repeat(times).trim());
        }

        assertThat(titles(search(kb, "退款", 3))).containsExactly("第10", "第9", "第8");
    }

    @Test
    void atMostLimitAreReturned() {
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        for (int i = 0; i < 5; i++) {
            insert(kb, doc, "说明 " + i, "退款");
        }

        assertThat(search(kb, "退款", 3)).hasSize(3);
    }

    // Scenario: A deleted document is not found (its chunks go with it)
    @Test
    void theChunksOfADeletedDocumentAreNotFound() {
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        insert(kb, doc, "说明", "退款");

        jdbcTemplate.update("DELETE FROM document WHERE id = ?", doc);

        assertThat(search(kb, "退款", 3)).isEmpty();
    }

    @Test
    void aSectionWithoutContentIsFoundByItsTitle() {
        UUID kb = insertKnowledgeBase("kb");
        insert(kb, insertDocument(kb, "doc.md"), "退款", null);

        List<ChunkMatchEntity> results = search(kb, "退款", 3);

        assertThat(titles(results)).containsExactly("退款");
        assertThat(results.get(0).getContent()).isNull();
    }

    private List<ChunkMatchEntity> search(UUID kb, String query, int limit) {
        return mapper.searchKeywords(new UUID[]{kb}, null, query, limit);
    }

    private static List<String> titles(List<ChunkMatchEntity> rows) {
        return rows.stream().map(ChunkMatchEntity::getTitle).toList();
    }

    private ChunkEntity insert(UUID kbId, UUID docId, String title, String content) {
        ChunkEntity chunk = ChunkEntity.builder()
                .kbId(kbId).docId(docId).title(title).content(content).embedding(AWAY_FROM_EVERY_QUERY).build();
        mapper.insert(chunk);
        return chunk;
    }
}
