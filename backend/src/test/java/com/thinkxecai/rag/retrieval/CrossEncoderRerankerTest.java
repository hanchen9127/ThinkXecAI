package com.thinkxecai.rag.retrieval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.assertj.core.util.Throwables;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs the re-ranker against a local fake of the service; no model and no network. */
@ExtendWith(OutputCaptureExtension.class)
class CrossEncoderRerankerTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Duration LONG_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration SHORT_TIMEOUT = Duration.ofMillis(500);

    @FunctionalInterface
    private interface Answer {
        void answer(HttpExchange exchange) throws IOException, InterruptedException;
    }

    private final List<String> requestLines = new CopyOnWriteArrayList<>();
    private final List<String> bodies = new CopyOnWriteArrayList<>();
    private final List<Headers> headers = new CopyOnWriteArrayList<>();
    private final CountDownLatch testOver = new CountDownLatch(1);
    private ExecutorService executor;
    private HttpServer server;
    private String baseUrl;
    private volatile Answer answer;

    @BeforeEach
    void startFakeService() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newCachedThreadPool();
        server.setExecutor(executor);
        server.createContext("/", exchange -> {
            requestLines.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            headers.add(exchange.getRequestHeaders());
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            try {
                answer.answer(exchange);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopFakeService() {
        testOver.countDown();
        server.stop(0);
        executor.shutdownNow();
    }

    @Test
    void theBestScoredSectionsComeFirstRankedFrom1() {
        answers("[{\"index\":1,\"score\":0.9},{\"index\":2,\"score\":0.5},{\"index\":0,\"score\":0.2}]");
        List<RetrievedChunk> candidates = List.of(section("A"), section("B"), section("C"));

        List<RetrievedChunk> result = rerank(candidates, 2);

        assertThat(result).extracting(RetrievedChunk::chunkId)
                .containsExactly(candidates.get(1).chunkId(), candidates.get(2).chunkId());
        assertThat(result).extracting(RetrievedChunk::rank).containsExactly(1, 2);
        assertThat(result).extracting(chunk -> chunk.provenance().rerankScore()).containsExactly(0.9, 0.5);
    }

    @Test
    void theOrderComesFromTheScoresNotFromTheAnswersOrder() {
        answers("[{\"index\":0,\"score\":0.2},{\"index\":1,\"score\":0.9}]");

        assertThat(rerank(List.of(section("A"), section("B")), 5)).extracting(RetrievedChunk::title)
                .containsExactly("B", "A");
    }

    @Test
    void equalScoresKeepTheCandidatesOrder() {
        answers("[{\"index\":2,\"score\":0.5},{\"index\":1,\"score\":0.5},{\"index\":0,\"score\":0.5}]");

        assertThat(rerank(List.of(section("A"), section("B"), section("C")), 3)).extracting(RetrievedChunk::title)
                .containsExactly("A", "B", "C");
    }

    @Test
    void everythingElseAboutTheSectionIsKept() {
        answers("[{\"index\":0,\"score\":0.75}]");
        DocumentMetadata metadata = new DocumentMetadata("policy", null, null, List.of("v1"), List.of());
        RetrievedChunk found = new RetrievedChunk(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "Title",
                List.of(), "Content", "guide.md", "kb", 7, new Provenance(2, 1, 0.03, null), metadata);

        assertThat(rerank(List.of(found), 3)).containsExactly(new RetrievedChunk(found.chunkId(), found.documentId(),
                found.kbId(), "Title", List.of(), "Content", "guide.md", "kb", 1, new Provenance(2, 1, 0.03, 0.75),
                metadata));
    }

    @Test
    void oneRequestSendsTheQueryAndEachHeadingPathWithItsContent() throws IOException {
        answers("[{\"index\":0,\"score\":0.9},{\"index\":1,\"score\":0.5},{\"index\":2,\"score\":0.1}]");

        rerank(List.of(section(List.of("订单", "退款说明"), "七天内可退。"), section(List.of("Orders", "Refunds"), ""),
                section("Only a title", "")), 3);

        assertThat(requestLines).containsExactly("POST /rerank");
        assertThat(headers.get(0).get("Content-Type")).containsExactly("application/json");
        assertThat(headers.get(0).get("Accept")).containsExactly("application/json");
        // Sent by a client that is not httpClient(): the JDK's default one asks to change to HTTP/2.
        assertThat(headers.get(0).containsKey("Upgrade")).isFalse();
        JsonNode body = JSON.readTree(bodies.get(0));
        assertThat(body.get("query").asText()).isEqualTo("the query");
        assertThat(body.get("texts")).extracting(JsonNode::asText)
                .containsExactly("订单 > 退款说明\n\n七天内可退。", "Orders > Refunds", "Only a title");
        assertThat(body.get("raw_scores").isBoolean()).isTrue();
        assertThat(body.get("raw_scores").asBoolean()).isFalse();
    }

    @Test
    void noCandidatesMeansAnEmptyResultWithoutACall() {
        answers("[]");

        assertThat(rerank(List.of(), 3)).isEmpty();
        assertThat(requestLines).isEmpty();
    }

    @Test
    void aServiceThatIsNotRunningFailsTheSearch() {
        server.stop(0);

        assertThatThrownBy(() -> rerank(List.of(section("A")), 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Re-ranking failed: ConnectException");
    }

    @Test
    @Timeout(20)
    void aServiceThatDoesNotAnswerFailsTheSearchAfterTheReadTimeout() {
        answer = exchange -> testOver.await();

        assertThatThrownBy(() -> rerank(List.of(section("A")), 1, SHORT_TIMEOUT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("Re-ranking failed: ");
        assertThat(requestLines).hasSize(1);
    }

    /** The headers arrive in time, the rest of the answer never does. */
    @Test
    @Timeout(20)
    void anAnswerThatStopsHalfwayFailsTheSearchAfterTheReadTimeout() {
        answer = exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write("[{\"index\":0,".getBytes(StandardCharsets.UTF_8));
            exchange.getResponseBody().flush();
            testOver.await();
        };

        assertThatThrownBy(() -> rerank(List.of(section("A")), 1, SHORT_TIMEOUT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("Re-ranking failed: ");
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 422, 429, 500, 503})
    void anErrorStatusFailsTheSearchAfterOneRequest(int status) {
        answer = exchange -> respond(exchange, status, "{\"error\":\"refused\"}");

        assertThatThrownBy(() -> rerank(List.of(section("A")), 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Re-ranking failed: HTTP " + status);
        assertThat(requestLines).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "[{\"index\":0,\"score\":0.9}]",
            "[{\"index\":0,\"score\":0.9},{\"index\":0,\"score\":0.8}]",
            "[{\"index\":0,\"score\":0.9},{\"index\":1,\"score\":0.8},{\"index\":1,\"score\":0.7}]",
            "[{\"index\":0,\"score\":0.9},{\"index\":2,\"score\":0.8}]",
            "[{\"index\":0,\"score\":0.9},{\"index\":-1,\"score\":0.8}]",
            "[{\"index\":0,\"score\":0.9},{\"score\":0.8}]",
            "[{\"index\":0,\"score\":0.9},{\"index\":1}]",
            "[{\"index\":0,\"score\":0.9},{\"index\":1,\"score\":\"NaN\"}]",
            "[{\"index\":0,\"score\":0.9},null]",
            "[]",
            "null",
            "",
            "{\"results\":[]}",
            "not json"
    })
    void anAnswerThatDoesNotScoreEveryCandidateOnceFailsTheSearch(String body) {
        answers(body);

        assertThatThrownBy(() -> rerank(List.of(section("A"), section("B")), 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("Re-ranking failed: ");
        assertThat(requestLines).hasSize(1);
    }

    /** Such as another program's web page on the configured port. */
    @Test
    void anAnswerThatIsNotJsonFailsTheSearch() {
        answer = exchange -> respond(exchange, 200, "text/html", "<html></html>");

        assertThatThrownBy(() -> rerank(List.of(section("A")), 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Re-ranking failed: UnknownContentTypeException");
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 500})
    void aFailureNeverShowsTheQueryOrTheSections(int status, CapturedOutput output) {
        answer = exchange -> respond(exchange, status, "\"echo: the query, secret content\"");

        assertThatThrownBy(() -> rerank(List.of(section("A", "secret content")), 1))
                .satisfies(failure -> assertThat(failure).hasStackTraceContaining("Re-ranking failed: "))
                .satisfies(failure -> assertThat(Throwables.getStackTrace(failure))
                        .doesNotContain("the query", "secret content"));
        assertThat(output).contains("Re-ranking failed: ").doesNotContain("the query", "secret content");
    }

    @Test
    void aReadTimeoutThatIsNotPositiveIsRefused() {
        assertThatThrownBy(() -> new CrossEncoderReranker(baseUrl, Duration.ZERO))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("thinkxecai.rerank.read-timeout must be positive, but is PT0S");
        assertThatThrownBy(() -> new CrossEncoderReranker(baseUrl, Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "127.0.0.1:8081", "localhost:8081", "ftp://127.0.0.1:8081", "http:127.0.0.1:8081",
            "http://", "http://127.0.0.1:65536", "/rerank"})
    void aBaseUrlThatIsNotAnHttpAddressIsRefused(String address) {
        assertThatThrownBy(() -> new CrossEncoderReranker(address, LONG_TIMEOUT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("thinkxecai.rerank.base-url must be an address such as http://127.0.0.1:8081, but is \""
                        + address + "\"");
    }

    @Test
    void anHttpsBaseUrlAndTheHighestPortAreAccepted() {
        assertThatCode(() -> {
            new CrossEncoderReranker("https://reranker.example", LONG_TIMEOUT);
            new CrossEncoderReranker("http://127.0.0.1:65535", LONG_TIMEOUT);
        }).doesNotThrowAnyException();
    }

    /** Read from the file itself: the environment of a local run may set THINKXECAI_RERANK_BASE_URL. */
    @Test
    void theDefaultsAreTheLocalServiceAndTenSeconds() throws IOException {
        PropertySource<?> yaml = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yaml")).get(0);

        assertThat(yaml.getProperty("thinkxecai.rerank.base-url").toString())
                .isEqualTo("${THINKXECAI_RERANK_BASE_URL:http://127.0.0.1:8081}");
        assertThat(yaml.getProperty("thinkxecai.rerank.read-timeout").toString()).isEqualTo("10s");
    }

    @Test
    void theClientGivesUpConnectingAfterFiveSecondsAndSpeaksHttp11() {
        HttpClient client = CrossEncoderReranker.httpClient();

        assertThat(client.connectTimeout()).contains(Duration.ofSeconds(5));
        assertThat(client.version()).isEqualTo(HttpClient.Version.HTTP_1_1);
    }

    @Test
    void aBaseUrlMayEndWithASlash() {
        answers("[{\"index\":0,\"score\":0.9}]");

        new CrossEncoderReranker(baseUrl + "/", LONG_TIMEOUT).rerank("the query", List.of(section("A")), 1);

        assertThat(requestLines).containsExactly("POST /rerank");
    }

    private List<RetrievedChunk> rerank(List<RetrievedChunk> candidates, int limit) {
        return rerank(candidates, limit, LONG_TIMEOUT);
    }

    private List<RetrievedChunk> rerank(List<RetrievedChunk> candidates, int limit, Duration readTimeout) {
        return new CrossEncoderReranker(baseUrl, readTimeout).rerank("the query", candidates, limit);
    }

    private void answers(String body) {
        answer = exchange -> respond(exchange, 200, body);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        respond(exchange, status, "application/json", body);
    }

    private static void respond(HttpExchange exchange, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static RetrievedChunk section(String title) {
        return section(title, "Content of " + title);
    }

    private static RetrievedChunk section(List<String> path, String content) {
        return new RetrievedChunk(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), path.get(path.size() - 1),
                path, content, "guide.md", "kb", 1, Provenance.dense(1), null);
    }

    private static RetrievedChunk section(String title, String content) {
        return new RetrievedChunk(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), title, List.of(), content,
                "guide.md", "kb", 1, Provenance.dense(1), null);
    }

}
