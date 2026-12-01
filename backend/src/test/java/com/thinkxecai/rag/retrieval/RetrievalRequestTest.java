package com.thinkxecai.rag.retrieval;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RetrievalRequestTest {

    private static final List<UUID> ONE_KB = List.of(UUID.randomUUID());

    @Test
    void aRequestNeedsAKnowledgeBase() {
        assertThatThrownBy(() -> new RetrievalRequest("q", List.of(), MetadataFilter.NONE, 3))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A retrieval needs at least one knowledge base");
    }

    @Test
    void kMustBeAtLeastOne() {
        assertThatThrownBy(() -> new RetrievalRequest("q", ONE_KB, MetadataFilter.NONE, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("k must be at least 1, got 0");
    }

    @Test
    void theKnowledgeBaseListIsCopied() {
        List<UUID> kbIds = new ArrayList<>(ONE_KB);
        RetrievalRequest request = new RetrievalRequest("q", kbIds, MetadataFilter.NONE, 3);

        kbIds.add(UUID.randomUUID());

        assertThat(request.kbIds()).hasSize(1);
    }

    @Test
    void onlyAFilterWithoutConditionsIsEmpty() {
        assertThat(MetadataFilter.NONE.isEmpty()).isTrue();
        assertThat(new MetadataFilter(null, null, null, null).isEmpty()).isTrue();
        assertThat(new MetadataFilter(null, "v2", null, null).isEmpty()).isFalse();
        assertThat(new MetadataFilter(null, null, List.of("guide"), null).isEmpty()).isFalse();
    }

}
