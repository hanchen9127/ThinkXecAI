package com.thinkxecai.common;

import com.thinkxecai.exception.BizException;
import com.thinkxecai.exception.EmbeddingIdentityMismatchException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.web.client.ResourceAccessException;

/**
 * Why a background job failed, in words its status can show: a refusal's own message, a service that did not
 * answer, a lock not given in time, a knowledge base of another embedding identity, or a pointer to the log. The
 * exception itself goes only to the log, by the caller.
 */
public final class FailureReason {

    private FailureReason() {
    }

    public static String of(RuntimeException e) {
        if (e instanceof BizException biz && biz.getCode() != null) {
            return biz.getMessage();
        }
        if (e instanceof ResourceAccessException) {
            return "a service did not answer (is the embedding model running?)";
        }
        if (e instanceof EmbeddingIdentityMismatchException) {
            return "a knowledge base was embedded with another embedding identity; see the backend log";
        }
        if (e instanceof PessimisticLockingFailureException) {
            return "another operation kept the data locked; try again";
        }
        return "an unexpected error; see the backend log";
    }

}
