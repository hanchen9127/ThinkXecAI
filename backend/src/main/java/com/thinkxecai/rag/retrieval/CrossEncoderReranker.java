package com.thinkxecai.rag.retrieval;

import com.thinkxecai.rag.embedding.EmbeddingInput;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedRuntimeException;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Re-ranks with the cross-encoder behind the {@code reranker} service (Text Embeddings Inference, ADR 086):
 * one request with every candidate's heading path and content, no retry.
 * <p>
 * The answer must score each candidate exactly once, with a finite number. A left-out or repeated one would
 * otherwise lose or double a section without anyone noticing.
 * <p>
 * Failures carry the HTTP status or the kind of error, never the service's answer, the query, or section text.
 */
@Slf4j
@Component
public class CrossEncoderReranker implements Reranker {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

    private final RestClient restClient;

    public CrossEncoderReranker(@Value("${thinkxecai.rerank.base-url}") String baseUrl,
                                @Value("${thinkxecai.rerank.read-timeout}") Duration readTimeout) {
        if (readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalStateException("thinkxecai.rerank.read-timeout must be positive, but is " + readTimeout);
        }
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient());
        requestFactory.setReadTimeout(readTimeout);
        this.restClient = RestClient.builder()
                .baseUrl(httpAddress(baseUrl))
                .requestFactory(requestFactory)
                .build();
    }

    /** Package-private for the test. */
    static HttpClient httpClient() {
        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
    }

    /** Checked at startup: an empty or malformed address would otherwise show only at the first search. */
    private static URI httpAddress(String baseUrl) {
        try {
            URI uri = new URI(baseUrl);
            if (uri.getHost() != null && uri.getPort() <= 65535
                    && ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))) {
                return uri;
            }
        } catch (URISyntaxException e) {
            // refused below
        }
        throw new IllegalStateException("thinkxecai.rerank.base-url must be an address such as "
                + "http://127.0.0.1:8081, but is \"" + baseUrl + "\"");
    }

    @Override
    public List<RetrievedChunk> rerank(String query, List<RetrievedChunk> candidates, int limit) {
        // The service refuses an empty list.
        if (candidates.isEmpty()) {
            return List.of();
        }
        double[] scores = scores(query, candidates);
        // A stable sort: equal scores keep the candidates' order, whatever order the service lists them in.
        List<Integer> best = IntStream.range(0, scores.length).boxed()
                .sorted(Comparator.comparingDouble((Integer index) -> scores[index]).reversed())
                .limit(limit)
                .toList();
        List<RetrievedChunk> reranked = new ArrayList<>(best.size());
        for (int index : best) {
            RetrievedChunk chunk = candidates.get(index);
            reranked.add(chunk.rankedAgain(reranked.size() + 1, chunk.provenance().reranked(scores[index])));
        }
        return reranked;
    }

    /** Each candidate's score, at the candidate's index. */
    private double[] scores(String query, List<RetrievedChunk> candidates) {
        Score[] answer;
        try {
            answer = restClient.post()
                    .uri("/rerank")
                    .accept(MediaType.APPLICATION_JSON)
                    .body(new Request(query, candidates.stream().map(CrossEncoderReranker::text).toList(), false))
                    .retrieve()
                    .body(Score[].class);
        } catch (RestClientResponseException e) {
            throw failure("HTTP " + e.getStatusCode().value());
        } catch (NestedRuntimeException e) {
            // Every RestClientException, and the conversion errors that are not one; the cause names the problem.
            throw failure((e.getCause() == null ? e : e.getCause()).getClass().getSimpleName());
        }
        return checked(answer, candidates.size());
    }

    /**
     * The section's heading path, and its content when it has any: many sections share a title, and only the path
     * says what they are about (ADR 090). The path is written as it is embedded (ADR 081).
     */
    private static String text(RetrievedChunk chunk) {
        String path = EmbeddingInput.path(chunk.title(), chunk.headingPath());
        return chunk.content().isBlank() ? path : path + "\n\n" + chunk.content();
    }

    private static double[] checked(Score[] answer, int candidates) {
        if (answer == null || answer.length != candidates) {
            throw failure((answer == null ? "no" : answer.length) + " scores for " + candidates + " candidates");
        }
        double[] scores = new double[candidates];
        boolean[] scored = new boolean[candidates];
        for (Score score : answer) {
            if (score == null || score.index() == null || score.index() < 0 || score.index() >= candidates
                    || scored[score.index()]) {
                throw failure("a candidate that was not sent, or scored twice");
            }
            if (score.score() == null || !Double.isFinite(score.score())) {
                throw failure("a score that is not a finite number");
            }
            scored[score.index()] = true;
            scores[score.index()] = score.score();
        }
        return scores;
    }

    /** Logged here too: a knowledge tool's caller logs only the exception's class. */
    private static IllegalStateException failure(String reason) {
        log.warn("Re-ranking failed: {}", reason);
        return new IllegalStateException("Re-ranking failed: " + reason);
    }

    private record Request(String query, List<String> texts, boolean raw_scores) {
    }

    /** Boxed, so a missing field is noticed instead of read as 0. */
    private record Score(Integer index, Double score) {
    }

}
