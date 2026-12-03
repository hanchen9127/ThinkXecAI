package com.thinkxecai.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The tool names agents store and the method names the model sees are part of the spec, so they are
 * read here through the same Spring AI conversion the runtime uses.
 */
class FixedToolsTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    static Stream<Arguments> fixedTools() {
        return Stream.of(
                Arguments.of(new TerminateTool(), "terminate", "terminate"),
                Arguments.of(new CityTool(), "cityTool", "getCity"),
                Arguments.of(new DateTool(), "dateTool", "getDate"),
                Arguments.of(new WeatherTool(), "weatherTool", "weather"));
    }

    @ParameterizedTest
    @MethodSource("fixedTools")
    void eachFixedToolHasItsSpecifiedNameAndExposesOneMethodToTheModel(Tool tool, String name, String methodName) {
        assertThat(tool.getName()).isEqualTo(name);
        assertThat(tool.getType()).isEqualTo(ToolType.FIXED);
        assertThat(tool.getDescription()).isNotBlank();

        ToolCallback[] callbacks = MethodToolCallbackProvider.builder().toolObjects(tool).build().getToolCallbacks();
        assertThat(callbacks).hasSize(1);
        assertThat(callbacks[0].getToolDefinition().name()).isEqualTo(methodName);
        assertThat(callbacks[0].getToolDefinition().description()).isNotBlank();
    }

    @Test
    void getCityReturnsTheFixedTestCityAndSaysItIsNotARealLocation() {
        assertThat(new CityTool().getCity()).isEqualTo("Sydney (sample value, not the user's real location)");
    }

    private static ToolContext runAt(String instant, String zone) {
        return new ToolContext(Map.of(RunClock.CONTEXT_KEY, RunClock.fixed(Instant.parse(instant), ZoneId.of(zone))));
    }

    // Scenario: Today's date in the expected form
    @Test
    void getDateAnswersTheRunsDateAsIsoDate() {
        // a run started at 08:00 in Sydney on 2026-12-03 (21:00 UTC the day before)
        assertThat(new DateTool().getDate(runAt("2026-12-02T21:00:00Z", "Australia/Sydney"))).isEqualTo("2026-12-03");
    }

    // Scenario: A fixed run clock gives its own date
    @Test
    void aFixedRunClockGivesItsOwnDateWhateverTheMachinesDate() {
        assertThat(new DateTool().getDate(runAt("2026-03-15T09:30:00Z", "UTC"))).isEqualTo("2026-03-15");
    }

    // Scenario: A run that crosses midnight keeps its date
    @Test
    void aRunThatStartedBeforeMidnightKeepsItsDate() {
        // started at 23:59 on 2026-12-03 in Sydney; the date is asked when the real time is long past midnight
        assertThat(new DateTool().getDate(runAt("2026-12-03T12:59:00Z", "Australia/Sydney"))).isEqualTo("2026-12-03");
    }

    @Test
    void theModelSeesGetDateWithoutArgumentsAndItReadsTheContextThroughSpringAi() throws Exception {
        ToolCallback callback = MethodToolCallbackProvider.builder().toolObjects(new DateTool()).build()
                .getToolCallbacks()[0];
        JsonNode schema = JSON.readTree(callback.getToolDefinition().inputSchema());

        assertThat(schema.path("properties").size()).isZero();
        assertThat(callback.getToolDefinition().description()).contains("date of this run");
        assertThat(callback.call("{}", runAt("2026-03-15T09:30:00Z", "UTC"))).isEqualTo("\"2026-03-15\"");
        assertThatThrownBy(() -> callback.call("{}", new ToolContext(Map.of()))).isInstanceOf(RuntimeException.class);
    }

    @Test
    void weatherTakesCityAndDateAndSaysItIsSampleData() throws Exception {
        ToolDefinition definition = MethodToolCallbackProvider.builder().toolObjects(new WeatherTool()).build()
                .getToolCallbacks()[0].getToolDefinition();
        JsonNode schema = JSON.readTree(definition.inputSchema());

        assertThat(schema.get("properties").fieldNames()).toIterable().containsExactlyInAnyOrder("city", "date");
        assertThat(new WeatherTool().getWeather("Sydney", "2026-03-04"))
                .contains("Sydney", "2026-03-04", "sample data");
    }

}
