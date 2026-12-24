package com.thinkxecai.agent.model;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.google.genai.errors.ApiException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.io.IOException;
import java.util.concurrent.TimeoutException;

/**
 * Which failures of a model call are worth trying again, for every model in one place (ADR 039, ADR 103): a timeout,
 * a network error and a server error ({@code 5xx}) are; Gemini's SDK also retries {@code 408} and {@code 429}, so
 * those are too when the SDK's error carries them. Any other client error ({@code 4xx}) is not. The cause chain is
 * searched, as clients wrap what they throw.
 */
public final class TransientModelFailures {

    private TransientModelFailures() {
    }

    public static boolean isTransient(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            // A piece that is not valid JSON is an IOException too, but reading it again changes nothing.
            if (cause instanceof JsonProcessingException) {
                return false;
            }
            if (cause instanceof TimeoutException || cause instanceof IOException
                    || cause instanceof WebClientRequestException || cause instanceof ResourceAccessException) {
                return true;
            }
            if (cause instanceof WebClientResponseException response) {
                return response.getStatusCode().is5xxServerError();
            }
            if (cause instanceof RestClientResponseException response) {
                return response.getStatusCode().is5xxServerError();
            }
            if (cause instanceof ApiException api) {
                return api.code() >= 500 || api.code() == 408 || api.code() == 429;
            }
        }
        return false;
    }

}
