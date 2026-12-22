package com.thinkxecai.model.request;

import com.thinkxecai.model.CaseSplit;
import com.thinkxecai.model.QuestionType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Builder;

import java.util.List;
import java.util.UUID;

/**
 * An evaluation run: the dataset, optional filters, and either the strategies and k values of a retrieval run (ADR
 * 079) or the agent of an agent run (ADR 097), with how many times each case is asked (ADR 100; 3 when left out, and
 * only for an agent run); the service checks that exactly one of the two is given. A filter left
 * out (null) does not restrict; given, it must name at least one value. Distinct strategies and k values, and
 * registered strategies, are checked by the service. A record, so each constraint is checked once, on its component
 * (Lombok would copy the element constraints to a getter, which the validator checks again).
 */
@Builder(toBuilder = true)
public record StartEvalRunRequest(
        @NotNull UUID datasetId,
        UUID agentId,
        @Min(1) @Max(5) Integer repeats,
        @Size(min = 1) List<@NotBlank String> strategies,
        @Size(min = 1) List<@NotNull @Min(1) @Max(StartEvalRunRequest.MAX_K) Integer> kValues,
        @Size(min = 1) List<@NotNull QuestionType> questionTypes,
        @Size(min = 1) List<@NotNull CaseSplit> splits,
        @Size(min = 1) List<@NotNull @Min(1) @Max(5) Integer> difficulties) {

    /** The largest k a run may ask for, as a RAG mode's fixed retrieval allows. */
    public static final int MAX_K = 20;

}
