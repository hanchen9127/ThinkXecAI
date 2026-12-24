package com.thinkxecai.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.datatool.DataTool;
import com.thinkxecai.datatool.DataToolPackRegistry;
import com.thinkxecai.datatool.TestPacks;
import com.thinkxecai.model.vo.ToolVO;
import com.thinkxecai.service.ToolFacadeService;
import com.thinkxecai.rag.mode.RagModeRegistry;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Scenarios of a run with data tool packs, with a pack and a mode that exist only in this test (roadmap step 8):
 * "A new pack needs no runtime change", "A mode states whether it offers data tool packs", "Naive and Hybrid offer
 * no data tool packs", "A truncated result is a failure kind with rows", "A data-tool call that ran is logged", and
 * "A data-tool call that did not run is not logged".
 */
@Import(TestPacks.class)
class DataToolRunTest extends ServiceTestSupport {

    @Autowired
    private AgentRunner runner;

    @Autowired
    private RagModeRegistry ragModes;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DataToolPackRegistry dataToolPacks;

    @Autowired
    private ToolFacadeService tools;

    @MockitoBean
    private ChatClientRegistry chatClientRegistry;

    @MockitoBean
    private GeneratedMessagePublisher publisher;

    // Scenarios: A test-only pack; A test-only mode that offers packs; A payment lookup (logged)
    @Test
    void aModeThatOffersPacksGivesThePacksToolsAndLogsTheCall() throws Exception {
        ScriptedChatModel model = new ScriptedChatModel()
                .thenCall("", call("c1", "{\"recordId\":\"r1\",\"environment\":\"sandbox\"}"))
                .thenReply("Answer");
        UUID session = chat(TestPacks.MODE, TestPacks.PACK, model);
        UUID question = ask(session, "Look it up");

        runner.run(agentOf(session), session, question, () -> false);

        assertThat(offeredTools(model, 0)).contains(TestPacks.TOOL);
        Map<String, Object> tool = toolMessage(session);
        assertThat(tool.get("failure")).isNull();
        assertThat(objectMapper.readTree((String) tool.get("content")).get("records")).hasSize(1);
        Map<String, Object> row = jdbcTemplate.queryForMap("""
                SELECT kind, mode, strategy, tool_name, trigger_message_id, tool_message_id, query, record_ids::text AS ids,
                       kb_ids::text AS kbs, chunks::text AS chunks
                FROM retrieval_log WHERE session_id = ?""", session);
        assertThat(row).containsEntry("kind", "DATA_TOOL")
                .containsEntry("mode", TestPacks.MODE)
                .containsEntry("tool_name", TestPacks.TOOL)
                .containsEntry("trigger_message_id", question)
                .containsEntry("tool_message_id", tool.get("id"))
                .containsEntry("ids", "[\"sql:test:r1\"]")
                .containsEntry("kbs", "[]")
                .containsEntry("chunks", "[]");
        assertThat(row.get("strategy")).isNull();
        JsonNode query = objectMapper.readTree((String) row.get("query"));
        assertThat(query.get("recordId").asText()).isEqualTo("r1");
        assertThat(query.has("asOf")).isTrue();
    }

    // Scenarios: A truncated list; Cut at 50; No records (logged)
    @Test
    void aCutResultIsStoredAsTruncatedWithItsRowsAndAnEmptyOneIsLogged() throws Exception {
        ScriptedChatModel model = new ScriptedChatModel()
                .thenCall("", call("c1", "{\"recordId\":\"r1\",\"environment\":\"sandbox\",\"count\":51}"),
                        call("c2", "{\"recordId\":\"r2\",\"environment\":\"sandbox\",\"count\":0}"))
                .thenReply("Answer");
        UUID session = chat(TestPacks.MODE, TestPacks.PACK, model);

        runner.run(agentOf(session), session, ask(session, "List them"), () -> false);

        List<Map<String, Object>> tools = toolMessages(session);
        assertThat(tools).extracting(message -> message.get("failure")).containsExactly("TRUNCATED", null);
        assertThat(objectMapper.readTree((String) tools.get(0).get("content")).get("records")).hasSize(50);
        assertThat(jdbcTemplate.queryForList("SELECT jsonb_array_length(record_ids) FROM retrieval_log "
                + "WHERE session_id = ? ORDER BY created_at", Integer.class, session)).containsExactly(50, 0);
        assertThat(jdbcTemplate.queryForList("SELECT tool_message_id FROM retrieval_log WHERE session_id = ? "
                + "ORDER BY created_at", UUID.class, session))
                .containsExactly((UUID) tools.get(0).get("id"), (UUID) tools.get(1).get("id"));
    }

    // Scenario: A missing argument (not logged)
    @Test
    void aCallRefusedForItsArgumentsIsNotLogged() {
        ScriptedChatModel model = new ScriptedChatModel()
                .thenCall("", call("c1", "{\"environment\":\"sandbox\"}"))
                .thenReply("Answer");
        UUID session = chat(TestPacks.MODE, TestPacks.PACK, model);

        runner.run(agentOf(session), session, ask(session, "Look it up"), () -> false);

        assertThat(toolMessage(session).get("failure")).isEqualTo("INVALID_ARGUMENTS");
        assertThat(countRows("retrieval_log", "session_id = ?", session)).isZero();
    }

    // Scenarios: A Hybrid agent with a pack (offers none); A pack tool called anyway
    @Test
    void aHybridAgentWithAPackIsOfferedNoneOfItsToolsAndCallingOneRunsNothing() {
        ScriptedChatModel model = new ScriptedChatModel()
                .thenCall("", call("c1", "{\"recordId\":\"r1\",\"environment\":\"sandbox\"}"))
                .thenReply("Answer");
        UUID session = chat("HYBRID", TestPacks.PACK, model);

        runner.run(agentOf(session), session, ask(session, "Look it up"), () -> false);

        assertThat(offeredTools(model, 0)).isNotEmpty().doesNotContain(TestPacks.TOOL);
        assertThat(toolMessage(session).get("failure")).isEqualTo("UNKNOWN_TOOL");
        assertThat(countRows("retrieval_log", "session_id = ?", session)).isZero();
    }

    @Test
    void theFixedPipelinesDoNotOfferPacks() {
        assertThat(ragModes.get("NAIVE").offersDataToolPacks()).isFalse();
        assertThat(ragModes.get("HYBRID").offersDataToolPacks()).isFalse();
        assertThat(ragModes.get(TestPacks.MODE).offersDataToolPacks()).isTrue();
    }

    // Scenarios: An agent with a pack in a mode that offers packs; Every group has its tools (offered)
    @Test
    void thePaymentPlatformPacksToolsAreOfferedBesideTheFixedAndOptionalTools() {
        ScriptedChatModel model = new ScriptedChatModel().thenReply("Answer");
        UUID session = chat(TestPacks.MODE, "payment_platform", model);
        jdbcTemplate.update("UPDATE agent SET allowed_tools = '[\"emailTool\"]'::jsonb WHERE id = ?", agentOf(session));

        runner.run(agentOf(session), session, ask(session, "Look it up"), () -> false);

        List<String> offered = offeredTools(model, 0);
        List<String> packTools = dataToolPacks.list().stream().filter(pack -> pack.name().equals("payment_platform"))
                .findFirst().orElseThrow().tools().stream().map(DataTool::name).toList();
        assertThat(packTools).hasSize(20);
        assertThat(offered).containsAll(packTools).doesNotHaveDuplicates();
        assertThat(offered).contains(tools.listFixedTools().stream().map(ToolVO::getCallName).toArray(String[]::new));
        assertThat(offered).contains(tools.listOptionalTools().stream().filter(tool -> tool.getName().equals("emailTool"))
                .map(ToolVO::getCallName).findFirst().orElseThrow());
    }

    @Test
    void aModeThatOffersPacksOffersNoneTheAgentDoesNotList() {
        ScriptedChatModel model = new ScriptedChatModel().thenReply("Answer");
        UUID session = chat(TestPacks.MODE, null, model);

        runner.run(agentOf(session), session, ask(session, "Hello"), () -> false);

        assertThat(offeredTools(model, 0)).doesNotContain(TestPacks.TOOL);
    }

    /** A chat with an agent of {@code mode} listing {@code pack} (none when null), and no knowledge bases. */
    private UUID chat(String mode, String pack, ScriptedChatModel model) {
        when(chatClientRegistry.get("deepseek-flash")).thenReturn(ChatClient.builder(model).build());
        when(chatClientRegistry.getForStreaming("deepseek-flash")).thenReturn(ChatClient.builder(model).build());
        UUID agent = insertAgent("Analyst");
        jdbcTemplate.update("UPDATE agent SET rag_mode = ?, allowed_tool_packs = ?::jsonb WHERE id = ?", mode,
                pack == null ? "[]" : "[\"" + pack + "\"]", agent);
        return insertChatSession(agent, "chat");
    }

    private UUID agentOf(UUID session) {
        return jdbcTemplate.queryForObject("SELECT agent_id FROM chat_session WHERE id = ?", UUID.class, session);
    }

    private UUID ask(UUID session, String question) {
        return jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) "
                + "VALUES (?, 'user', ?) RETURNING id", UUID.class, session, question);
    }

    private Map<String, Object> toolMessage(UUID session) {
        return toolMessages(session).stream().reduce((first, second) -> {
            throw new AssertionError("more than one tool message");
        }).orElseThrow();
    }

    private List<Map<String, Object>> toolMessages(UUID session) {
        return jdbcTemplate.queryForList("SELECT id, content, metadata->'toolResponse'->>'failure' AS failure "
                + "FROM chat_message WHERE session_id = ? AND role = 'tool' ORDER BY created_at", session);
    }

    private static List<String> offeredTools(ScriptedChatModel model, int call) {
        ToolCallingChatOptions options = (ToolCallingChatOptions) model.prompts.get(call).getOptions();
        return options.getToolCallbacks().stream().map(ToolCallback::getToolDefinition).map(d -> d.name()).toList();
    }

    private static AssistantMessage.ToolCall call(String id, String arguments) {
        return new AssistantMessage.ToolCall(id, "function", TestPacks.TOOL, arguments);
    }

}
