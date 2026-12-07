package com.thinkxecai.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BenchmarkCaseParserTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void aCaseKeepsItsFields() throws IOException {
        JsonNode record = record("FX-Q-006");

        BenchmarkCase parsed = BenchmarkCaseParser.parse(record);

        assertThat(parsed.externalId()).isEqualTo("FX-Q-006");
        assertThat(parsed.question()).isEqualTo(record.get("question").asText());
        assertThat(parsed.questionType()).isEqualTo("MULTI_SOURCE");
        assertThat(parsed.difficulty()).isEqualTo(5);
        assertThat(parsed.split()).isEqualTo("TEST");
        assertThat(parsed.asOf()).isEqualTo(OffsetDateTime.of(2026, 4, 15, 9, 30, 0, 0, ZoneOffset.UTC));
        assertThat(parsed.apiVersionContext()).isEqualTo("v2");
        assertThat(parsed.referenceAnswer()).isEqualTo(record.at("/ground_truth/canonical_answer").asText());
        assertThat(JSON.readTree(parsed.requiredAssertions())).isEqualTo(JSON.readTree(
                "[{\"assertionId\":\"FX-A-006-1\",\"text\":\"retried\"},{\"assertionId\":\"FX-A-006-2\",\"text\":\"refunded\"}]"));
        assertThat(JSON.readTree(parsed.negativeAssertions())).isEqualTo(record.at("/ground_truth/negative_assertions"));
        assertThat(JSON.readTree(parsed.requiredTools())).isEqualTo(record.get("required_tools"));
        assertThat(JSON.readTree(parsed.expectedHops())).isEqualTo(record.get("expected_hops"));
        assertThat(JSON.readTree(parsed.forbiddenShortcuts())).isEqualTo(record.get("forbidden_shortcuts"));
        assertThat(JSON.readTree(parsed.sourceRecord())).isEqualTo(record);
    }

    @Test
    void documentEvidenceIsSeparatedFromRecordEvidence() throws IOException {
        BenchmarkCase parsed = BenchmarkCaseParser.parse(record("FX-Q-006"));

        assertThat(parsed.documentEvidence()).containsExactly("doc:FX-DOC-009#c003");
        assertThat(parsed.recordEvidence())
                .containsExactly("sql:account:acct_fx_1", "runtime:req:req_fx_1", "negative:rule:fx:0a1b2c3d");
    }

    @Test
    void aSingleTurnCaseHasNoConversation() throws IOException {
        assertThat(BenchmarkCaseParser.parse(record("FX-Q-001")).conversation()).isNull();
    }

    @Test
    void aMultiTurnCaseKeepsItsScript() throws IOException {
        JsonNode record = record("FX-Q-005");

        JsonNode conversation = JSON.readTree(BenchmarkCaseParser.parse(record).conversation());

        assertThat(conversation).isEqualTo(record.get("conversation"));
        assertThat(conversation.get("initial_user_message").asText()).isNotBlank();
        assertThat(conversation.get("available_user_facts")).hasSize(2);
        assertThat(conversation.get("max_clarification_turns").asInt()).isEqualTo(2);
    }

    @Test
    void everyFixtureCaseHasOneOfTheSixTypesAndBothSplitsOccur() throws IOException {
        List<BenchmarkCase> parsed = records().values().stream().map(BenchmarkCaseParser::parse).toList();

        assertThat(parsed).extracting(BenchmarkCase::questionType).containsExactlyInAnyOrderElementsOf(
                List.of("SIMPLE_RETRIEVAL", "MULTI_DOCUMENT", "MULTI_HOP", "TEMPORAL_VERSIONED", "TOOL_USE_DIAGNOSTIC",
                        "MULTI_SOURCE", "SIMPLE_RETRIEVAL", "MULTI_HOP"));
        assertThat(parsed).extracting(BenchmarkCase::split).containsOnly("DEV", "TEST").contains("DEV", "TEST");
        assertThat(parsed).extracting(BenchmarkCase::difficulty).allMatch(d -> d >= 1 && d <= 5);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "question_id|null|question_id is missing",
            "question|\"\"|question is missing",
            "question_type|\"open_ended\"|question_type is not one of",
            "split|\"train\"|split is not one of",
            "difficulty|0|difficulty must be a whole number from 1 to 5",
            "difficulty|6|difficulty must be a whole number from 1 to 5",
            "difficulty|\"3\"|difficulty must be a whole number from 1 to 5",
            "as_of|\"yesterday\"|as_of is not a date and time with an offset",
            "required_tools|\"search\"|required_tools is not a list",
            "resolved_evidence_ids|[1]|resolved_evidence_ids holds a value that is not text"})
    void aRecordTheEvaluationCannotStoreIsRefusedNamingTheField(String field, String value, String message)
            throws IOException {
        ObjectNode record = (ObjectNode) record("FX-Q-001");
        record.set(field, JSON.readTree(value));

        assertThatThrownBy(() -> BenchmarkCaseParser.parse(record)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith(message);
    }

    @Test
    void aRequiredAssertionWithoutTextIsRefused() throws IOException {
        ObjectNode record = (ObjectNode) record("FX-Q-001");
        ((ObjectNode) record.at("/ground_truth/required_assertions/0")).remove("text");

        assertThatThrownBy(() -> BenchmarkCaseParser.parse(record)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a required assertion has no text");
    }

    static JsonNode record(String id) throws IOException {
        return records().get(id).deepCopy();
    }

    static Map<String, JsonNode> records() throws IOException {
        return Files.readAllLines(BenchmarkFixture.SOURCE.resolve(ReleaseReader.CASES)).stream()
                .filter(line -> !line.isBlank())
                .map(line -> {
                    try {
                        return JSON.readTree(line);
                    } catch (IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                })
                .collect(Collectors.toMap(r -> r.get("question_id").asText(), Function.identity(),
                        (a, b) -> a, java.util.LinkedHashMap::new));
    }
}
