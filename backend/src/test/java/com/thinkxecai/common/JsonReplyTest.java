package com.thinkxecai.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Reading a model reply that should be one JSON object. */
class JsonReplyTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void oneObjectIsReadAlsoInACodeFence() {
        assertThat(JsonReply.object(objectMapper, " {\"a\": 1} ")).get().extracting(node -> node.get("a").asInt())
                .isEqualTo(1);
        assertThat(JsonReply.object(objectMapper, "```json\n{\"a\": 2}\n```")).isPresent();
        assertThat(JsonReply.object(objectMapper, "```\n{\"a\": 3}\n```")).isPresent();
    }

    @Test
    void anythingElseIsNothing() {
        assertThat(JsonReply.object(objectMapper, null)).isEmpty();
        assertThat(JsonReply.object(objectMapper, "")).isEmpty();
        assertThat(JsonReply.object(objectMapper, "[{\"a\": 1}]")).isEmpty();
        assertThat(JsonReply.object(objectMapper, "Here it is: {\"a\": 1}")).isEmpty();
        assertThat(JsonReply.object(objectMapper, "\"text\"")).isEmpty();
    }

}
