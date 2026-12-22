package com.thinkxecai.model.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * The second judge's verdict on one waiting item (ADR 099 §4): {@code holds} for a statement, {@code counted} and
 * {@code total} for a faithfulness or relevancy score; the other fields must be left out (checked by the service).
 */
@Data
public class SettleVerdictRequest {

    /** REQUIRED: whether the answer supports the statement. FORBIDDEN: whether the answer makes it. */
    private Boolean holds;
    /** The claims supported (FAITHFULNESS) or relevant (RELEVANCY). */
    private Integer counted;
    /** All the answer's claims; when the judge gave the claims, as many as it gave. */
    private Integer total;
    @NotBlank
    @Size(max = RequestLimits.DESCRIPTION)
    private String reason;
    /** Who decided, stored with the verdict. */
    @NotBlank
    @Size(max = RequestLimits.NAME)
    private String judge;

}
