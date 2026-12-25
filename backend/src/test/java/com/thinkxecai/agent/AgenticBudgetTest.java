package com.thinkxecai.agent;

import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.rag.tool.KnowledgeTools;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.thinkxecai.agent.ScriptedChatModel.call;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * An Agentic run's limits (agent-runtime spec, ADR 095), set low here: 3 model calls and 3 tool calls. The calls are
 * {@code listDocuments} with a different filter each, so none repeats and none needs the embedding model.
 */
@TestPropertySource(properties = {"thinkxecai.rag.agentic.max-model-calls=3",
        "thinkxecai.rag.agentic.max-tool-calls=3"})
class AgenticBudgetTest extends ServiceTestSupport {

    @Autowired
    private AgentRunner runner;

    @MockitoBean
    private ChatClientRegistry chatClientRegistry;

    @MockitoBean
    private GeneratedMessagePublisher publisher;

    private final ScriptedChatModel model = new ScriptedChatModel();
    private UUID agent;
    private UUID session;

    @BeforeEach
    void anAgenticAgentWithAKnowledgeBase() {
        when(chatClientRegistry.get("deepseek-flash")).thenReturn(ChatClient.builder(model).build());
        when(chatClientRegistry.getForStreaming("deepseek-flash")).thenReturn(ChatClient.builder(model).build());
        UUID kb = insertKnowledgeBase("Docs");
        agent = insertAgent("Investigator");
        jdbcTemplate.update("UPDATE agent SET rag_mode = 'AGENTIC', allowed_kbs = ?::jsonb WHERE id = ?",
                "[\"" + kb + "\"]", agent);
        session = insertChatSession(agent, "chat");
    }

    private static final String MARKUP = "<｜｜DSML｜｜ invoke name=\"listDocuments\"";

    // Scenario: Markup one call before the last (ADR 106)
    @Test
    void aReplyAskedAgainAsTheLastCallHasNoToolsAndTheAnswerNowLine() {
        model.thenCall("", list("c1", "a")).thenReply(MARKUP).thenReply("Answer");

        runner.run(agent, session, ask(), () -> false);

        assertThat(model.prompts).hasSize(3);
        assertThat(offeredTools(model.prompts.get(1))).contains(KnowledgeTools.DOCUMENTS);
        assertThat(offeredTools(model.prompts.get(2))).isEmpty();
        assertThat(systemText(model.prompts.get(2))).endsWith("\n\n" + RunBudget.ANSWER_NOW);
        assertThat(lastContent()).isEqualTo("Answer");
    }

    @Test
    void aReplyAskedAgainAsTheLastCallThatAsksForToolsRunsNone() {
        model.thenCall("", list("c1", "a")).thenReply(MARKUP).thenCall("", list("c2", "b"));

        UUID question = ask();
        queueChatRun(session, question);
        runner.run(agent, session, question, () -> false);

        assertThat(model.prompts).hasSize(3);
        assertThat(toolMessages()).hasSize(1);
        assertThat(chatRun(question)).containsEntry("outcome", "MODEL_CALLS");
    }

    // Scenario: Markup on the last call (ADR 106)
    @Test
    void markupOnTheLastCallIsNotAskedAgainPastTheLimit() {
        model.thenCall("", list("c1", "a")).thenCall("", list("c2", "b")).thenReply(MARKUP).thenReply("Answer");

        UUID question = ask();
        queueChatRun(session, question);
        runner.run(agent, session, question, () -> false);

        assertThat(model.prompts).hasSize(3);
        assertThat(lastContent()).isEqualTo(AgentNotices.MODEL_FAILED);
        assertThat(chatRun(question)).containsEntry("outcome", "FAILED");
    }

    // Scenario: The last model call answers
    @Test
    void theLastModelCallHasNoToolsAndTheAnswerNowLine() {
        model.thenCall("", list("c1", "a")).thenCall("", list("c2", "b")).thenReply("Answer");

        runner.run(agent, session, ask(), () -> false);

        assertThat(model.prompts).hasSize(3);
        assertThat(offeredTools(model.prompts.get(1))).contains(KnowledgeTools.DOCUMENTS);
        assertThat(systemText(model.prompts.get(1))).doesNotContain(RunBudget.ANSWER_NOW);
        assertThat(offeredTools(model.prompts.get(2))).isEmpty();
        assertThat(systemText(model.prompts.get(2))).endsWith("\n\n" + RunBudget.ANSWER_NOW);
        assertThat(lastContent()).isEqualTo("Answer");
    }

    // Scenarios: Three calls with two left; The tool limit is reached early
    @Test
    void callsPastTheToolLimitAreRefusedAndTheNextCallHasNoTools() {
        model.thenCall("", list("c1", "a"))
                .thenCall("", list("c2", "b"), list("c3", "c"), list("c4", "d"))
                .thenReply("Answer");

        runner.run(agent, session, ask(), () -> false);

        List<Map<String, Object>> tools = toolMessages();
        assertThat(tools).extracting(tool -> tool.get("failure")).containsExactly(null, null, null, "REFUSED");
        assertThat((String) tools.get(3).get("content")).contains(RunBudget.usedUp(3));
        assertThat(model.prompts).hasSize(3);
        assertThat(offeredTools(model.prompts.get(2))).isEmpty();
        assertThat(lastContent()).isEqualTo("Answer");
    }

    // Scenario: Failed calls count
    @Test
    void aFailedCallCountsAgainstTheToolLimit() {
        model.thenCall("", list("c1", "a"), call("c2", KnowledgeTools.DOCUMENTS, "{\"page\": 1}"), list("c3", "b"))
                .thenReply("Answer");

        runner.run(agent, session, ask(), () -> false);

        assertThat(toolMessages()).extracting(tool -> tool.get("failure"))
                .containsExactly(null, "INVALID_ARGUMENTS", null);
        assertThat(offeredTools(model.prompts.get(1))).isEmpty();
    }

    // Scenario: A call to a tool the agent does not have counts
    @Test
    void aCallToAToolTheAgentDoesNotHaveCountsAgainstTheToolLimit() {
        model.thenCall("", call("c1", "made_up", "{}"), call("c2", "made_up", "{\"x\": 1}"),
                        call("c3", "made_up", "{\"x\": 2}"))
                .thenReply("Answer");

        runner.run(agent, session, ask(), () -> false);

        assertThat(toolMessages()).extracting(tool -> tool.get("failure"))
                .containsExactly("UNKNOWN_TOOL", "UNKNOWN_TOOL", "UNKNOWN_TOOL");
        assertThat(offeredTools(model.prompts.get(1))).isEmpty();
        assertThat(lastContent()).isEqualTo("Answer");
    }

    // Scenario: A reply that asks for tools anyway
    @Test
    void aLastReplyThatStillAsksForToolsRunsNoneAndLeavesTheNotice() {
        model.thenCall("", list("c1", "a")).thenCall("", list("c2", "b")).thenCall("", list("c3", "c"));

        UUID question = ask();
        queueChatRun(session, question);
        runner.run(agent, session, question, () -> false);

        assertThat(model.prompts).hasSize(3);
        assertThat(toolMessages()).hasSize(2);
        assertThat(lastContent()).isEqualTo("The agent used its 3 model calls without finishing the request.");
        assertThat(chatRun(question)).containsEntry("outcome", "MODEL_CALLS").containsEntry("steps", 3);
    }

    // Scenario: Asking after the tool limit
    @Test
    void aReplyAskingAfterTheToolLimitRunsNoneAndTheModelIsAskedAgainWithoutTools() {
        model.thenCall("", list("c1", "a"), list("c2", "b"), list("c3", "c"))
                .thenCall("I would look again.", list("c4", "d"))
                .thenReply("Answer");

        runner.run(agent, session, ask(), () -> false);

        assertThat(toolMessages()).hasSize(3);
        assertThat(model.prompts).hasSize(3);
        assertThat(offeredTools(model.prompts.get(1))).isEmpty();
        assertThat(offeredTools(model.prompts.get(2))).isEmpty();
        // The call no result answers is not remembered: the model would refuse such a history.
        assertThat(model.prompts.get(2).getInstructions()).noneMatch(message ->
                message instanceof AssistantMessage assistant && assistant.getToolCalls().stream()
                        .anyMatch(toolCall -> toolCall.id().equals("c4")));
        assertThat(model.prompts.get(2).getInstructions()).anyMatch(message ->
                message instanceof AssistantMessage assistant && "I would look again.".equals(assistant.getText()));
        assertThat(lastContent()).isEqualTo("Answer");
    }

    private static AssistantMessage.ToolCall list(String id, String docType) {
        return call(id, KnowledgeTools.DOCUMENTS, "{\"docTypes\": [\"" + docType + "\"]}");
    }

    private static List<String> offeredTools(Prompt prompt) {
        return ((ToolCallingChatOptions) prompt.getOptions()).getToolCallbacks().stream()
                .map(tool -> tool.getToolDefinition().name()).toList();
    }

    private static String systemText(Prompt prompt) {
        return prompt.getInstructions().stream().filter(SystemMessage.class::isInstance).findFirst()
                .orElseThrow().getText();
    }

    private UUID ask() {
        return jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) "
                + "VALUES (?, 'user', 'Which documents are there?') RETURNING id", UUID.class, session);
    }

    private List<Map<String, Object>> toolMessages() {
        return jdbcTemplate.queryForList("SELECT content, metadata->'toolResponse'->>'failure' AS failure "
                + "FROM chat_message WHERE session_id = ? AND role = 'tool' ORDER BY created_at", session);
    }

    private String lastContent() {
        return jdbcTemplate.queryForObject("SELECT content FROM chat_message WHERE session_id = ? "
                + "ORDER BY created_at DESC LIMIT 1", String.class, session);
    }

}
