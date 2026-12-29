package com.thinkxecai.common;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JsonTextTest {

    /** Like the mapper Spring Boot injects: its auto-configuration turns these two off by default. */
    private static final ObjectMapper SPRING = Jackson2ObjectMapperBuilder.json()
            .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS,
                    SerializationFeature.WRITE_DURATIONS_AS_TIMESTAMPS)
            .build();

    private static final Instant AT = Instant.parse("2026-12-29T10:15:30Z");

    @Test
    void writeStoresJsonNullForNull() {
        assertThat(JsonText.writePlain(null, null)).isEqualTo("null");
    }

    @Test
    void writeOrNullLeavesNullEmpty() {
        assertThat(JsonText.writeOrNull(SPRING, null, null)).isNull();
        assertThat(JsonText.writeOrNull(SPRING, List.of(1, 2), null)).isEqualTo("[1,2]");
    }

    @Test
    void readOrNullReadsANullColumnAsNull() {
        TypeReference<Map<String, Integer>> type = new TypeReference<>() { };

        assertThat(JsonText.readPlainOrNull(null, type, null)).isNull();
        assertThat(JsonText.readPlainOrNull("{\"k\":10}", type, null)).containsEntry("k", 10);
    }

    @Test
    void readTakesAClass() {
        assertThat(JsonText.readPlain("[\"a\"]", List.class, null)).containsExactly("a");
    }

    @Test
    void readPlainTreeReadsATree() throws Exception {
        assertThat(JsonText.readPlainTree("{\"k\":[1]}").path("k").path(0).asInt()).isEqualTo(1);
    }

    @Test
    void theCallersMapperDecidesTheText() {
        // Spring's mapper writes a date as ISO text; the plain one cannot write it at all, so the two are never swapped.
        assertThat(JsonText.write(SPRING, Map.of("at", AT), null)).isEqualTo("{\"at\":\"2026-12-29T10:15:30Z\"}");
        assertThatThrownBy(() -> JsonText.writePlain(Map.of("at", AT), "dates need Spring's mapper"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("dates need Spring's mapper");
    }

    @Test
    void aFailureWithoutAMessageReadsAsItsCause() {
        assertThatThrownBy(() -> JsonText.readPlain("{", Map.class, null))
                .isInstanceOf(IllegalStateException.class)
                .satisfies(e -> assertThat(e.getMessage()).isEqualTo(e.getCause().toString()));
    }

    @Test
    void aFailureKeepsTheCallersMessage() {
        assertThatThrownBy(() -> JsonText.readPlainOrNull("{", new TypeReference<Map<String, Object>>() { },
                "Stored JSON could not be read"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Stored JSON could not be read");
    }

}
