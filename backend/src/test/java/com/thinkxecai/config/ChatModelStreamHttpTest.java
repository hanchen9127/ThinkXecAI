package com.thinkxecai.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.agent.model.ModelStream;
import com.thinkxecai.agent.model.StreamedReply;
import com.thinkxecai.model.ChatModelNames;
import com.thinkxecai.model.TokenUsage;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.google.genai.autoconfigure.chat.GoogleGenAiChatProperties;
import org.springframework.ai.model.google.genai.autoconfigure.chat.GoogleGenAiConnectionProperties;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionEligibilityPredicate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Streams every chat model's real client against a local fake server (ADR 103): DeepSeek's and Qwen's requests ask
 * for their usage, and DeepSeek's for no thinking; each model's pieces arrive in order with the usage on the last;
 * a server error is tried by {@link ModelStream} three times, Gemini's SDK not retrying it as well.
 */
@SpringBootTest
class ChatModelStreamHttpTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String QWEN_PATH = "/compatible-mode/v1/chat/completions";
    private static final String GEMINI_PATH = "/v1beta/models/gemini-3.8-flash:streamGenerateContent";
    private static final List<Recorded> requests = new CopyOnWriteArrayList<>();
    private static final HttpServer fakeServer = startFakeServer();
    private static volatile boolean serverError;
    /** Gemini's answer sends its first piece, then holds the connection open until the test ends. */
    private static volatile boolean stall;
    private static volatile CountDownLatch released = new CountDownLatch(1);

    @Autowired
    private ChatClientRegistry registry;

    @Autowired
    private ModelStream modelStream;

    @Autowired
    private GoogleGenAiConnectionProperties geminiConnection;

    @Autowired
    private GoogleGenAiChatProperties geminiChat;

    @Autowired
    private ToolCallingManager toolCallingManager;

    @Autowired
    private RetryTemplate retryTemplate;

    @Autowired
    private ObjectProvider<ObservationRegistry> observationRegistry;

    @Autowired
    private ObjectProvider<ToolExecutionEligibilityPredicate> toolExecutionEligibilityPredicate;

    @DynamicPropertySource
    static void pointModelsAtFakeServer(DynamicPropertyRegistry properties) {
        String url = "http://127.0.0.1:" + fakeServer.getAddress().getPort();
        properties.add("thinkxecai.chat.gemini-base-url", () -> url);
        properties.add("spring.ai.google.genai.api-key", () -> "test-gemini-key");
        properties.add("spring.ai.deepseek.base-url", () -> url);
        properties.add("thinkxecai.chat.qwen.base-url", () -> url + "/compatible-mode");
        properties.add("thinkxecai.chat.qwen.api-key", () -> "test-qwen-key");
        properties.add("thinkxecai.chat.read-timeout", () -> "2s");
        properties.add("spring.ai.retry.backoff.initial-interval", () -> "10ms");
        properties.add("spring.ai.retry.backoff.max-interval", () -> "50ms");
    }

    @BeforeEach
    void reset() {
        serverError = false;
        stall = false;
        released = new CountDownLatch(1);
        requests.clear();
    }

    @AfterEach
    void release() {
        released.countDown();
    }

    @AfterAll
    static void stopFakeServer() {
        fakeServer.stop(0);
    }

    private List<ChatResponse> stream(String model) {
        return modelStream.stream(() -> registry.getForStreaming(model)
                        .prompt(new Prompt(List.of(new UserMessage("Which phones are out of stock?"))))
                        .stream().chatResponse())
                .collectList().block(Duration.ofSeconds(20));
    }

    private static String text(List<ChatResponse> pieces) {
        StringBuilder text = new StringBuilder();
        for (ChatResponse piece : pieces) {
            if (piece.getResult() != null && piece.getResult().getOutput().getText() != null) {
                text.append(piece.getResult().getOutput().getText());
            }
        }
        return text.toString();
    }

    private static TokenUsage lastUsage(List<ChatResponse> pieces) {
        return pieces.stream().map(p -> TokenUsage.from(p.getMetadata().getUsage())).filter(Objects::nonNull)
                .reduce((first, second) -> second).orElse(null);
    }

    // Scenarios: A streamed DeepSeek call answers without thinking; A streamed DeepSeek reply has its usage
    @Test
    void deepSeekStreamsWithoutThinkingAndAsksForItsUsage() throws IOException {
        List<ChatResponse> pieces = stream("deepseek-flash");

        assertThat(text(pieces)).isEqualTo("One phone is out of stock.");
        assertThat(StreamedReply.finished(pieces)).as("its last piece's finish reason reaches the app").isTrue();
        assertThat(lastUsage(pieces)).isEqualTo(new TokenUsage(11, 6, 17));
        JsonNode sent = JSON.readTree(requests.get(0).body());
        assertThat(requests.get(0).path()).isEqualTo("/chat/completions");
        assertThat(sent.get("stream").asBoolean()).isTrue();
        assertThat(sent.get("thinking").get("type").asText()).isEqualTo("disabled");
        assertThat(sent.get("stream_options").get("include_usage").asBoolean()).isTrue();
        assertThat(sent.toString()).contains("Which phones are out of stock?");
    }

    @Test
    void qwenStreamsAskingForItsUsageWithNoThinkingSetting() throws IOException {
        List<ChatResponse> pieces = stream("qwen3.8-flash");

        assertThat(text(pieces)).isEqualTo("One phone is out of stock.");
        assertThat(StreamedReply.finished(pieces)).as("its last piece's finish reason reaches the app").isTrue();
        assertThat(lastUsage(pieces)).isEqualTo(new TokenUsage(11, 6, 17));
        JsonNode sent = JSON.readTree(requests.get(0).body());
        assertThat(requests.get(0).path()).isEqualTo(QWEN_PATH);
        assertThat(sent.get("stream_options").get("include_usage").asBoolean()).isTrue();
        assertThat(sent.has("thinking")).isFalse();
    }

    @Test
    void geminiStreamsItsPiecesWithTheUsageOnTheLast() {
        List<ChatResponse> pieces = stream("gemini-3.8-flash");

        assertThat(text(pieces)).isEqualTo("One phone is out of stock.");
        assertThat(lastUsage(pieces)).isEqualTo(new TokenUsage(11, 6, 17));
        assertThat(requests).extracting(Recorded::path).containsExactly(GEMINI_PATH);
    }

    // Scenario: A server error is tried three times (a stream: by ModelStream only)
    @Test
    void aStreamThatGetsServerErrorsIsTriedThreeTimesForEveryModel() {
        serverError = true;
        for (String model : List.of("deepseek-flash", "qwen3.8-flash", "gemini-3.8-flash")) {
            requests.clear();

            assertThatThrownBy(() -> stream(model)).as(model).isInstanceOf(RuntimeException.class);

            assertThat(requests).as(model).hasSize(3);
        }
    }

    // Scenario: A stream that stalls fails the call (Gemini, whose SDK reads its stream on the thread that asks)
    @Test
    void aGeminiStreamThatStallsAfterItsFirstPieceFailsAfterTheReadTimeout() {
        stall = true;

        Throwable failure = assertTimeoutPreemptively(Duration.ofSeconds(10),
                () -> catchThrowable(() -> stream("gemini-3.8-flash")));

        assertThat(failure).hasRootCauseInstanceOf(TimeoutException.class);
        assertThat(requests).as("no retry after the first piece").hasSize(1);
    }

    // ADR 103: Gemini's streaming client cuts its whole stream after gemini-stream-timeout
    @Test
    void geminisStreamingClientCutsAStreamThatRunsPastItsCap() {
        stall = true;
        String url = "http://127.0.0.1:" + fakeServer.getAddress().getPort();
        ChatClient capped = new ChatModelConfig().streamingChatClients(geminiConnection, geminiChat, url,
                Duration.ofSeconds(1), toolCallingManager, retryTemplate, observationRegistry,
                toolExecutionEligibilityPredicate).byModel().get(ChatModelNames.GEMINI_FLASH);

        Throwable failure = assertTimeoutPreemptively(Duration.ofSeconds(10),
                () -> catchThrowable(() -> capped
                        .prompt(new Prompt(List.of(new UserMessage("Which phones are out of stock?"))))
                        .stream().chatResponse().collectList().block(Duration.ofSeconds(20))));

        assertThat(failure).isNotNull();
        assertThat(failure).hasMessageNotContaining("Timeout on blocking read");
    }

    private static HttpServer startFakeServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", ChatModelStreamHttpTest::answer);
            server.setExecutor(Executors.newCachedThreadPool());
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException("Cannot start the fake chat model server", e);
        }
    }

    /** Answers as a streamed Gemini call or an OpenAI-style streamed completion (DeepSeek, Qwen), by path. */
    private static void answer(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        requests.add(new Recorded(path, new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
        if (serverError) {
            respond(exchange, 503, "application/json", "{\"error\":{\"code\":503,\"message\":\"overloaded\"}}");
            return;
        }
        if (stall && path.startsWith("/v1beta/")) {
            holdAfterFirstPiece(exchange);
            return;
        }
        respond(exchange, 200, "text/event-stream", path.startsWith("/v1beta/") ? geminiPieces() : completionPieces());
    }

    private static String completionPieces() {
        String piece = "data: {\"id\":\"c1\",\"object\":\"chat.completion.chunk\",\"created\":1760745600,"
                + "\"model\":\"m\",\"choices\":[{\"index\":0,\"delta\":{%s},\"finish_reason\":%s}]}\n\n";
        return piece.formatted("\"role\":\"assistant\",\"content\":\"One phone \"", "null")
                + piece.formatted("\"content\":\"is out of stock.\"", "\"stop\"")
                + "data: {\"id\":\"c1\",\"object\":\"chat.completion.chunk\",\"created\":1760745600,\"model\":\"m\","
                + "\"choices\":[],\"usage\":{\"prompt_tokens\":11,\"completion_tokens\":6,\"total_tokens\":17}}\n\n"
                + "data: [DONE]\n\n";
    }

    private static String geminiPieces() {
        String piece = "data: {\"candidates\":[{\"index\":0,%s\"content\":{\"role\":\"model\",\"parts\":"
                + "[{\"text\":\"%s\"}]}}],\"modelVersion\":\"gemini-3.8-flash\"%s}\r\n\r\n";
        return piece.formatted("", "One phone ", "")
                + piece.formatted("\"finishReason\":\"STOP\",", "is out of stock.",
                ",\"usageMetadata\":{\"promptTokenCount\":11,\"candidatesTokenCount\":6,\"totalTokenCount\":17}");
    }

    private static void holdAfterFirstPiece(HttpExchange exchange) {
        String first = "data: {\"candidates\":[{\"index\":0,\"content\":{\"role\":\"model\",\"parts\":"
                + "[{\"text\":\"One phone \"}]}}],\"modelVersion\":\"gemini-3.8-flash\"}\r\n\r\n";
        try (OutputStream out = exchange.getResponseBody()) {
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            out.write(first.getBytes(StandardCharsets.UTF_8));
            out.flush();
            released.await(30, TimeUnit.SECONDS);
        } catch (IOException e) {
            // The client has gone; nothing more to send.
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void respond(HttpExchange exchange, int status, String type, String body) {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        try (OutputStream out = exchange.getResponseBody()) {
            exchange.getResponseHeaders().set("Content-Type", type);
            exchange.sendResponseHeaders(status, bytes.length);
            out.write(bytes);
        } catch (IOException e) {
            // The client has gone; nothing to answer.
        }
    }

    private record Recorded(String path, String body) {
    }

}
