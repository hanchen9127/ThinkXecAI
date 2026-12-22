package com.thinkxecai.model.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * A judge's verdict on one waiting item (ADR 099 §3, §4). For an ANSWER item: {@code required}, {@code forbidden} and
 * {@code claims}. For a REQUIRED item: {@code holds} and {@code reason}. The fields of the other kind must be left out,
 * and the lists must fit the case (checked by the service).
 */
@Data
public class SettleVerdictRequest {

    /** ANSWER: by position, whether the answer supports each required statement. */
    @Valid
    @Size(max = RequestLimits.LIST)
    private List<@NotNull @Valid Verdict> required;
    /** ANSWER: by position, whether the answer makes each forbidden statement. */
    @Valid
    @Size(max = RequestLimits.LIST)
    private List<@NotNull @Valid Verdict> forbidden;
    /** ANSWER: the answer's claims; empty when it makes none. */
    @Valid
    @Size(max = RequestLimits.CLAIMS)
    private List<@NotNull @Valid Claim> claims;
    /** REQUIRED: whether the answer supports the statement. */
    private Boolean holds;
    /** REQUIRED: why. */
    @Size(max = RequestLimits.DESCRIPTION)
    private String reason;
    /** Who decided, stored with each verdict. A second verdict must name another judge than the first. */
    @NotBlank
    @Size(max = RequestLimits.NAME)
    private String judge;

    /** A verdict on one statement. */
    @Data
    public static class Verdict {

        @NotNull
        private Boolean holds;
        @NotBlank
        @Size(max = RequestLimits.DESCRIPTION)
        private String reason;

    }

    /** One claim of the answer. */
    @Data
    public static class Claim {

        @NotBlank
        @Size(max = RequestLimits.DESCRIPTION)
        private String text;
        /** Whether it is relevant to the question. */
        @NotNull
        private Boolean relevant;
        /** Whether the tool results support it; false when the session returned none. */
        @NotNull
        private Boolean supported;

    }

}
