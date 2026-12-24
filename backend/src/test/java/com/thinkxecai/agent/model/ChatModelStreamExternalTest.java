package com.thinkxecai.agent.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.thinkxecai.model.TokenUsage;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import reactor.core.publisher.Flux;

/**
 * Streams calls to the real DeepSeek and Gemini APIs the way a chat run does (ADR 103): through the streaming
 * clients and {@link ModelStream}, with the pieces joined by {@link StreamedReply}. Needs real
 * {@code THINKXECAI_DEEPSEEK_API_KEY} and {@code THINKXECAI_GEMINI_API_KEY}; costs a few short requests. Qwen is not
 * called: it streams through the same client as DeepSeek, which the local HTTP tests cover.
 */
@Tag("external")
@SpringBootTest
class ChatModelStreamExternalTest {

    private static final Logger log = LoggerFactory.getLogger(ChatModelStreamExternalTest.class);
    private static final String DATE = "2026-10-19";

    @Autowired
    private ChatClientRegistry chatClientRegistry;

    @Autowired
    private ModelStream modelStream;

    @ParameterizedTest
    @ValueSource(strings = {"deepseek-flash", "gemini-3.8-flash"})
    void aStreamedAnswerJoinsIntoTextWithItsUsage(String model) {
        ChatClient client = chatClientRegistry.getForStreaming(model);

        Streamed reply = stream(() -> client.prompt()
                .user("Count from one to ten in English words, separated by spaces, and nothing else.")
                .stream().chatResponse());

        log.info("{} streamed {} pieces: \"{}\", usage {}", model, reply.pieces, reply.text(), reply.usage());
        assertThat(reply.text()).containsIgnoringCase("one").containsIgnoringCase("ten");
        assertThat(reply.usage()).isNotNull();
        assertThat(reply.usage().totalTokens()).isPositive();
    }

    @ParameterizedTest
    @ValueSource(strings = {"deepseek-flash", "gemini-3.8-flash"})
    void aStreamedToolCallJoinsIntoOneCallAndItsAnswerStreamsToo(String model) {
        ChatClient client = chatClientRegistry.getForStreaming(model);
        AtomicInteger toolRuns = new AtomicInteger();
        ToolCallback getDate = dateTool(toolRuns);
        List<Message> conversation = List.of(new SystemMessage("Answer briefly."),
                new UserMessage("What is today's date? Use the getDate tool."));

        Streamed first = stream(() -> client.prompt().messages(conversation).toolCallbacks(getDate)
                .stream().chatResponse());

        AssistantMessage call = first.response.getResult().getOutput();
        log.info("{} streamed {} pieces: text \"{}\", calls {}, usage {}", model, first.pieces, call.getText(),
                call.getToolCalls(), first.usage());
        assertThat(call.getToolCalls()).extracting(AssistantMessage.ToolCall::name).containsExactly("getDate");
        assertThat(first.usage()).isNotNull();
        AssistantMessage.ToolCall toolCall = call.getToolCalls().get(0);
        ToolResponseMessage result = ToolResponseMessage.builder()
                .responses(List.of(new ToolResponseMessage.ToolResponse(toolCall.id(), toolCall.name(),
                        "{\"date\":\"" + DATE + "\"}")))
                .build();

        Streamed second = stream(() -> client.prompt()
                .messages(List.of(conversation.get(0), conversation.get(1), call, result))
                .toolCallbacks(getDate).stream().chatResponse());

        log.info("{} streamed {} pieces: \"{}\"", model, second.pieces, second.text());
        assertThat(second.response.getResult().getOutput().hasToolCalls()).isFalse();
        assertThat(second.text()).containsAnyOf(DATE, "19");
        assertThat(toolRuns).hasValue(0);
    }

    private Streamed stream(Supplier<Flux<ChatResponse>> call) {
        List<ChatResponse> pieces = modelStream.stream(call).collectList().block();
        assertThat(pieces).isNotEmpty();
        ChatResponse joined = StreamedReply.join(pieces);
        assertThat(joined).isNotNull();
        return new Streamed(joined, pieces.size());
    }

    private record Streamed(ChatResponse response, int pieces) {

        String text() {
            String text = response.getResult().getOutput().getText();
            return text == null ? "" : text;
        }

        TokenUsage usage() {
            return TokenUsage.from(response.getMetadata().getUsage());
        }
    }

    private static ToolCallback dateTool(AtomicInteger runs) {
        return new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return ToolDefinition.builder()
                        .name("getDate")
                        .description("Returns today's date as yyyy-MM-dd.")
                        .inputSchema("{\"type\":\"object\",\"properties\":{}}")
                        .build();
            }

            @Override
            public String call(String toolInput) {
                runs.incrementAndGet();
                return DATE;
            }
        };
    }

}
