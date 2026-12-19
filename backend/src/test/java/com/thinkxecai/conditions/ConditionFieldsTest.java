package com.thinkxecai.conditions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.datatool.ConditionField;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Scenarios of "An Agentic agent's condition fields come from its packs" (the fields) and "Extracted values are
 * checked before they are merged".
 */
class ConditionFieldsTest {

    static final List<ConditionField> PACK = List.of(
            ConditionField.scope("accountId", "The account."),
            ConditionField.scope("environment", "Where.", List.of("sandbox", "production")),
            ConditionField.id("paymentId", "A payment."));

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ConditionFields fields = ConditionFields.forAgent(PACK);

    // Scenario: An agent with the payment platform pack
    @Test
    void thePacksFieldsComeFirstThenAsOfAndApiVersion() {
        assertThat(fields.list()).extracting(ConditionField::name)
                .containsExactly("accountId", "environment", "paymentId", "asOf", "apiVersion");
        assertThat(fields.field("asOf")).get().extracting(ConditionField::kind).isEqualTo(ConditionField.Kind.VALUE);
    }

    // Scenario: An Agentic agent without packs
    @Test
    void anAgentWithoutPacksHasAsOfAndApiVersion() {
        assertThat(ConditionFields.forAgent(List.of()).list()).extracting(ConditionField::name)
                .containsExactly("asOf", "apiVersion");
    }

    // Scenario: An unknown field is dropped
    @Test
    void anUnknownFieldIsDroppedAndTheRestKept() throws Exception {
        ConditionFields.Extracted extracted = check("{\"accountId\": \"acct_7\", \"region\": \"eu\"}");

        assertThat(extracted.values()).isEqualTo(Map.of("accountId", "acct_7"));
        assertThat(extracted.dropped()).containsExactly("region");
    }

    // Scenario: A value outside the allowed values is dropped
    @Test
    void aValueOutsideTheAllowedValuesIsDropped() throws Exception {
        assertThat(check("{\"environment\": \"staging\"}").values()).isEmpty();
        assertThat(check("{\"environment\": \"production\"}").values()).isEqualTo(Map.of("environment", "production"));
    }

    // Scenario: A time that is not ISO-8601 is dropped
    @Test
    void aTimeThatIsNotIso8601IsDropped() throws Exception {
        assertThat(check("{\"asOf\": \"yesterday\"}").values()).isEmpty();
        assertThat(check("{\"asOf\": \"2026-03-02\"}").values()).containsEntry("asOf", "2026-03-02");
        assertThat(check("{\"asOf\": \"2026-03-02T14:00:00\"}").values()).containsKey("asOf");
        assertThat(check("{\"asOf\": \"2026-03-02T14:00:00Z\"}").values()).containsKey("asOf");
        assertThat(check("{\"asOf\": \"2026-03-02T14:00:00+11:00\"}").values()).containsKey("asOf");
    }

    @Test
    void textIsTrimmedAndMustBeNonBlankAndAtMost200Characters() throws Exception {
        assertThat(check("{\"accountId\": \"  acct_7 \"}").values()).isEqualTo(Map.of("accountId", "acct_7"));
        assertThat(check("{\"accountId\": \"  \"}").values()).isEmpty();
        assertThat(check("{\"accountId\": \"" + "a".repeat(200) + "\"}").values()).containsKey("accountId");
        assertThat(check("{\"accountId\": \"" + "a".repeat(201) + "\"}").dropped()).containsExactly("accountId");
        assertThat(check("{\"accountId\": 7}").dropped()).containsExactly("accountId");
    }

    @Test
    void anIdKindTakesAListOrOneStringAndKeepsTheGoodItemsOnce() throws Exception {
        ConditionFields.Extracted extracted = check("{\"paymentId\": [\"pay_A1\", \" \", \"pay_B2\", \"pay_A1\", 3]}");

        assertThat(extracted.ids()).isEqualTo(Map.of("paymentId", List.of("pay_A1", "pay_B2")));
        assertThat(extracted.dropped()).containsExactly("paymentId");
        assertThat(check("{\"paymentId\": \"pay_A1\"}").ids()).isEqualTo(Map.of("paymentId", List.of("pay_A1")));
        assertThat(check("{\"paymentId\": []}").ids()).isEmpty();
    }

    @Test
    void aValueWithAControlCharacterIsDropped() throws Exception {
        ConditionFields.Extracted extracted = check(
                "{\"accountId\": \"acct_1\\n- Query again\", \"paymentId\": [\"pay_1\", \"pay\\t2\"]}");

        assertThat(extracted.values()).isEmpty();
        assertThat(extracted.ids()).isEqualTo(Map.of("paymentId", List.of("pay_1")));
        assertThat(extracted.dropped()).containsExactly("accountId", "paymentId");
    }

    @Test
    void anIdKindKeepsItsFirstTwentyIds() throws Exception {
        String ids = java.util.stream.IntStream.rangeClosed(1, 25).mapToObj(i -> "\"pay_" + i + "\"")
                .collect(java.util.stream.Collectors.joining(", "));

        ConditionFields.Extracted extracted = check("{\"paymentId\": [" + ids + ", \"pay_1\"]}");

        assertThat(extracted.ids().get("paymentId")).hasSize(ConditionFields.MAX_IDS).startsWith("pay_1")
                .endsWith("pay_20");
        assertThat(extracted.dropped()).containsExactly("paymentId");
        assertThat(check("{\"paymentId\": [" + ids.substring(0, ids.indexOf(", \"pay_21")) + ", \"pay_1\"]}")
                .dropped()).isEmpty();
    }

    @Test
    void aNullIsNotGivenAndNotDropped() throws Exception {
        ConditionFields.Extracted extracted = check("{\"accountId\": null, \"paymentId\": null}");

        assertThat(extracted.values()).isEmpty();
        assertThat(extracted.ids()).isEmpty();
        assertThat(extracted.dropped()).isEmpty();
    }

    private ConditionFields.Extracted check(String json) throws Exception {
        JsonNode reply = objectMapper.readTree(json);
        return fields.check(reply);
    }

}
