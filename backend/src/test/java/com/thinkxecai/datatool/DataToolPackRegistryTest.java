package com.thinkxecai.datatool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.service.ToolFacadeService;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Scenarios of "Packs are a named registry checked at startup". */
class DataToolPackRegistryTest {

    private final ToolFacadeService tools = mock(ToolFacadeService.class);
    private final ObjectMapper objectMapper = new ObjectMapper();

    DataToolPackRegistryTest() {
        when(tools.toolNames()).thenReturn(Set.of("dateTool", "getDate", "terminate"));
    }

    // Scenario: Two packs share a name
    @Test
    void twoPacksWithOneNameStopStartupNamingIt() {
        assertRefused("duplicate pack name: payment_platform",
                TestPacks.pack("payment_platform", new TestPacks.EchoRecord("a")),
                TestPacks.pack("payment_platform", new TestPacks.EchoRecord("b")));
    }

    @Test
    void twoToolsWithOneNameStopStartupNamingIt() {
        assertRefused("duplicate tool name: echo_record",
                TestPacks.pack("one", new TestPacks.EchoRecord()), TestPacks.pack("two", new TestPacks.EchoRecord()));
    }

    // Scenario: A pack tool takes a version 1 tool's name
    @Test
    void aToolTakingAnotherToolsStoredOrCalledNameStopsStartup() {
        // Version 1 names are camel case, so they are refused as not lower case before the clash is seen.
        assertRefused("dateTool", TestPacks.pack("p", new TestPacks.EchoRecord("dateTool")));
        assertRefused("terminate is the name of another tool",
                TestPacks.pack("p", new TestPacks.EchoRecord("terminate")));
    }

    @Test
    void namesThatAreNotLowerCaseStopStartup() {
        assertRefused("pack name not lower case: Payment_Platform",
                TestPacks.pack("Payment_Platform", new TestPacks.EchoRecord()));
        assertRefused("p has a tool name not lower case: Get-Payment",
                TestPacks.pack("p", new TestPacks.EchoRecord("Get-Payment")));
    }

    @Test
    void aToolDeclaringAsOfItselfStopsStartup() {
        DataTool declaresAsOf = new TestPacks.EchoRecord("own_time") {
            @Override
            public List<DataToolParameter> parameters() {
                return List.of(DataToolParameter.optional("asOf", DataToolParameter.Type.TIME, "Mine."));
            }
        };
        assertRefused("own_time declares asOf, which every pack tool gets", TestPacks.pack("p", declaresAsOf));
    }

    @Test
    void packsAreListedByNameAndCallbacksFollowTheAgentsListOncePerPack() {
        DataToolPackRegistry registry = new DataToolPackRegistry(List.of(
                TestPacks.pack("zeta", new TestPacks.EchoRecord("z1")),
                TestPacks.pack("alpha", new TestPacks.EchoRecord("a1"), new TestPacks.EchoRecord("a2"))),
                tools, objectMapper);

        assertThat(registry.names()).containsExactly("alpha", "zeta");
        assertThat(registry.list()).extracting(DataToolPack::name).containsExactly("alpha", "zeta");
        assertThat(registry.callbacksFor(List.of("zeta", "alpha", "zeta", "gone")))
                .extracting(callback -> callback.getToolDefinition().name())
                .containsExactly("z1", "a1", "a2");
        assertThat(registry.callbacksFor(null)).isEmpty();
    }

    /** EchoRecord requires {@code recordId} and {@code environment}, and takes {@code count} if given. */
    @Test
    void aToolWaitsForTheScopeFieldsItRequiresAndForNoOtherField() {
        DataToolPack scoped = TestPacks.withFields(TestPacks.pack("scoped", new TestPacks.EchoRecord("s1")),
                ConditionField.scope("environment", "Where."), ConditionField.scope("count", "Optional to the tool."),
                ConditionField.id("recordId", "A record."));
        DataToolPack free = TestPacks.pack("free", new TestPacks.EchoRecord("f1"));
        DataToolPackRegistry registry = new DataToolPackRegistry(List.of(scoped, free), tools, objectMapper);
        List<String> both = List.of("scoped", "free", "gone");

        DataToolPackRegistry.Offer waiting = registry.offerFor(both, Set.of("recordId", "count"));
        assertThat(names(waiting)).as("the free pack declares no scope field").containsExactly("f1");
        assertThat(waiting.waitingFor()).containsExactly("environment");

        DataToolPackRegistry.Offer known = registry.offerFor(both, Set.of("environment"));
        assertThat(names(known)).containsExactly("s1", "f1");
        assertThat(known.waitingFor()).isEmpty();

        assertThat(registry.offerFor(null, Set.of())).isEqualTo(
                new DataToolPackRegistry.Offer(List.of(), List.of()));
    }

    private static List<String> names(DataToolPackRegistry.Offer offer) {
        return offer.callbacks().stream().map(callback -> callback.getToolDefinition().name()).toList();
    }

    @Test
    void noPackBeansGiveAnEmptyRegistry() {
        DataToolPackRegistry registry = new DataToolPackRegistry(List.<DataToolPack>of(), tools, objectMapper);

        assertThat(registry.names()).isEmpty();
        assertThat(registry.callbacksFor(List.of("payment_platform"))).isEmpty();
    }

    @Test
    void aPackWithoutALabelOrDescriptionStopsStartup() {
        assertRefused("blank has no label or description", described("blank", " ", "A pack."));
        assertRefused("blank has no label or description", described("blank", "Blank", ""));
    }

    @Test
    void aToolWithoutAGroupOrDescriptionStopsStartup() {
        assertRefused("no_group has no group or description", TestPacks.pack("p", new TestPacks.EchoRecord("no_group") {
            @Override
            public String group() {
                return " ";
            }
        }));
        assertRefused("no_text has no group or description", TestPacks.pack("p", new TestPacks.EchoRecord("no_text") {
            @Override
            public String description() {
                return "";
            }
        }));
    }

    // Scenario: A pack without fields
    @Test
    void aPackWithoutFieldsDeclaresNone() {
        DataToolPackRegistry registry = new DataToolPackRegistry(List.of(TestPacks.pack("p", new TestPacks.EchoRecord())),
                tools, objectMapper);

        assertThat(registry.conditionFieldsFor(List.of("p"))).isEmpty();
    }

    // Scenario: Two packs disagree
    @Test
    void twoPacksDisagreeingOnAFieldStopStartupNamingItAndBoth() {
        assertRefused("condition field accountId differs between packs one and two",
                TestPacks.withFields(TestPacks.pack("one", new TestPacks.EchoRecord("a")),
                        ConditionField.scope("accountId", "The account.")),
                TestPacks.withFields(TestPacks.pack("two", new TestPacks.EchoRecord("b")),
                        ConditionField.id("accountId", "The account.")));
        assertRefused("condition field environment differs between packs one and two",
                TestPacks.withFields(TestPacks.pack("one", new TestPacks.EchoRecord("a")),
                        ConditionField.scope("environment", "Where.", List.of("live"))),
                TestPacks.withFields(TestPacks.pack("two", new TestPacks.EchoRecord("b")),
                        ConditionField.scope("environment", "Where.", List.of("test"))));
    }

    @Test
    void conditionFieldsThatAreNotWellFormedStopStartup() {
        assertRefused("p has a condition field not lower camel case: account_id", withField(
                ConditionField.scope("account_id", "The account.")));
        assertRefused("p has a condition field not lower camel case: AccountId", withField(
                ConditionField.scope("AccountId", "The account.")));
        assertRefused("p declares the condition field asOf, which every agent has", withField(
                ConditionField.scope("asOf", "A time.")));
        assertRefused("p declares the condition field apiVersion, which every agent has", withField(
                ConditionField.scope("apiVersion", "A version.")));
        assertRefused("p's condition field accountId has no kind or description", withField(
                ConditionField.scope("accountId", " ")));
        assertRefused("p's condition field accountId has no kind or description", withField(
                new ConditionField("accountId", null, "The account.", List.of())));
        assertRefused("p declares the condition field accountId twice", withField(
                ConditionField.scope("accountId", "The account."), ConditionField.scope("accountId", "Again.")));
    }

    @Test
    void fieldsFollowThePackListEachOnce() {
        DataToolPack one = TestPacks.withFields(TestPacks.pack("one", new TestPacks.EchoRecord("a")),
                ConditionField.scope("accountId", "The account."), ConditionField.id("paymentId", "A payment."));
        DataToolPack two = TestPacks.withFields(TestPacks.pack("two", new TestPacks.EchoRecord("b")),
                ConditionField.id("ticketId", "A ticket."), ConditionField.scope("accountId", "The account."));
        DataToolPackRegistry registry = new DataToolPackRegistry(List.of(one, two), tools, objectMapper);

        assertThat(registry.conditionFieldsFor(List.of("two", "one", "two", "gone")))
                .extracting(ConditionField::name).containsExactly("ticketId", "accountId", "paymentId");
        assertThat(registry.conditionFieldsFor(null)).isEmpty();
    }

    private static DataToolPack withField(ConditionField... fields) {
        return TestPacks.withFields(TestPacks.pack("p", new TestPacks.EchoRecord()), fields);
    }

    /** A pack named {@code name} with this label and description and one tool. */
    private static DataToolPack described(String name, String label, String description) {
        DataToolPack pack = TestPacks.pack(name, new TestPacks.EchoRecord());
        return new DataToolPack() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String label() {
                return label;
            }

            @Override
            public String description() {
                return description;
            }

            @Override
            public List<DataTool> tools() {
                return pack.tools();
            }
        };
    }

    private void assertRefused(String problem, DataToolPack... packs) {
        assertThatThrownBy(() -> new DataToolPackRegistry(Arrays.asList(packs), tools, objectMapper))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(problem);
    }

}
