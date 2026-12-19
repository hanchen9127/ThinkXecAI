package com.thinkxecai.datatool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.agent.tool.RunClock;
import com.thinkxecai.agent.tool.ToolCallFailure;
import com.thinkxecai.model.ToolFailureKind;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.execution.ToolExecutionException;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Scenarios of "A pack tool's schema states its arguments exactly", "A pack tool sees the state at its time" (the
 * time check), "No records is a success", and "A pack tool gets the run's context", on a test tool.
 */
class DataToolCallbackTest {

    private static final Instant NOW = Instant.parse("2026-03-10T12:00:00Z");

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final DataToolCallback callback = new DataToolCallback(new TestPacks.EchoRecord(), objectMapper);
    private final DataToolLog log = new DataToolLog();
    private final ToolContext context = new ToolContext(Map.of(
            RunClock.CONTEXT_KEY, RunClock.fixed(NOW, ZoneId.of("Australia/Sydney")),
            DataToolLog.CONTEXT_KEY, log));

    @Test
    void theSchemaTypesEveryArgumentListsTheRequiredOnesAndAllowsNoOthers() throws Exception {
        JsonNode schema = objectMapper.readTree(callback.getToolDefinition().inputSchema());

        assertThat(callback.getToolDefinition().name()).isEqualTo("echo_record");
        assertThat(schema.get("additionalProperties").asBoolean(true)).isFalse();
        assertThat(schema.get("required")).extracting(JsonNode::asText).containsExactly("recordId", "environment");
        JsonNode properties = schema.get("properties");
        assertThat(properties.fieldNames()).toIterable()
                .containsExactly("recordId", "environment", "count", "since", "failedOnly", "asOf");
        assertThat(properties.get("environment").get("enum")).extracting(JsonNode::asText)
                .containsExactly("sandbox", "production");
        assertThat(properties.get("recordId").get("minLength").asInt()).isEqualTo(1);
        assertThat(properties.get("count").get("type").asText()).isEqualTo("integer");
        assertThat(properties.get("failedOnly").get("type").asText()).isEqualTo("boolean");
        assertThat(properties.get("asOf").get("format").asText()).isEqualTo("date-time");
    }

    // Scenario: A missing payment id
    @Test
    void aMissingRequiredArgumentIsRefusedAndRunsNothing() {
        assertInvalid("{\"environment\":\"sandbox\"}", "recordId is required.");
    }

    // Scenario: An environment outside the enum
    @Test
    void aValueOutsideTheEnumNamesTheAllowedValues() {
        assertInvalid("{\"recordId\":\"r1\",\"environment\":\"live\"}",
                "environment must be one of: sandbox, production.");
    }

    // Scenario: An argument the schema does not name
    @Test
    void anArgumentTheSchemaDoesNotNameIsRefused() {
        assertInvalid("{\"recordId\":\"r1\",\"environment\":\"sandbox\",\"sql\":\"SELECT 1\"}",
                "Unknown argument: sql. Allowed: recordId, environment, count, since, failedOnly, asOf.");
    }

    @Test
    void valuesOfTheWrongTypeOrShapeAreRefused() {
        assertInvalid("{\"recordId\":7,\"environment\":\"sandbox\"}", "recordId must be a string.");
        assertInvalid("{\"recordId\":\" \",\"environment\":\"sandbox\"}", "recordId must not be blank.");
        assertInvalid("{\"recordId\":\"" + "x".repeat(201) + "\",\"environment\":\"sandbox\"}",
                "recordId must be at most 200 characters.");
        assertInvalid("{\"recordId\":\"r1\",\"environment\":\"sandbox\",\"count\":1.5}", "count must be a whole number.");
        assertInvalid("{\"recordId\":\"r1\",\"environment\":\"sandbox\",\"failedOnly\":\"yes\"}",
                "failedOnly must be true or false.");
        assertInvalid("{\"recordId\":\"r1\",\"environment\":\"sandbox\",\"since\":\"2026-03-01T12:00\"}",
                "since must be an ISO 8601 time with an offset, for example 2026-03-01T12:00:00Z.");
        assertInvalid("[1]", "The arguments must be a JSON object.");
        assertInvalid("{not json", "The arguments are not JSON.");
    }

    // Text is trimmed before the call runs, so " r1 " and "r1" are one call to the repeat check (ADR 095)
    @Test
    void textArgumentsAreTrimmed() throws Exception {
        JsonNode result = call("{\"recordId\":\" r1 \",\"environment\":\"sandbox\"}");

        assertThat(result.get("records").get(0).get("evidenceId").asText()).isEqualTo("sql:test:r1");
    }

    @Test
    void aJsonNullCountsAsNotGiven() throws Exception {
        JsonNode result = call("{\"recordId\":\"r1\",\"environment\":\"sandbox\",\"count\":null}");

        assertThat(result.get("records")).hasSize(1);
    }

    // Scenario: A time after the run clock
    @Test
    void anAsOfAfterTheRunClockIsRefused() {
        assertInvalid("{\"recordId\":\"r1\",\"environment\":\"sandbox\",\"asOf\":\"2026-03-11T00:00:00Z\"}",
                "asOf cannot be after the current time, 2026-03-10T12:00:00Z.");
    }

    // Scenario: The run clock as the default time
    @Test
    void withoutAsOfTheCallSeesTheRunClocksTimeInUtc() throws Exception {
        JsonNode result = call("{\"recordId\":\"r1\",\"environment\":\"sandbox\"}");

        assertThat(result.get("asOf").asText()).isEqualTo("2026-03-10T12:00:00Z");
        assertThat(result.get("records").get(0).get("at").asText()).isEqualTo("2026-03-10T12:00:00Z");
    }

    @Test
    void anEarlierAsOfWithAnyOffsetIsTheTimeUsedAndLogged() throws Exception {
        JsonNode result = call("{\"recordId\":\"r1\",\"environment\":\"sandbox\",\"asOf\":\"2026-03-01T10:00:00+10:00\"}");

        assertThat(result.get("asOf").asText()).isEqualTo("2026-03-01T00:00:00Z");
        DataToolLog.Entry entry = log.take();
        assertThat(objectMapper.readTree(entry.query()).get("asOf").asText()).isEqualTo("2026-03-01T00:00:00Z");
    }

    @Test
    void aCallThatRanLeavesItsEntryWithTheArgumentsAndRecordIds() throws Exception {
        String json = callback.call("{\"recordId\":\"r1\",\"environment\":\"sandbox\",\"count\":2}", context);

        assertThat(objectMapper.readTree(json).get("truncated").asBoolean()).isFalse();
        DataToolLog.Entry entry = log.take();
        assertThat(entry.toolName()).isEqualTo("echo_record");
        assertThat(entry.recordIds()).containsExactly("sql:test:r1", "sql:test:r1-2");
        assertThat(entry.truncated()).isFalse();
        assertThat(objectMapper.readTree(entry.query()))
                .isEqualTo(objectMapper.readTree("{\"recordId\":\"r1\",\"environment\":\"sandbox\",\"count\":2,"
                        + "\"asOf\":\"2026-03-10T12:00:00Z\"}"));
        assertThat(log.take()).isNull();
    }

    @Test
    void aResultCutAtTheCapSaysSoAndKeepsFiftyRecords() throws Exception {
        JsonNode result = call("{\"recordId\":\"r1\",\"environment\":\"sandbox\",\"count\":51}");

        assertThat(result.get("records")).hasSize(50);
        assertThat(result.get("truncated").asBoolean()).isTrue();
        assertThat(log.take().truncated()).isTrue();
    }

    @Test
    void exactlyFiftyRecordsAreNotTruncated() throws Exception {
        JsonNode result = call("{\"recordId\":\"r1\",\"environment\":\"sandbox\",\"count\":50}");

        assertThat(result.get("records")).hasSize(50);
        assertThat(result.get("truncated").asBoolean()).isFalse();
    }

    // Scenario: An unknown payment id (No records is a success)
    @Test
    void noRecordsIsASuccessThatSaysSo() throws Exception {
        JsonNode result = call("{\"recordId\":\"r1\",\"environment\":\"sandbox\",\"count\":0}");

        assertThat(result.get("records")).isEmpty();
        assertThat(result.get("note").asText()).isEqualTo("No records");
        assertThat(log.take().recordIds()).isEmpty();
    }

    @Test
    void aToolThatFailsLeavesNoEntryAndTellsTheModelItsKind() {
        DataToolCallback failing = new DataToolCallback(new TestPacks.EchoRecord("broken") {
            @Override
            public DataToolResult run(DataToolArguments arguments, DataToolCall call) {
                throw new ToolCallFailure(ToolFailureKind.TOOL_ERROR, "Records are not available.");
            }
        }, objectMapper);

        assertThatThrownBy(() -> failing.call("{\"recordId\":\"r1\",\"environment\":\"sandbox\"}", context))
                .isInstanceOf(ToolExecutionException.class)
                .cause()
                .isInstanceOfSatisfying(ToolCallFailure.class,
                        failure -> assertThat(failure.kind()).isEqualTo(ToolFailureKind.TOOL_ERROR));
        assertThat(log.take()).isNull();
    }

    @Test
    void withoutTheRunsContextTheCallFailsInsteadOfUsingTheLiveTime() {
        assertThatThrownBy(() -> callback.call("{\"recordId\":\"r1\",\"environment\":\"sandbox\"}"))
                .isInstanceOf(ToolExecutionException.class)
                .hasRootCauseMessage("The tool was called without the run's clock");
    }

    private JsonNode call(String input) throws Exception {
        return objectMapper.readTree(callback.call(input, context));
    }

    private void assertInvalid(String input, String message) {
        assertThatThrownBy(() -> callback.call(input, context))
                .isInstanceOf(ToolExecutionException.class)
                .cause()
                .isInstanceOfSatisfying(ToolCallFailure.class, failure -> {
                    assertThat(failure.kind()).isEqualTo(ToolFailureKind.INVALID_ARGUMENTS);
                    assertThat(failure.getMessage()).isEqualTo(message);
                });
        assertThat(log.take()).as("no query ran, so no entry").isNull();
    }

}
