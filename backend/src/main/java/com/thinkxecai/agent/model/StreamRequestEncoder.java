package com.thinkxecai.agent.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.core.ResolvableType;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.http.codec.json.Jackson2JsonEncoder;
import org.springframework.lang.Nullable;
import org.springframework.util.MimeType;

import java.util.Map;

/**
 * Writes a streamed chat completion as Spring AI's request record does, plus what the record has no field for
 * (ADR 103): {@code "stream_options": {"include_usage": true}}, so the last piece carries the token usage, and for
 * DeepSeek {@code "thinking": {"type": "disabled"}}, as its plain calls send (ADR 100). Used only by the streaming
 * clients of DeepSeek and Qwen; a request that does not stream is written unchanged.
 */
public class StreamRequestEncoder extends Jackson2JsonEncoder {

    private final boolean withoutThinking;

    public StreamRequestEncoder(ObjectMapper mapper, boolean withoutThinking) {
        super(mapper);
        this.withoutThinking = withoutThinking;
    }

    @Override
    public DataBuffer encodeValue(Object value, DataBufferFactory bufferFactory, ResolvableType valueType,
                                  @Nullable MimeType mimeType, @Nullable Map<String, Object> hints) {
        JsonNode tree = getObjectMapper().valueToTree(value);
        if (tree instanceof ObjectNode request && request.path("stream").asBoolean(false)) {
            request.putObject("stream_options").put("include_usage", true);
            if (withoutThinking) {
                request.putObject("thinking").put("type", "disabled");
            }
        }
        return super.encodeValue(tree, bufferFactory, ResolvableType.forInstance(tree), mimeType, hints);
    }

}
