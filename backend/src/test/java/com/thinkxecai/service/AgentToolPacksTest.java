package com.thinkxecai.service;

import com.thinkxecai.datatool.DataToolPackRegistry;
import com.thinkxecai.datatool.TestPacks;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.AgentMapper;
import com.thinkxecai.model.request.CreateAgentRequest;
import com.thinkxecai.model.request.UpdateAgentRequest;
import com.thinkxecai.model.vo.AgentVO;
import com.thinkxecai.model.vo.ToolPackToolVO;
import com.thinkxecai.model.vo.ToolPackVO;
import com.thinkxecai.service.impl.ToolPackCatalog;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Scenarios of "allowedToolPacks holds only registered packs", "Packs are kept in any mode", "Stored packs are checked
 * at startup", and "The pack list names every pack and its tools", with a pack that exists only in tests.
 */
@Import(TestPacks.class)
class AgentToolPacksTest extends ServiceTestSupport {

    @Autowired
    private AgentFacadeService agents;

    @Autowired
    private ToolPackFacadeService toolPacks;

    @Autowired
    private AgentMapper agentMapper;

    @Autowired
    private DataToolPackRegistry registry;

    // Scenario: A pack is stored once
    @Test
    void aPackIsStoredOnceInTheOrderSent() {
        CreateAgentRequest request = createRequest("Analyst");
        request.setAllowedToolPacks(List.of(TestPacks.PACK, TestPacks.PACK));

        AgentVO created = agents.createAgent(request);

        assertThat(created.getAllowedToolPacks()).containsExactly(TestPacks.PACK);
        assertThat(jdbcTemplate.queryForObject("SELECT allowed_tool_packs::text FROM agent WHERE id = ?::uuid",
                String.class, created.getId())).isEqualTo("[\"" + TestPacks.PACK + "\"]");
    }

    // Scenario: An unknown pack is refused
    @Test
    void anUnknownOrMisspeltPackIsRefusedAndWritesNothing() {
        CreateAgentRequest request = createRequest("Rejected");
        request.setAllowedToolPacks(List.of(TestPacks.PACK, "Test_Pack", "gone", "Test_Pack"));

        assertThatThrownBy(() -> agents.createAgent(request))
                .isInstanceOfSatisfying(BizException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(400);
                    assertThat(ex.getMessage()).isEqualTo("allowedToolPacks: unknown tool pack: Test_Pack, gone");
                });
        assertThat(countRows("agent", "name = ?", "Rejected")).isZero();
    }

    // Scenarios: An unknown pack is refused (update), An update keeps the packs it does not send
    @Test
    void anUpdateValidatesPacksAndKeepsTheListItDoesNotSend() {
        CreateAgentRequest create = createRequest("Analyst");
        create.setAllowedToolPacks(List.of(TestPacks.PACK));
        UUID id = UUID.fromString(agents.createAgent(create).getId());
        UpdateAgentRequest rejected = new UpdateAgentRequest();
        rejected.setAllowedToolPacks(List.of("payment_platform_v0"));
        UpdateAgentRequest renamed = new UpdateAgentRequest();
        renamed.setName("Renamed");
        UpdateAgentRequest cleared = new UpdateAgentRequest();
        cleared.setAllowedToolPacks(List.of());

        assertThatThrownBy(() -> agents.updateAgent(id, rejected))
                .hasMessage("allowedToolPacks: unknown tool pack: payment_platform_v0");
        assertThat(agents.updateAgent(id, renamed).getAllowedToolPacks()).containsExactly(TestPacks.PACK);
        assertThat(agents.updateAgent(id, cleared).getAllowedToolPacks()).isEmpty();
    }

    // Scenario: A Hybrid agent with a pack (kept in any mode)
    @Test
    void packsAreKeptWhateverTheMode() {
        CreateAgentRequest create = createRequest("Analyst");
        create.setRagMode("HYBRID");
        create.setAllowedToolPacks(List.of(TestPacks.PACK));
        AgentVO hybrid = agents.createAgent(create);
        UpdateAgentRequest toNaive = new UpdateAgentRequest();
        toNaive.setRagMode("NAIVE");

        AgentVO naive = agents.updateAgent(UUID.fromString(hybrid.getId()), toNaive);

        assertThat(hybrid.getAllowedToolPacks()).containsExactly(TestPacks.PACK);
        assertThat(naive.getRagMode()).isEqualTo("NAIVE");
        assertThat(naive.getAllowedToolPacks()).containsExactly(TestPacks.PACK);
    }

    @Test
    void aNewAgentHasNoPacks() {
        assertThat(agents.createAgent(createRequest("Plain")).getAllowedToolPacks()).isEmpty();
    }

    // Scenario: An agent lists a removed pack
    @Test
    void aStoredPackNoBeanRegistersStopsStartupNamingTheAgentAndPack() {
        UUID agent = insertAgent("Old\nagent");
        jdbcTemplate.update("UPDATE agent SET allowed_tool_packs = '[\"test_pack\", \"old_pack\"]' WHERE id = ?", agent);

        assertThatThrownBy(() -> new ToolPackCatalog(agentMapper, registry))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("old_pack (agent Old\\nagent, " + agent + ")")
                .hasMessageNotContaining("test_pack (agent");
    }

    @Test
    void registeredStoredPacksPassTheStartupCheck() {
        UUID agent = insertAgent("Analyst");
        jdbcTemplate.update("UPDATE agent SET allowed_tool_packs = '[\"test_pack\"]' WHERE id = ?", agent);

        new ToolPackCatalog(agentMapper, registry);
    }

    // Scenario: The pack list names every pack and its tools (with the test pack)
    @Test
    void thePackListNamesEachPackWithItsTools() {
        assertThat(toolPacks.listToolPacks()).filteredOn(pack -> pack.getName().equals(TestPacks.PACK))
                .singleElement()
                .satisfies(pack -> {
                    assertThat(pack.getLabel()).isEqualTo("test_pack label");
                    assertThat(pack.getDescription()).isEqualTo("test_pack description");
                    assertThat(pack.getTools()).containsExactly(
                            new ToolPackToolVO(TestPacks.TOOL, "query_tests", "Echoes a test record."));
                });
        assertThat(toolPacks.listToolPacks()).extracting(ToolPackVO::getName).isSorted();
    }

    private static CreateAgentRequest createRequest(String name) {
        CreateAgentRequest request = new CreateAgentRequest();
        request.setName(name);
        request.setModel("deepseek-flash");
        return request;
    }

}
