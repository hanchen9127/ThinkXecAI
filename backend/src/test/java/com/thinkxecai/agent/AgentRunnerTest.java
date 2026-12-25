package com.thinkxecai.agent;

import org.springframework.ai.chat.model.ChatResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.agent.tool.TerminateTool;
import com.thinkxecai.model.ChatRunOutcome;
import com.thinkxecai.model.TokenUsage;
import com.thinkxecai.model.vo.ChatMessageVO;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static com.thinkxecai.agent.ScriptedChatModel.call;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The Think-Execute loop against the real database and the real tools, with a scripted model in place
 * of DeepSeek and Gemini: what it saves, what the model sees, and how a run that cannot finish ends.
 */
class AgentRunnerTest extends ServiceTestSupport {

    /** DeepSeek's marker of tool calls written as text, as application.yaml sets it. */
    private static final String MARKER = "<｜｜DSML｜｜";

    private static final String MODEL = "deepseek-flash";
    private static final ObjectMapper JSON = new ObjectMapper();
    /** A run nobody stops. */
    private static final BooleanSupplier NOT_STOPPED = () -> false;

    @Autowired
    private AgentRunner runner;

    @Autowired
    private AgentRuntimeFactory runtimeFactory;

    /** Every run here starts at 2026-12-03 03:05 UTC (ADR 073), so the system message is known exactly. */
    @TestBean
    private RunClockFactory runClockFactory;

    static RunClockFactory runClockFactory() {
        return new RunClockFactory("UTC", Clock.fixed(Instant.parse("2026-12-03T03:05:00Z"), ZoneOffset.UTC));
    }

    private static final String TIME_LINE = "The current time is 2026-12-03 03:05 (UTC).";

    @MockitoBean
    private ChatClientRegistry chatClientRegistry;

    @MockitoBean
    private GeneratedMessagePublisher publisher;

    /** Naive's fixed retrieval embeds the question of an agent with knowledge bases; never the real Ollama here. */
    @MockitoBean
    private EmbeddingModel embeddingModel;

    private final ScriptedChatModel model = new ScriptedChatModel();
    private UUID agent;
    private UUID session;

    @BeforeEach
    void agentAndSession() {
        when(chatClientRegistry.get(MODEL)).thenReturn(ChatClient.builder(model).build());
        when(chatClientRegistry.getForStreaming(MODEL)).thenReturn(ChatClient.builder(model).build());
        when(chatClientRegistry.streamEndsWithFinish(MODEL)).thenReturn(true);
        float[] query = new float[1024];
        query[0] = 1f;
        when(embeddingModel.embed(anyString())).thenReturn(query);
        agent = insertAgent("Helper");
        session = insertChatSession(agent, "chat");
    }

    /** The newest user message, which each run answers, as for a run started by its chat event. */
    private UUID lastQuestion;

    private UUID userSays(String text) {
        lastQuestion = insert("user", text, null);
        return lastQuestion;
    }

    private UUID insert(String role, String content, String metadata) {
        return jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content, metadata) "
                + "VALUES (?, ?, ?, ?::jsonb) RETURNING id", UUID.class, session, role, content, metadata);
    }

    private List<Map<String, Object>> rows() {
        return jdbcTemplate.queryForList("SELECT role, content, metadata::text AS metadata FROM chat_message "
                + "WHERE session_id = ? ORDER BY created_at", session);
    }

    private List<String> roles() {
        return rows().stream().map(row -> (String) row.get("role")).toList();
    }

    private String lastContent() {
        List<Map<String, Object>> rows = rows();
        return (String) rows.get(rows.size() - 1).get("content");
    }

    /** Why each stored tool result failed, in order; null for a success (ADR 064). */
    private List<String> failures() {
        return jdbcTemplate.queryForList("SELECT metadata->'toolResponse'->>'failure' FROM chat_message "
                + "WHERE session_id = ? AND role = 'tool' ORDER BY created_at", String.class, session);
    }

    private Prompt prompt(int index) {
        return model.prompts.get(index);
    }

    /** The newest question, with the queued run a post through the API stores for it (ADR 102). */
    private UUID userPosts(String text) {
        UUID message = userSays(text);
        queueChatRun(session, message);
        return message;
    }

    private static Map<String, Object> ended(String outcome, int steps) {
        return Map.of("status", "ENDED", "outcome", outcome, "steps", steps, "started", true, "ended", true);
    }

    // Scenario: A posted message is queued with its run (the rest)
    @Test
    void anAnsweredRunEndsAnsweredWithTheStepOfItsAnswer() {
        UUID question = userPosts("What is the date?");
        model.thenCall("Let me check.", call("c1", "getDate", "{}")).thenReply("Today.");

        runner.run(agent, session, question, NOT_STOPPED);

        assertThat(chatRun(question)).isEqualTo(ended("ANSWERED", 2));
    }

    // Scenario: A run that fails at its third model call
    @Test
    void aRunThatFailsKeepsTheStepsItSavedAndEndsFailedWithItsNotice() {
        UUID question = userPosts("Keep checking the date.");
        model.thenCall("", call("c1", "getDate", "{}")).thenCall("", call("c2", "getDate", "{}")).then(() -> {
            throw new RuntimeException("HTTP 503 - overloaded");
        });

        runner.run(agent, session, question, NOT_STOPPED);

        assertThat(chatRun(question)).isEqualTo(ended("FAILED", 2));
        assertThat(lastContent()).isEqualTo(AgentNotices.MODEL_FAILED);
    }

    // Scenario: A failed run ends with its notice
    @Test
    void aRunWhoseAgentIsGoneEndsFailedWithoutAStep() {
        UUID question = userPosts("Hello");
        jdbcTemplate.update("DELETE FROM agent WHERE id = ?", agent);

        runner.run(agent, session, question, NOT_STOPPED);

        assertThat(chatRun(question)).isEqualTo(ended("FAILED", 0));
    }

    @Test
    void eachEndingOfTheLoopIsStoredWithItsOutcome() {
        UUID terminated = userPosts("Thanks, that's all.");
        model.thenCall("Glad to help.", call("t", "terminate", "{}"));
        runner.run(agent, session, terminated, NOT_STOPPED);
        assertThat(chatRun(terminated)).isEqualTo(ended("TERMINATED", 1));

        UUID stopped = userPosts("Hello");
        runner.run(agent, session, stopped, () -> true);
        assertThat(chatRun(stopped)).isEqualTo(ended("STOPPED", 0));

        UUID endless = userPosts("Keep checking the date.");
        for (int step = 0; step < AgentLimits.MAX_STEPS; step++) {
            model.thenCall("", call("call_" + step, "getDate", "{}"));
        }
        runner.run(agent, session, endless, NOT_STOPPED);
        assertThat(chatRun(endless)).isEqualTo(ended("MAX_STEPS", AgentLimits.MAX_STEPS));
    }

    // Scenario: A queued run that is stopped
    @Test
    void aNoticeForAQueuedRunEndsItAndAnEndedRunKeepsItsEnding() {
        UUID queued = userPosts("Hello");

        runner.notify(session, queued, AgentNotices.STOPPED, ChatRunOutcome.STOPPED);
        assertThat(chatRun(queued)).isEqualTo(
                Map.of("status", "ENDED", "outcome", "STOPPED", "steps", 0, "started", false, "ended", true));

        runner.notify(session, queued, AgentNotices.BUSY, ChatRunOutcome.FAILED);
        assertThat(chatRun(queued)).containsEntry("outcome", "STOPPED");
    }

    @Test
    void aPlainAnswerIsSavedAndPublished() {
        userSays("Hello");
        model.thenReply("Hi, how can I help?");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant");
        assertThat(lastContent()).isEqualTo("Hi, how can I help?");
        verify(publisher).publish(eq(session), any(ChatMessageVO.class));
    }

    @Test
    void aToolStepSavesTheCallAndItsResultThenTheAnswer() {
        userSays("What is the date?");
        model.thenCall("Let me check.", call("", "getDate", "{}")).thenReply("Today is the date shown.");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant", "tool", "assistant");
        String callId = jdbcTemplate.queryForObject("SELECT metadata->'toolCalls'->0->>'id' FROM chat_message "
                + "WHERE session_id = ? AND role = 'assistant' AND metadata IS NOT NULL", String.class, session);
        String resultId = jdbcTemplate.queryForObject("SELECT metadata->'toolResponse'->>'id' FROM chat_message "
                + "WHERE session_id = ? AND role = 'tool'", String.class, session);
        assertThat(callId).startsWith("call_").isEqualTo(resultId);
        assertThat(failures()).containsExactly((String) null);
        // getDate answers the run's date (ADR 073).
        assertThat(jdbcTemplate.queryForObject("SELECT content FROM chat_message WHERE session_id = ? AND role = 'tool'",
                String.class, session)).contains("2026-12-03");
        // The second model call sees the call and its result.
        List<Message> second = prompt(1).getInstructions();
        assertThat(second.get(second.size() - 2)).isInstanceOfSatisfying(AssistantMessage.class, assistant ->
                assertThat(assistant.getToolCalls()).extracting(AssistantMessage.ToolCall::id).containsExactly(callId));
        assertThat(second.get(second.size() - 1)).isInstanceOfSatisfying(ToolResponseMessage.class, results ->
                assertThat(results.getResponses()).extracting(ToolResponseMessage.ToolResponse::id).containsExactly(callId));
        verify(publisher, times(3)).publish(eq(session), any(ChatMessageVO.class));
    }

    @Test
    void parallelCallsSaveOneResultEach() {
        userSays("Where and when?");
        model.thenCall("", call("a", "getCity", "{}"), call("b", "getDate", "{}")).thenReply("Done.");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant", "tool", "tool", "assistant");
        List<String> resultIds = jdbcTemplate.queryForList("SELECT metadata->'toolResponse'->>'id' FROM chat_message "
                + "WHERE session_id = ? AND role = 'tool' ORDER BY created_at", String.class, session);
        assertThat(resultIds).containsExactly("a", "b");
    }

    @Test
    void terminateEndsTheRunAfterItsResultIsSaved() {
        userSays("Thanks, that's all.");
        model.thenCall("Glad to help.", call("t", "terminate", "{}"));

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant", "tool");
        assertThat(model.prompts).hasSize(1);
    }

    @Test
    void terminateWithoutAnAnswerDoesNotEndTheRun() {
        // seen with Gemini: the tool results are there, but the user would get no text at all
        userSays("What is the date?");
        model.thenCall("", call("d", "getDate", "{}"))
                .thenCall("", call("t", "terminate", "{}"))
                .thenReply("Today is 2026-10-20.");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant", "tool", "assistant", "tool", "assistant");
        String result = jdbcTemplate.queryForObject("SELECT content FROM chat_message WHERE session_id = ? "
                + "AND metadata->'toolResponse'->>'name' = 'terminate'", String.class, session);
        assertThat(result).isEqualTo(ToolJson.result(TerminateTool.NOT_ENDED));
        // the runtime's rule declined it (ADR 045, 064); the date before it succeeded
        assertThat(failures()).containsExactly(null, "REFUSED");
        assertThat(lastContent()).isEqualTo("Today is 2026-10-20.");
        assertThat(model.prompts).hasSize(3);
        // Gemini called terminate without text again after that result: the next call offers no tools
        assertThat(toolNames(prompt(1))).contains("terminate");
        assertThat(toolNames(prompt(2))).isEmpty();
    }

    private static List<String> toolNames(Prompt prompt) {
        return ((ToolCallingChatOptions) prompt.getOptions()).getToolCallbacks().stream()
                .map(callback -> callback.getToolDefinition().name())
                .toList();
    }

    private List<String> textsOf(Prompt prompt) {
        return prompt.getInstructions().stream()
                .filter(message -> message.getMessageType() != MessageType.SYSTEM)
                .map(message -> message instanceof ToolResponseMessage results
                        ? "tool:" + results.getResponses().get(0).id()
                        : message.getMessageType().getValue() + ":" + message.getText())
                .toList();
    }

    @Test
    void aQueuedRunGetsItsQuestionLast() {
        // U2 arrived while the run for U1 was going, so it is stored before that run's answer
        userSays("first");
        UUID second = userSays("second");
        insert("assistant", "First answer.", null);
        model.thenReply("Second answer.");

        runner.run(agent, session, second, NOT_STOPPED);

        // Gemini refuses a request that ends with the model's turn
        assertThat(textsOf(prompt(0))).containsExactly("user:first", "assistant:First answer.", "user:second");
        assertThat(lastContent()).isEqualTo("Second answer.");
    }

    @Test
    void aQuestionStoredInsideTheEarlierRunsToolStepKeepsThatStep() {
        userSays("first");
        insert("assistant", "", "{\"toolCalls\":[{\"id\":\"d\",\"type\":\"function\",\"name\":\"getDate\",\"arguments\":\"{}\"}]}");
        UUID second = userSays("second");
        insert("tool", "\"2026-10-21\"", "{\"toolResponse\":{\"id\":\"d\",\"name\":\"getDate\",\"responseData\":\"\\\"2026-10-21\\\"\"}}");
        insert("assistant", "It is 2026-10-21.", null);
        model.thenReply("Second answer.");

        runner.run(agent, session, second, NOT_STOPPED);

        assertThat(textsOf(prompt(0))).containsExactly(
                "user:first", "assistant:", "tool:d", "assistant:It is 2026-10-21.", "user:second");
    }

    @Test
    void newerQuestionsAreLeftToTheirOwnRuns() {
        userSays("first");
        UUID second = userSays("second");
        userSays("third");
        insert("assistant", "First answer.", null);
        model.thenReply("Second answer.");

        runner.run(agent, session, second, NOT_STOPPED);

        assertThat(textsOf(prompt(0))).containsExactly("user:first", "assistant:First answer.", "user:second");
    }

    @Test
    void aLongEarlierRunCannotPushTheQuestionOutOfMemory() {
        // messageLength is 10; the earlier run left 15 rows after the question
        userSays("first");
        UUID second = userSays("second");
        for (int i = 1; i <= 15; i++) {
            insert("assistant", "step " + i, null);
        }
        model.thenReply("Second answer.");

        runner.run(agent, session, second, NOT_STOPPED);

        List<String> texts = textsOf(prompt(0));
        assertThat(texts).hasSize(17).startsWith("user:first", "assistant:step 1").endsWith("assistant:step 15", "user:second");
    }

    @Test
    void aQueuedRunRemembersOnlyTheNewestRowsAfterItsQuestion() {
        // at most messageLength + 2 * MAX_STEPS + 1 = 51 rows after the question (ADR 046); here 55
        userSays("first");
        UUID second = userSays("second");
        for (int i = 1; i <= 55; i++) {
            insert("assistant", "step " + i, null);
        }
        model.thenReply("Second answer.");

        runner.run(agent, session, second, NOT_STOPPED);

        List<String> texts = textsOf(prompt(0));
        assertThat(texts).hasSize(2 + 51)
                .doesNotContain("assistant:step 1", "assistant:step 4")
                .startsWith("user:first", "assistant:step 5")
                .endsWith("assistant:step 55", "user:second");
    }

    @Test
    void aDeletedQuestionLeavesTheStoredOrder() {
        userSays("first");
        UUID second = userSays("second");
        insert("assistant", "First answer.", null);
        jdbcTemplate.update("DELETE FROM chat_message WHERE id = ?", second);
        model.thenReply("Hello again.");

        runner.run(agent, session, second, NOT_STOPPED);

        assertThat(textsOf(prompt(0))).containsExactly("user:first", "assistant:First answer.");
    }

    @Test
    void aTriggerThatIsNotAUserMessageLeavesTheStoredOrder() {
        // the API never sends one; moving a model row last would make the model answer itself
        userSays("first");
        UUID answer = insert("assistant", "First answer.", null);
        userSays("second");
        model.thenReply("Second answer.");

        runner.run(agent, session, answer, NOT_STOPPED);

        assertThat(textsOf(prompt(0))).containsExactly("user:first", "assistant:First answer.", "user:second");
    }

    @Test
    void twentyStepsWithoutAnAnswerEndWithANotice() {
        userSays("Keep checking the date.");
        for (int step = 0; step < AgentLimits.MAX_STEPS; step++) {
            model.thenCall("", call("call_" + step, "getDate", "{}"));
        }

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(model.prompts).hasSize(AgentLimits.MAX_STEPS);
        assertThat(rows()).hasSize(1 + 2 * AgentLimits.MAX_STEPS + 1);
        assertThat(lastContent()).isEqualTo(AgentNotices.MAX_STEPS);
    }

    @Test
    void aRunStoppedBeforeItsFirstStepCallsNoModelAndSaysStopped() {
        userSays("Hello");

        runner.run(agent, session, lastQuestion, () -> true);

        assertThat(model.prompts).isEmpty();
        assertThat(roles()).containsExactly("user", "assistant");
        assertThat(lastContent()).isEqualTo(AgentNotices.STOPPED);
    }

    @Test
    void aRunStoppedAfterThinkingRunsNoToolAndTheNextRunForgetsTheCall() {
        userSays("What is the date?");
        model.thenCall("Let me check.", call("c1", "getDate", "{}"));

        // Stopped while the model was answering: the reply is saved, its tool is not run.
        runner.run(agent, session, lastQuestion, () -> !model.prompts.isEmpty());

        assertThat(roles()).containsExactly("user", "assistant", "assistant");
        assertThat(lastContent()).isEqualTo(AgentNotices.STOPPED);

        userSays("Hello?");
        model.thenReply("Hi");
        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(prompt(1).getInstructions()).noneMatch(message ->
                message instanceof AssistantMessage assistant && assistant.hasToolCalls());
        assertThat(lastContent()).isEqualTo("Hi");
    }

    // Scenario: Markup, then an answer (ADR 106)
    @Test
    void aReplyThatWritesToolCallsAsTextIsAskedAgainAndOnlyTheAnswerIsSaved() {
        UUID question = userPosts("Which refunds failed?");
        model.thenReply("Let me look. " + MARKER + " invoke name=\"readDocument\"").thenReply("Two refunds failed.");

        runner.run(agent, session, question, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant");
        assertThat(lastContent()).isEqualTo("Two refunds failed.");
        assertThat(model.prompts).hasSize(2);
        assertThat(chatRun(question)).isEqualTo(ended("ANSWERED", 1));
    }

    // Scenario: Markup twice
    @Test
    void aReplyThatWritesToolCallsAsTextTwiceEndsWithTheModelNotice() {
        UUID question = userPosts("Which refunds failed?");
        model.thenReply(MARKER + " invoke").thenReply("Still " + MARKER);

        runner.run(agent, session, question, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant");
        assertThat(lastContent()).isEqualTo(AgentNotices.MODEL_FAILED);
        assertThat(model.prompts).hasSize(2);
        assertThat(chatRun(question)).isEqualTo(ended("FAILED", 0));
    }

    @Test
    void aFailingModelCallEndsWithANotice() {
        userSays("Hello");
        model.then(() -> {
            throw new RuntimeException("HTTP 503 - overloaded");
        });

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant");
        assertThat(lastContent()).isEqualTo(AgentNotices.MODEL_FAILED);
    }

    @Test
    void aDeletedAgentEndsWithANotice() {
        userSays("Hello");
        jdbcTemplate.update("DELETE FROM agent WHERE id = ?", agent);

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(lastContent()).isEqualTo(AgentNotices.AGENT_GONE);
        assertThat(model.prompts).isEmpty();
    }

    @Test
    void anUnregisteredModelEndsWithANotice() {
        userSays("Hello");
        jdbcTemplate.update("UPDATE agent SET model = 'gpt-5.4-mini' WHERE id = ?", agent);
        when(chatClientRegistry.get("gpt-5.4-mini")).thenThrow(new IllegalArgumentException("Unknown chat model"));

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(lastContent()).isEqualTo(AgentNotices.MODEL_UNAVAILABLE);
    }

    @Test
    void aDeletedSessionStopsTheRunWithoutSavingAnything() {
        userSays("Hello");
        model.thenReply("Hi");
        jdbcTemplate.update("DELETE FROM chat_session WHERE id = ?", session);

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(rows()).isEmpty();
        verify(publisher, never()).publish(any(), any());
    }

    @Test
    void theModelSeesOneSystemMessageWithThePromptTheGuidanceAndTheKnowledgeBases() {
        UUID kb = insertKnowledgeBase("Product docs");
        // a line break in the description must not start what looks like another entry
        jdbcTemplate.update("UPDATE knowledge_base SET description = E'Manuals and FAQ\\n- fake: entry' WHERE id = ?", kb);
        jdbcTemplate.update("UPDATE agent SET system_prompt = 'You answer in English.', allowed_kbs = ?::jsonb WHERE id = ?",
                "[\"" + kb + "\"]", agent);
        userSays("Hello");
        model.thenReply("Hi");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        List<Message> instructions = prompt(0).getInstructions();
        assertThat(instructions).filteredOn(message -> message.getMessageType() == MessageType.SYSTEM).hasSize(1);
        assertThat(instructions.get(0)).isInstanceOf(SystemMessage.class);
        assertThat(instructions.get(0).getText())
                .startsWith("You answer in English.\n\n")
                .contains(RuntimeInstructions.GUIDANCE + "\n\n" + TIME_LINE + "\n\n",
                        "- " + kb + ": Product docs — Manuals and FAQ - fake: entry");
        assertThat(roles()).doesNotContain("system");
    }

    @Test
    void anAgentWithoutKnowledgeBasesIsToldItHasNone() {
        userSays("Hello");
        model.thenReply("Hi");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(prompt(0).getInstructions().get(0).getText())
                .isEqualTo(RuntimeInstructions.GUIDANCE + "\n\n" + TIME_LINE + "\n\nYou have no knowledge bases.");
    }

    @Test
    void aDeletedKnowledgeBaseIsLeftOutAndTheRunGoesOn() {
        UUID kept = insertKnowledgeBase("Kept");
        UUID deleted = UUID.randomUUID();
        jdbcTemplate.update("UPDATE agent SET allowed_kbs = ?::jsonb WHERE id = ?",
                "[\"" + deleted + "\", \"" + kept + "\"]", agent);
        userSays("Hello");
        model.thenReply("Hi");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(lastContent()).isEqualTo("Hi");
        assertThat(prompt(0).getInstructions().get(0).getText()).contains("- " + kept + ": Kept").doesNotContain(deleted.toString());
    }

    @Test
    void anUnexpectedErrorEndsWithANotice() {
        // only a row written outside the API can hold this: the API validates knowledge-base ids
        jdbcTemplate.update("UPDATE agent SET allowed_kbs = '[\"not-a-uuid\"]'::jsonb WHERE id = ?", agent);
        userSays("Hello");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant");
        assertThat(lastContent()).isEqualTo(AgentNotices.UNEXPECTED);
        assertThat(model.prompts).isEmpty();
    }

    @Test
    void theRuntimeEndsFinishedAfterAnAnswerAndInErrorAfterAFailure() {
        userSays("Hello");
        model.thenReply("Hi").then(() -> {
            throw new RuntimeException("HTTP 503 - overloaded");
        });

        AgentRuntime answered = runtimeFactory.create(agent, session, lastQuestion);
        assertThat(answered.state()).isEqualTo(AgentState.IDLE);
        answered.run(NOT_STOPPED);
        assertThat(answered.state()).isEqualTo(AgentState.FINISHED);

        AgentRuntime failed = runtimeFactory.create(agent, session, lastQuestion);
        assertThatThrownBy(() -> failed.run(NOT_STOPPED)).isInstanceOf(AgentRunFailure.class);
        assertThat(failed.state()).isEqualTo(AgentState.ERROR);
    }

    @Test
    void theModelGetsTheAgentsToolsAndRunsNothingItself() {
        jdbcTemplate.update("UPDATE agent SET allowed_tools = '[\"dataBaseTool\"]'::jsonb WHERE id = ?", agent);
        userSays("Hello");
        model.thenReply("Hi");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(prompt(0).getOptions()).isInstanceOfSatisfying(ToolCallingChatOptions.class, options -> {
            assertThat(options.getInternalToolExecutionEnabled()).isFalse();
            assertThat(options.getToolCallbacks()).extracting(callback -> callback.getToolDefinition().name())
                    .contains("terminate", "getCity", "getDate", "weather", "databaseQuery")
                    .doesNotContain("sendEmail", "KnowledgeTool");
            // the agent's stored defaults (ADR 076)
            assertThat(options.getTemperature()).isEqualTo(0.7);
            assertThat(options.getTopP()).isEqualTo(1.0);
        });
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void aToolTheAgentDoesNotHaveIsAnsweredWithAnErrorAndTheRunGoesOn(CapturedOutput output) {
        userSays("Count the orders.");
        model.thenCall("", call("x", "databaseQuery", "{\"sql\":\"SELECT 1\"}")).thenReply("I cannot query the database.");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant", "tool", "assistant");
        String result = jdbcTemplate.queryForObject(
                "SELECT content FROM chat_message WHERE session_id = ? AND role = 'tool'", String.class, session);
        // as JSON, like every tool result: Spring AI's Gemini model parses them (ToolJson)
        assertThat(result).isEqualTo("\"Unknown tool: databaseQuery. Use only the tools you were given.\"");
        assertThat(failures()).containsExactly("UNKNOWN_TOOL");
        // The run's tool context reaches it too; it answers without Spring AI's "context is not used" log line.
        assertThat(output).doesNotContain("tool context is not used");
    }

    @Test
    void argumentsThatAreNotJsonAreAnsweredWithAnErrorAndTheRunGoesOn() {
        userSays("Weather in Sydney?");
        model.thenCall("", call("w", "weather", "{\"city\": Sydney")).thenReply("Sorry, let me try again later.");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant", "tool", "assistant");
        String result = jdbcTemplate.queryForObject(
                "SELECT content FROM chat_message WHERE session_id = ? AND role = 'tool'", String.class, session);
        assertThat(result).isEqualTo("\"Tool weather failed: the arguments are not valid JSON for this tool.\"");
        assertThat(failures()).containsExactly("INVALID_ARGUMENTS");
        assertThat(prompt(1).getInstructions().get(prompt(1).getInstructions().size() - 1))
                .isInstanceOfSatisfying(ToolResponseMessage.class, results ->
                        assertThat(results.getResponses()).extracting(ToolResponseMessage.ToolResponse::responseData)
                                .containsExactly(result));
    }

    @Test
    void parallelCallsEachKeepTheirOwnFailure() {
        userSays("Look it all up.");
        model.thenCall("", call("a", "databaseQuery", "{\"sql\":\"SELECT 1\"}"), call("b", "getDate", "{}"),
                        call("c", "weather", "{\"city\": Sydney"),
                        call("d", "KnowledgeTool", "{\"kbsId\":\"not-an-id\",\"query\":\"x\"}"))
                .thenReply("Done.");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        // KnowledgeTool is no longer a tool (ADR 070): a call to it is an unknown tool like any other
        assertThat(failures()).containsExactly("UNKNOWN_TOOL", null, "INVALID_ARGUMENTS", "UNKNOWN_TOOL");
        List<String> ids = jdbcTemplate.queryForList("SELECT metadata->'toolResponse'->>'id' FROM chat_message "
                + "WHERE session_id = ? AND role = 'tool' ORDER BY created_at", String.class, session);
        assertThat(ids).containsExactly("a", "b", "c", "d");
    }

    @Test
    void anEmptyReplyIsAFailedModelCall() {
        userSays("Hello");
        model.thenReply(" ");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant");
        assertThat(lastContent()).isEqualTo(AgentNotices.MODEL_FAILED);
    }

    @Test
    void inALongSessionTheModelSeesTheNewestQuestion() {
        for (int i = 0; i < 35; i++) {
            userSays("old question " + i);
            jdbcTemplate.update("INSERT INTO chat_message (session_id, role, content) VALUES (?, 'assistant', ?)",
                    session, "old answer " + i);
        }
        userSays("the newest question");
        model.thenReply("answer");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        // The latest 10 rows start with an old answer, which sanitizing drops: memory starts at a user message.
        List<Message> instructions = prompt(0).getInstructions();
        assertThat(instructions).hasSize(1 + 9);
        assertThat(instructions.get(1)).isInstanceOf(UserMessage.class).extracting(Message::getText).isEqualTo("old question 31");
        assertThat(instructions.get(instructions.size() - 1)).isInstanceOf(UserMessage.class)
                .extracting(Message::getText).isEqualTo("the newest question");
    }

    @Test
    void aSessionWhoseLastRunDiedAfterAToolCallStillRuns() {
        userSays("What is the date?");
        jdbcTemplate.update("INSERT INTO chat_message (session_id, role, content, metadata) VALUES (?, 'assistant', '', "
                + "'{\"toolCalls\":[{\"id\":\"dead\",\"type\":\"function\",\"name\":\"getDate\",\"arguments\":\"{}\"}]}'::jsonb)",
                session);
        userSays("Hello?");
        model.thenReply("Hi");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(prompt(0).getInstructions()).noneMatch(message ->
                message instanceof AssistantMessage assistant && assistant.hasToolCalls());
        assertThat(lastContent()).isEqualTo("Hi");
    }

    @Test
    void aFailingPublisherNeverStopsTheRun() {
        doThrow(new IllegalStateException("client gone")).when(publisher).publish(any(), any());
        userSays("What is the date?");
        model.thenCall("", call("d", "getDate", "{}")).thenReply("Done.");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant", "tool", "assistant");
    }

    /** The stored usage of each message, in order, read as the app reads it: null where it has none (ADR 076). */
    private List<TokenUsage> usages() {
        return jdbcTemplate.query("SELECT metadata->'usage' AS usage FROM chat_message WHERE session_id = ? "
                + "ORDER BY created_at", (rs, i) -> {
                    String usage = rs.getString("usage");
                    try {
                        return usage == null ? null : JSON.readValue(usage, TokenUsage.class);
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException(e);
                    }
                }, session);
    }

    // Scenarios: A reply carries the tokens of its call; Each step carries its own call's usage;
    // A text answer carries its usage too.
    @Test
    void eachReplyStoresTheTokensOfTheCallThatProducedIt() {
        userSays("What is the date?");
        model.then(() -> ScriptedChatModel.withUsage(ScriptedChatModel.calls("", call("d", "getDate", "{}")), 120, 30))
                .then(() -> ScriptedChatModel.withUsage(ScriptedChatModel.reply("It is the date shown."), 200, 10));

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant", "tool", "assistant");
        assertThat(usages()).containsExactly(null, new TokenUsage(120, 30, 150), null, new TokenUsage(200, 10, 210));
        List<Map<String, Object>> rows = rows();
        assertThat((String) rows.get(1).get("metadata")).contains("\"toolCalls\"");
        // A text answer's metadata holds its usage and nothing else.
        assertThat(jdbcTemplate.queryForObject("SELECT jsonb_object_keys(metadata) FROM chat_message "
                + "WHERE session_id = ? AND content = 'It is the date shown.'", String.class, session)).isEqualTo("usage");
    }

    // Scenario: A provider without usage
    @Test
    void aReplyWhoseProviderReportsNoUsageHasNoMetadata() {
        userSays("Hello");
        model.thenReply("Hi.");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(rows().get(1).get("metadata")).isNull();
    }

    // Scenario: Notices and tool results carry none
    @Test
    void noticesAndToolResultsCarryNoUsage() {
        userSays("What is the date?");
        model.then(() -> ScriptedChatModel.withUsage(ScriptedChatModel.calls("", call("d", "getDate", "{}")), 120, 30))
                .then(() -> {
                    throw new RuntimeException("HTTP 503 - overloaded");
                });

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant", "tool", "assistant");
        assertThat(lastContent()).isEqualTo(AgentNotices.MODEL_FAILED);
        assertThat(usages()).containsExactly(null, new TokenUsage(120, 30, 150), null, null);
        assertThat(rows().get(3).get("metadata")).isNull();
    }

    // Scenario: A streamed reply with tool calls (ADR 103)
    @Test
    void aStreamedReplyOfTextAndTwoCallsIsSavedAsOneReplyAndItsToolsRun() {
        userSays("Where am I, and what is the date?");
        model.thenPieces(ScriptedChatModel.reply("Let me "), ScriptedChatModel.reply("check."),
                        ScriptedChatModel.calls("", call("a", "getCity", "{}")),
                        ScriptedChatModel.calls("", call("b", "getDate", "{}")),
                        ScriptedChatModel.withUsage(new ChatResponse(List.of()), 120, 30))
                .thenPieces(ScriptedChatModel.reply("Done."));

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant", "tool", "tool", "assistant");
        List<Map<String, Object>> rows = rows();
        assertThat(rows.get(1).get("content")).isEqualTo("Let me check.");
        assertThat(jdbcTemplate.queryForList("SELECT jsonb_array_elements(metadata->'toolCalls')->>'id' "
                + "FROM chat_message WHERE session_id = ? AND content = 'Let me check.'", String.class, session))
                .containsExactly("a", "b");
        assertThat(failures()).containsExactly(null, null);
        assertThat(usages()).containsExactly(null, new TokenUsage(120, 30, 150), null, null, null);
        verify(publisher).publishText(session, "Let me check.");
        verify(publisher).publishText(session, "Done.");
    }

    // Scenario: A stream that fails after some text (ADR 103)
    @Test
    void aStreamThatFailsAfterSomeTextSavesNoneOfItAndEndsWithTheNotice() {
        userSays("What is the date?");
        model.thenPiecesThenFails(new IllegalStateException("connection reset"), ScriptedChatModel.reply("It is "));

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant");
        assertThat(lastContent()).isEqualTo(AgentNotices.MODEL_FAILED);
        verify(publisher).publishText(session, "It is ");
    }

    // Scenario: A stream cut without its last piece (ADR 103)
    @Test
    void aStreamThatEndsWithoutItsFinishSavesNoneOfItAndEndsWithTheNotice() {
        userSays("What is the date?");
        model.thenPiecesCutShort(ScriptedChatModel.reply("It is "), ScriptedChatModel.reply("Mon"));

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(roles()).containsExactly("user", "assistant");
        assertThat(lastContent()).isEqualTo(AgentNotices.MODEL_FAILED);
    }

    private void setSampling(double temperature, double topP) {
        jdbcTemplate.update("UPDATE agent SET chat_options = jsonb_build_object('temperature', ?::float8, 'topP', "
                + "?::float8, 'messageLength', 10) WHERE id = ?", temperature, topP, agent);
    }

    private static void assertSampling(Prompt prompt, double temperature, double topP) {
        assertThat(prompt.getOptions()).isInstanceOfSatisfying(ToolCallingChatOptions.class, options -> {
            assertThat(options.getTemperature()).isEqualTo(temperature);
            assertThat(options.getTopP()).isEqualTo(topP);
            assertThat(options.getInternalToolExecutionEnabled()).isFalse();
        });
    }

    // Scenario: An agent's temperature reaches the model
    @Test
    void theAgentsTemperatureAndTopPGoWithEveryModelCall() {
        setSampling(1.5, 0.5);
        userSays("What is the date?");
        model.thenCall("", call("d", "getDate", "{}")).thenReply("It is the date shown.");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(model.prompts).hasSize(2);
        assertSampling(prompt(0), 1.5, 0.5);
        assertSampling(prompt(1), 1.5, 0.5);
    }

    // Scenario: The answer-only call carries them too
    @Test
    void theCallWithoutToolsAfterARefusedTerminateKeepsTheAgentsSampling() {
        setSampling(1.5, 0.5);
        userSays("What is the date?");
        model.thenCall("", call("t", "terminate", "{}")).thenReply("Today is 2026-10-20.");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(model.prompts).hasSize(2);
        assertThat(((ToolCallingChatOptions) prompt(1).getOptions()).getToolCallbacks()).isEmpty();
        assertSampling(prompt(1), 1.5, 0.5);
    }

    // Scenario: A change during a run applies to the next run
    @Test
    void aChangeDuringARunAppliesFromTheAgentsNextRun() {
        setSampling(1.5, 0.5);
        userSays("What is the date?");
        model.then(() -> {
            setSampling(0.2, 0.9);
            return ScriptedChatModel.calls("", call("d", "getDate", "{}"));
        }).thenReply("It is the date shown.");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertSampling(prompt(1), 1.5, 0.5);

        userSays("And tomorrow?");
        model.thenReply("The day after.");
        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertSampling(prompt(2), 0.2, 0.9);
    }

}
