package com.thinkxecai.agent.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.core.ResolvableType;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.MediaType;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** What a streamed request asks for that Spring AI's record cannot say (ADR 103). */
class StreamRequestEncoderTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static JsonNode encode(boolean withoutThinking, Map<String, Object> request) throws Exception {
        StreamRequestEncoder encoder = new StreamRequestEncoder(new ObjectMapper(), withoutThinking);
        DataBuffer buffer = encoder.encodeValue(request, DefaultDataBufferFactory.sharedInstance,
                ResolvableType.forInstance(request), MediaType.APPLICATION_JSON, Map.of());
        return JSON.readTree(buffer.toString(StandardCharsets.UTF_8));
    }

    // Scenarios: A streamed DeepSeek call answers without thinking; A streamed DeepSeek reply has its usage
    @Test
    void aStreamedDeepSeekRequestAsksForItsUsageAndNoThinking() throws Exception {
        JsonNode sent = encode(true, Map.of("model", "deepseek-flash", "stream", true));

        assertThat(sent.get("model").asText()).isEqualTo("deepseek-flash");
        assertThat(sent.get("stream").asBoolean()).isTrue();
        assertThat(sent.get("stream_options").get("include_usage").asBoolean()).isTrue();
        assertThat(sent.get("thinking").get("type").asText()).isEqualTo("disabled");
    }

    @Test
    void aStreamedQwenRequestAsksForItsUsageAndCarriesNoThinkingSetting() throws Exception {
        JsonNode sent = encode(false, Map.of("model", "qwen3.8-flash", "stream", true));

        assertThat(sent.get("stream_options").get("include_usage").asBoolean()).isTrue();
        assertThat(sent.has("thinking")).isFalse();
    }

    @Test
    void aRequestThatDoesNotStreamIsWrittenUnchanged() throws Exception {
        JsonNode sent = encode(true, Map.of("model", "deepseek-flash", "stream", false));

        assertThat(sent).isEqualTo(JSON.readTree("{\"model\": \"deepseek-flash\", \"stream\": false}"));
    }

}
