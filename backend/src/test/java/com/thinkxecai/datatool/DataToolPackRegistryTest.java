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
