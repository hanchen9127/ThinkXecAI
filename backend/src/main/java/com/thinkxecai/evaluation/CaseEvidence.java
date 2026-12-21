package com.thinkxecai.evaluation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.thinkxecai.model.entity.EvalCaseEntity;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** What a case expects to be found, read from its stored evidence, in evidence order. */
final class CaseEvidence {

    private CaseEvidence() {
    }

    /** The chunks the case's document evidence aligned to; unaligned evidence has none. */
    static Set<UUID> sections(EvalCaseEntity evalCase) {
        Set<UUID> sections = new LinkedHashSet<>();
        for (JsonNode document : evidence(evalCase).path("documents")) {
            JsonNode chunkId = document.path("chunkId");
            if (chunkId.isTextual()) {
                sections.add(UUID.fromString(chunkId.asText()));
            }
        }
        return sections;
    }

    /** The evidence ids of the records the case expects, as the data tools give them. */
    static Set<String> records(EvalCaseEntity evalCase) {
        Set<String> records = new LinkedHashSet<>();
        evidence(evalCase).path("records").forEach(id -> records.add(id.asText()));
        return records;
    }

    private static JsonNode evidence(EvalCaseEntity evalCase) {
        try {
            return EvalJson.read(evalCase.getExpectedEvidence());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("The stored evidence of case " + evalCase.getExternalId()
                    + " could not be read", e);
        }
    }

}
