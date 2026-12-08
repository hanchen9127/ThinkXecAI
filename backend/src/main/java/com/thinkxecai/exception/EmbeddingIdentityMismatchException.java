package com.thinkxecai.exception;

/**
 * A search over a knowledge base whose chunks were embedded with another, or no recorded, identity (ADR 078). The
 * message names each knowledge base and every differing value, for the log; a run shows only its generic notice.
 */
public class EmbeddingIdentityMismatchException extends RuntimeException {

    public EmbeddingIdentityMismatchException(String message) {
        super(message);
    }

}
