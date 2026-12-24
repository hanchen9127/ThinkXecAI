package com.thinkxecai.agent.model;

import com.fasterxml.jackson.core.JsonParseException;
import com.google.genai.errors.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.io.IOException;
import java.net.ConnectException;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

/** Which model failures are tried again, for every model in one place (ADR 039, ADR 103). */
class TransientModelFailuresTest {

    private static WebClientResponseException status(int code) {
        return WebClientResponseException.create(code, "status", null, null, null);
    }

    @Test
    void timeoutsNetworkErrorsAndServerErrorsAreTransient() {
        assertThat(TransientModelFailures.isTransient(new TimeoutException())).isTrue();
        assertThat(TransientModelFailures.isTransient(new ConnectException("refused"))).isTrue();
        assertThat(TransientModelFailures.isTransient(status(503))).isTrue();
        assertThat(TransientModelFailures.isTransient(status(500))).isTrue();
        assertThat(TransientModelFailures.isTransient(new HttpServerErrorException(HttpStatus.BAD_GATEWAY))).isTrue();
        assertThat(TransientModelFailures.isTransient(new RuntimeException("wrapped", new IOException("reset"))))
                .as("found in the cause chain").isTrue();
    }

    @Test
    void clientErrorsAndOtherFailuresAreNot() {
        assertThat(TransientModelFailures.isTransient(status(400))).isFalse();
        assertThat(TransientModelFailures.isTransient(status(429))).as("only Gemini's SDK retries 429").isFalse();
        assertThat(TransientModelFailures.isTransient(new HttpClientErrorException(HttpStatus.UNAUTHORIZED)))
                .isFalse();
        assertThat(TransientModelFailures.isTransient(new IllegalStateException("bad reply"))).isFalse();
        // A piece that is not valid JSON, as Spring AI wraps it: an IOException, but not a network one.
        assertThat(TransientModelFailures.isTransient(new RuntimeException("Failed to json",
                new JsonParseException(null, "Unexpected character")))).isFalse();
    }

    @Test
    void geminisSdkErrorsAreTransientAsTheSdkRetriesThem() {
        assertThat(TransientModelFailures.isTransient(new ApiException(503, "UNAVAILABLE", "busy"))).isTrue();
        assertThat(TransientModelFailures.isTransient(new ApiException(429, "RESOURCE_EXHAUSTED", "quota"))).isTrue();
        assertThat(TransientModelFailures.isTransient(new ApiException(408, "DEADLINE", "slow"))).isTrue();
        assertThat(TransientModelFailures.isTransient(new RuntimeException("Failed to generate content",
                new ApiException(400, "INVALID_ARGUMENT", "bad")))).isFalse();
    }

}
