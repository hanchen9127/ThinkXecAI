package com.thinkxecai.agent;

import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.conditions.CaseConditions;
import com.thinkxecai.datatool.ConditionField;
import com.thinkxecai.datatool.DataToolPack;
import com.thinkxecai.datatool.TestPacks;
import com.thinkxecai.service.CaseConditionService;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.thinkxecai.agent.ScriptedChatModel.call;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Case conditions and {@code ask_user} in Agentic runs, end to end below the HTTP layer (case-conditions,
 * agent-runtime and rag-modes specs): the real mode, runtime, extraction and change log; a scripted model, and a test
 * pack declaring an environment scope field and a record id kind.
 */
@Import(CaseConditionRunTest.CasePack.class)
@ExtendWith(OutputCaptureExtension.class)
class CaseConditionRunTest extends ServiceTestSupport {

    private static final String PACK = "case_pack";
    private static final String TOOL = "echo_case";

    @TestConfiguration
    static class CasePack {

        @Bean
        DataToolPack casePack() {
            return TestPacks.withFields(TestPacks.pack(PACK, new TestPacks.EchoRecord(TOOL)),
                    ConditionField.scope("environment", "The environment.", List.of("sandbox", "production")),
                    ConditionField.id("recordId", "A record."));
        }

    }

    @Autowired
    private AgentRunner runner;

    @Autowired
    private CaseConditionService caseConditions;

    @MockitoBean
    private ChatClientRegistry chatClientRegistry;

    @MockitoBean
    private GeneratedMessagePublisher publisher;

    private final ScriptedChatModel model = new ScriptedChatModel();
    private UUID agent;
    private UUID session;

    @BeforeEach
    void anAgenticAgentWithThePack() {
        when(chatClientRegistry.get("deepseek-flash")).thenReturn(ChatClient.builder(model).build());
        when(chatClientRegistry.getForStreaming("deepseek-flash")).thenReturn(ChatClient.builder(model).build());
        agent = insertAgent("Investigator");
        jdbcTemplate.update("UPDATE agent SET rag_mode = 'AGENTIC', allowed_tool_packs = ?::jsonb WHERE id = ?",
                "[\"" + PACK + "\"]", agent);
        session = insertChatSession(agent, "chat");
    }

    // Scenarios: A message missing the environment ends asking; The reply sets it; A correction clears the ids
    // (task 3.5)
    @Test
    void itAsksForTheEnvironmentTheReplySetsItAndACorrectionClearsTheRecord() {
        model.thenExtract("{\"recordId\": [\"r1\"]}")
                .thenCall("", call("c1", AskUserTool.NAME,
                        "{\"missingFields\": [\"environment\"], \"question\": \"Which environment?\"}"));
        UUID asking = ask("Why did r1 fail?");
        queueChatRun(session, asking);
        runner.run(agent, session, asking, () -> false);

        assertThat(model.prompts).hasSize(1);
        assertThat(model.extractions).hasSize(1);
        assertThat(systemText(model.prompts.get(0))).contains("Case conditions:\n- recordId: r1\n"
                + "More tools to look up records are offered once a new message from the user states: environment.");
        assertThat(offeredTools(model.prompts.get(0))).contains(AskUserTool.NAME).doesNotContain(TOOL);
        Map<String, Object> asked = lastMessage();
        assertThat(asked.get("content")).isEqualTo("Which environment?");
        assertThat(chatRun(asking)).containsEntry("status", "ENDED").containsEntry("outcome", "ASKED_USER")
                .containsEntry("steps", 1);
        assertThat(asked.get("missing")).isEqualTo("[\"environment\"]");

        model.thenExtract("{\"environment\": \"sandbox\"}").thenReply("Answer in sandbox");
        runner.run(agent, session, ask("Sandbox."), () -> false);

        assertThat(userText(model.extractions.get(1))).contains("\"recordId\"", "\"r1\"", "Sandbox.");
        assertThat(systemText(model.prompts.get(1))).contains("- environment: sandbox\n- recordId: r1")
                .doesNotContain("corrected", "Cleared", "More tools");
        assertThat(offeredTools(model.prompts.get(1))).contains(TOOL);

        model.thenExtract("{\"environment\": \"production\"}").thenReply("Answer in production");
        runner.run(agent, session, ask("Sorry, production."), () -> false);

        assertThat(systemText(model.prompts.get(2)))
                .contains("- environment: production (corrected from sandbox)",
                        "Cleared by this message: recordId r1.",
                        "Query again under the new conditions, and do not use the cleared ids.")
                .doesNotContain("- recordId: r1");
        CaseConditions now = caseConditions.current(session);
        assertThat(now.values()).containsExactly(Map.entry("environment", "production"));
        assertThat(now.ids()).isEmpty();
        assertThat(lastMessage().get("content")).isEqualTo("Answer in production");
    }

    // Scenario: ask_user with other calls ends the run after them
    @Test
    void theOtherCallsOfTheReplyRunBeforeTheRunEndsAsking(CapturedOutput output) {
        model.thenExtract("{\"environment\": \"sandbox\"}").thenCall("", call("c1", TOOL, "{\"recordId\": \"r1\", \"environment\": \"sandbox\"}"),
                call("c2", AskUserTool.NAME, "{\"missingFields\": [\"symptom\"], \"question\": \"What did you see?\"}"));

        runner.run(agent, session, ask("Check r1 in sandbox."), () -> false);

        assertThat(model.prompts).hasSize(1);
        assertThat(toolFailures()).containsExactly(null, null);
        assertThat(lastMessage().get("content")).isEqualTo("What did you see?");
        assertThat(output.getOut()).contains("session " + session + " ended: ASKED_USER");
    }

    // Scenario: ask_user without missing fields is invalid and the run goes on
    @Test
    void anEmptyListOfMissingFieldsIsInvalidAndTheRunGoesOn() {
        model.thenCall("", call("c1", AskUserTool.NAME, "{\"missingFields\": [], \"question\": \"Which?\"}"))
                .thenReply("Answer");

        runner.run(agent, session, ask("Why?"), () -> false);

        assertThat(toolFailures()).containsExactly("INVALID_ARGUMENTS");
        assertThat(lastMessage().get("content")).isEqualTo("Answer");
        assertThat(lastMessage().get("missing")).isNull();
    }

    // Scenario: ask_user counts against the tool calls, and is withdrawn with the other tools at the limit
    @Test
    void askUserUsesOneOfTheToolCallsAndIsWithdrawnAtTheLimit() {
        List<AssistantMessage.ToolCall> calls = new ArrayList<>();
        calls.add(call("a", AskUserTool.NAME, "{\"missingFields\": [], \"question\": \"Which?\"}"));
        for (int i = 0; i < 29; i++) {
            calls.add(call("c" + i, TOOL, "{\"recordId\": \"r" + i + "\", \"environment\": \"sandbox\"}"));
        }
        model.thenExtract("{\"environment\": \"sandbox\"}").thenCall("", calls.toArray(AssistantMessage.ToolCall[]::new)).thenReply("Answer");

        runner.run(agent, session, ask("Why?"), () -> false);

        assertThat(offeredTools(model.prompts.get(0))).contains(AskUserTool.NAME, TOOL);
        assertThat(offeredTools(model.prompts.get(1))).isEmpty();
        assertThat(lastMessage().get("content")).isEqualTo("Answer");
    }

    // Scenario: A failed extraction keeps the conditions so far and the run goes on
    @Test
    void aFailedExtractionIsRecordedAndTheRunGoesOnWithTheConditionsSoFar() {
        model.thenExtract("{\"environment\": \"sandbox\"}").thenReply("First");
        runner.run(agent, session, ask("In sandbox."), () -> false);
        model.thenExtractionFails().thenReply("Second");

        runner.run(agent, session, ask("Production now."), () -> false);

        assertThat(systemText(model.prompts.get(1))).contains("Case conditions:\n- environment: sandbox");
        assertThat(jdbcTemplate.queryForList("SELECT status FROM condition_extraction e JOIN chat_message m "
                + "ON m.id = e.message_id WHERE m.session_id = ? ORDER BY m.created_at", String.class, session))
                .containsExactly("OK", "FAILED");
        assertThat(caseConditions.current(session).values()).containsExactly(Map.entry("environment", "sandbox"));
        assertThat(lastMessage().get("content")).isEqualTo("Second");
    }

    // Scenario: The message could not be read
    @Test
    void whenTheMessageCannotBeReadEveryPackToolIsOffered() {
        model.thenExtractionFails().thenReply("Answer");

        runner.run(agent, session, ask("Check r1 in sandbox."), () -> false);

        assertThat(offeredTools(model.prompts.get(0))).contains(TOOL);
        assertThat(systemText(model.prompts.get(0))).contains("Case conditions: none given yet.")
                .doesNotContain("More tools");
    }

    // Scenario: An account in a message that could not be read
    @Test
    void afterAFailedReadingTheNextRunAsksForWhatThatMessageGave() {
        model.thenExtractionFails().thenReply("First");
        runner.run(agent, session, ask("Check r1 in sandbox."), () -> false);
        model.thenReply("Second");

        runner.run(agent, session, ask("And its refunds?"), () -> false);

        assertThat(offeredTools(model.prompts.get(1))).doesNotContain(TOOL);
        assertThat(systemText(model.prompts.get(1))).contains("states: environment.", "even if an earlier message gave them.");
    }

    @Test
    void aWaitingToolCalledAnywayIsUnknown() {
        model.thenCall("", call("c1", TOOL, "{\"recordId\": \"r1\", \"environment\": \"sandbox\"}"))
                .thenReply("Answer");

        runner.run(agent, session, ask("Check r1."), () -> false);

        assertThat(toolFailures()).containsExactly("UNKNOWN_TOOL");
    }

    // Scenarios: Nothing given yet; The extraction call is not one of the model calls
    @Test
    void withNothingGivenTheBlockSaysSoAndTheExtractionIsNotAModelCall() {
        model.thenReply("Answer");

        runner.run(agent, session, ask("Hello."), () -> false);

        assertThat(model.extractions).hasSize(1);
        assertThat(model.prompts).hasSize(1);
        assertThat(systemText(model.prompts.get(0))).contains("Case conditions: none given yet.");
        assertThat(offeredTools(model.extractions.get(0))).isEmpty();
    }

    // Scenario: A run whose message cannot be read goes on with the conditions so far
    @Test
    void aMessageThatIsGoneOfAnotherSessionOrNotTheUsersIsNotRead() {
        model.thenExtract("{\"environment\": \"sandbox\"}").thenReply("First");
        runner.run(agent, session, ask("In sandbox."), () -> false);
        UUID gone = ask("Production now.");
        jdbcTemplate.update("DELETE FROM chat_message WHERE id = ?", gone);
        UUID elsewhere = jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) "
                + "VALUES (?, 'user', 'Production.') RETURNING id", UUID.class, insertChatSession(agent, "other"));
        UUID reply = jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) "
                + "VALUES (?, 'assistant', 'Production?') RETURNING id", UUID.class, session);

        for (UUID trigger : List.of(gone, elsewhere, reply)) {
            model.thenReply("Answer");
            runner.run(agent, session, trigger, () -> false);
        }

        assertThat(model.extractions).hasSize(1);
        assertThat(model.prompts).hasSize(4);
        assertThat(model.prompts.subList(1, 4)).allSatisfy(prompt ->
                assertThat(systemText(prompt)).contains("Case conditions:\n- environment: sandbox"));
        assertThat(countRows("condition_extraction", "session_id = ?", session)).isEqualTo(1);
    }

    // Scenario: Stopped during extraction
    @Test
    void aStopDuringTheReadingKeepsItAndMakesNoModelCall() {
        model.thenExtract("{\"environment\": \"sandbox\"}");

        runner.run(agent, session, ask("In sandbox."), () -> !model.extractions.isEmpty());

        assertThat(model.prompts).isEmpty();
        assertThat(caseConditions.current(session).values()).containsExactly(Map.entry("environment", "sandbox"));
        assertThat(lastMessage().get("content")).isEqualTo(AgentNotices.STOPPED);
    }

    // Scenarios: A Hybrid run reads no conditions; ask_user in Hybrid is unknown
    @Test
    void aHybridRunMakesNoExtractionAndTreatsAskUserAsUnknown() {
        jdbcTemplate.update("UPDATE agent SET rag_mode = 'HYBRID' WHERE id = ?", agent);
        model.thenCall("", call("c1", AskUserTool.NAME, "{\"missingFields\": [\"environment\"], \"question\": \"?\"}"))
                .thenReply("Answer");

        runner.run(agent, session, ask("Why?"), () -> false);

        assertThat(model.extractions).isEmpty();
        assertThat(systemText(model.prompts.get(0))).doesNotContain("Case conditions");
        assertThat(offeredTools(model.prompts.get(0))).doesNotContain(AskUserTool.NAME);
        assertThat(toolFailures()).containsExactly("UNKNOWN_TOOL");
        assertThat(caseConditions.listBySession(session)).isEmpty();
    }

    private static List<String> offeredTools(Prompt prompt) {
        if (!(prompt.getOptions() instanceof ToolCallingChatOptions options) || options.getToolCallbacks() == null) {
            return List.of();
        }
        return options.getToolCallbacks().stream().map(tool -> tool.getToolDefinition().name()).toList();
    }

    private static String systemText(Prompt prompt) {
        return prompt.getInstructions().stream().filter(SystemMessage.class::isInstance).findFirst()
                .orElseThrow().getText();
    }

    private static String userText(Prompt prompt) {
        List<Message> sent = prompt.getInstructions();
        return sent.get(sent.size() - 1).getText();
    }

    private UUID ask(String text) {
        return jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) "
                + "VALUES (?, 'user', ?) RETURNING id", UUID.class, session, text);
    }

    private List<String> toolFailures() {
        return jdbcTemplate.queryForList("SELECT metadata->'toolResponse'->>'failure' FROM chat_message "
                + "WHERE session_id = ? AND role = 'tool' ORDER BY created_at", String.class, session);
    }

    private Map<String, Object> lastMessage() {
        return jdbcTemplate.queryForMap("SELECT content, metadata->'askUser'->>'missingFields' AS missing "
                + "FROM chat_message WHERE session_id = ? ORDER BY created_at DESC LIMIT 1", session);
    }

}
