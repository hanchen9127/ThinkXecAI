package com.thinkxecai.agent;

import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.TokenUsage;
import com.thinkxecai.service.EmbeddingService;
import com.thinkxecai.service.RetrievalLogService;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Whole agent runs against the real DeepSeek and Qwen APIs (needs real {@code THINKXECAI_DEEPSEEK_API_KEY}
 * and {@code THINKXECAI_QWEN_API_KEY}; costs about 26 requests). Each run uses the fixed sample tools,
 * so the answers are checked only for their shape: tool calls with ids answered by tool rows, and a final
 * plain answer. The session that switches models checks that one model accepts a history the other wrote:
 * each model's tool-call ids and history are rebuilt from the database. The Naive runs also need Ollama with
 * bge-m3 (the question is embedded for the fixed retrieval). Gemini is no longer run here: its
 * free tier answered too slowly to test (ADR 050). Rows are logged, since only a real run shows how
 * each model splits the work.
 */
@Tag("external")
class AgentRunExternalTest extends ServiceTestSupport {

    /** A run nobody stops. */
    private static final BooleanSupplier NOT_STOPPED = () -> false;

    private static final Logger log = LoggerFactory.getLogger(AgentRunExternalTest.class);
    private static final Set<String> NOTICES = Set.of(AgentNotices.MODEL_FAILED, AgentNotices.AGENT_GONE,
            AgentNotices.MODEL_UNAVAILABLE, AgentNotices.BUSY, AgentNotices.UNEXPECTED, AgentNotices.MAX_STEPS,
            AgentNotices.KNOWLEDGE_UNAVAILABLE);

    @Autowired
    private AgentRunner runner;

    @Autowired
    private EmbeddingService embeddingService;

    @Autowired
    private ChunkMapper chunkMapper;

    @Autowired
    private RetrievalLogService retrievalLog;

    @Autowired
    private ChatClientRegistry chatClientRegistry;

    private static final String TRIP_QUESTION =
            "A train leaves at 9:40 and arrives at 13:05. How long is the trip? Answer in one short sentence.";

    /**
     * Naive (ADR 069, 070): the section attached to the question is a fact the model cannot know, and the
     * session's history holds a version 1 KnowledgeTool call and result, which no run offers any more. The
     * retrieval is logged once, for the answered question, with the section and its dense rank (ADR 074).
     */
    @ParameterizedTest
    @ValueSource(strings = {"deepseek-flash", "qwen3.8-flash"})
    void aNaiveAgentAnswersFromTheAttachedSectionAfterAVersion1History(String model) {
        UUID agent = agentOn(model);
        UUID kb = insertKnowledgeBase("Ops notes");
        UUID doc = insertDocument(kb, "staging.md");
        String title = "Staging server port";
        chunkMapper.insert(ChunkEntity.builder().kbId(kb).docId(doc).title(title)
                .content("The staging server listens on port 7341.")
                .embedding(embeddingService.embed(List.of(title)).get(0)).build());
        jdbcTemplate.update("UPDATE agent SET allowed_kbs = ?::jsonb WHERE id = ?", "[\"" + kb + "\"]", agent);
        UUID session = insertChatSession(agent, "external");
        say(session, "What do the ops notes say about backups?");
        jdbcTemplate.update("INSERT INTO chat_message (session_id, role, content, metadata) VALUES (?, 'assistant', '', "
                + "?::jsonb)", session, "{\"toolCalls\":[{\"id\":\"v1\",\"type\":\"function\",\"name\":\"KnowledgeTool\","
                + "\"arguments\":\"{\\\"kbsId\\\":\\\"" + kb + "\\\",\\\"query\\\":\\\"backups\\\"}\"}]}");
        jdbcTemplate.update("INSERT INTO chat_message (session_id, role, content, metadata) VALUES (?, 'tool', ?, ?::jsonb)",
                session, "\"No matching content found.\"", "{\"toolResponse\":{\"id\":\"v1\",\"name\":\"KnowledgeTool\","
                        + "\"responseData\":\"\\\"No matching content found.\\\"\"}}");
        jdbcTemplate.update("INSERT INTO chat_message (session_id, role, content) VALUES (?, 'assistant', ?)",
                session, "The notes say nothing about backups.");

        UUID question = say(session, "Which port does the staging server listen on?");
        runner.run(agent, session, question, NOT_STOPPED);

        List<Map<String, Object>> rows = rows(session);
        log("naive " + model, rows);
        assertToolRowsAnswerEarlierCalls(rows);
        assertEndsWithAnAnswer(rows);
        assertThat(rows).filteredOn(row -> "assistant".equals(row.get("role")))
                .extracting(row -> (String) row.get("content")).last().asString().contains("7341");
        assertThat(retrievalLog.listBySession(session)).singleElement().satisfies(entry -> {
            log.info("naive {} retrieval log: {} sections in {} ms", model, entry.chunks().size(), entry.durationMs());
            assertThat(entry.triggerMessageId()).isEqualTo(question);
            assertThat(entry.kind()).isEqualTo(RetrievalLogEntry.Kind.RETRIEVAL);
            assertThat(entry.mode()).isEqualTo("NAIVE");
            assertThat(entry.query()).isEqualTo("Which port does the staging server listen on?");
            assertThat(entry.chunks()).first().satisfies(chunk -> {
                assertThat(chunk.title()).isEqualTo(title);
                assertThat(chunk.content()).contains("7341");
                assertThat(chunk.provenance().denseRank()).isEqualTo(1);
            });
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"deepseek-flash", "qwen3.8-flash"})
    void aMultiStepToolRunEndsWithAnAnswer(String model) {
        UUID agent = agentOn(model);
        UUID session = insertChatSession(agent, "external");

        UUID question = say(session, "What is the weather in my city today? Find my city and today's date with the tools, "
                + "then get the weather and tell me.");
        runner.run(agent, session, question, NOT_STOPPED);

        List<Map<String, Object>> rows = rows(session);
        log(model, rows);
        assertToolRowsAnswerEarlierCalls(rows);
        assertThat(toolNames(rows)).contains("getCity", "getDate", "weather");
        assertEndsWithAnAnswer(rows);
    }

    @Test
    void oneSessionCanSwitchModelsBetweenRuns() {
        UUID agent = agentOn("qwen3.8-flash");
        UUID session = insertChatSession(agent, "external");

        runner.run(agent, session, say(session, "What is today's date? Use the getDate tool."), NOT_STOPPED);
        useModel(agent, "deepseek-flash");
        runner.run(agent, session, say(session, "Which city do I have? Use the getCity tool."), NOT_STOPPED);
        useModel(agent, "qwen3.8-flash");
        runner.run(agent, session, say(session, "What is the weather there on that date? Use the weather tool."), NOT_STOPPED);

        List<Map<String, Object>> rows = rows(session);
        log("qwen → deepseek → qwen", rows);
        assertToolRowsAnswerEarlierCalls(rows);
        assertThat(toolNames(rows)).contains("getDate", "getCity", "weather");
        assertThat(rows).extracting(row -> row.get("role")).filteredOn("user"::equals).hasSize(3);
        // each run ended with a plain answer: the row before each later question, and the last row
        for (int i = 1; i < rows.size(); i++) {
            if ("user".equals(rows.get(i).get("role"))) {
                assertEndsWithAnAnswer(rows.subList(0, i));
            }
        }
        assertEndsWithAnAnswer(rows);
    }

    @Test
    void aQueuedRunReadsThePreviousRunsToolCalls() {
        // ADR 042: a message sent during a run is stored before that run's rows; the queued run gets it last
        // (ADR 046), after the previous run's calls, rebuilt from the stored rows
        UUID agent = agentOn("qwen3.8-flash");
        UUID session = insertChatSession(agent, "external");

        UUID first = say(session, "What is today's date? Use the getDate tool.");
        UUID second = say(session, "And which city do I have? Use the getCity tool.");
        runner.run(agent, session, first, NOT_STOPPED);
        int firstRun = rows(session).size();
        runner.run(agent, session, second, NOT_STOPPED);

        List<Map<String, Object>> rows = rows(session);
        log("queued qwen", rows);
        assertToolRowsAnswerEarlierCalls(rows);
        assertEndsWithAnAnswer(rows.subList(0, firstRun));
        assertThat(rows).hasSizeGreaterThan(firstRun);
        assertEndsWithAnAnswer(rows);
    }

    /**
     * ADR 076: each model accepts both ends of the narrowed ranges (Qwen refuses temperature 2, DeepSeek top P 0),
     * and each saved reply carries its call's usage, with the total the sum of the two parts.
     */
    @ParameterizedTest
    @CsvSource({"deepseek-flash, 0, 1", "deepseek-flash, 1.9, 0.05", "qwen3.8-flash, 0, 1", "qwen3.8-flash, 1.9, 0.05"})
    void aRunAtEitherEndOfTheRangesAnswersAndStoresItsUsage(String model, double temperature, double topP) {
        UUID agent = agentOn(model);
        jdbcTemplate.update("UPDATE agent SET chat_options = jsonb_build_object('temperature', ?::float8, 'topP', "
                + "?::float8, 'messageLength', 10) WHERE id = ?", temperature, topP, agent);
        UUID session = insertChatSession(agent, "external");

        runner.run(agent, session, say(session, TRIP_QUESTION), NOT_STOPPED);

        List<Map<String, Object>> rows = rows(session);
        log(model + " at " + temperature + "/" + topP, rows);
        assertEndsWithAnAnswer(rows);
        List<Map<String, Object>> usages = jdbcTemplate.queryForList("SELECT (metadata->'usage'->>'promptTokens')::int "
                + "AS prompt, (metadata->'usage'->>'completionTokens')::int AS completion, "
                + "(metadata->'usage'->>'totalTokens')::int AS total FROM chat_message "
                + "WHERE session_id = ? AND role = 'assistant' ORDER BY created_at", session);
        assertThat(usages).isNotEmpty().allSatisfy(usage -> {
            assertThat((Integer) usage.get("prompt")).isPositive();
            assertThat((Integer) usage.get("completion")).isPositive();
            assertThat((Integer) usage.get("total"))
                    .isEqualTo((Integer) usage.get("prompt") + (Integer) usage.get("completion"));
        });
    }

    /**
     * ADR 076: Qwen thinks by default, reports its reasoning tokens beside the completion, and counts them inside
     * it, so the stored totals include the thinking (checked 2026-12-05: a one-sentence answer cost 13 completion
     * tokens without thinking, 106 with 90 reasoning tokens).
     */
    @Test
    void qwensCompletionTokensIncludeItsReasoning() {
        ChatResponse response = chatClientRegistry.get("qwen3.8-flash").prompt(TRIP_QUESTION).call().chatResponse();

        TokenUsage usage = TokenUsage.from(response.getMetadata().getUsage());
        OpenAiApi.Usage nativeUsage = (OpenAiApi.Usage) response.getMetadata().getUsage().getNativeUsage();
        int reasoning = nativeUsage.completionTokenDetails().reasoningTokens();
        log.info("qwen usage {} with {} reasoning tokens; answer: {}", usage, reasoning,
                response.getResult().getOutput().getText());
        assertThat(reasoning).isPositive();
        // Inside: the completion is the reasoning plus the visible answer, whose part is at least one token and at
        // most one per character. Were the reasoning outside, the completion would be the one-sentence answer
        // alone, which is shorter than the reasoning, so nothing positive would be left once it is taken off.
        int answerTokens = usage.completionTokens() - reasoning;
        assertThat(answerTokens).isPositive()
                .isLessThanOrEqualTo(response.getResult().getOutput().getText().length());
        assertThat(usage.totalTokens()).isEqualTo(usage.promptTokens() + usage.completionTokens());
    }

    private UUID agentOn(String model) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO agent (name, model) VALUES ('external', ?) RETURNING id", UUID.class, model);
    }

    private void useModel(UUID agent, String model) {
        jdbcTemplate.update("UPDATE agent SET model = ? WHERE id = ?", model, agent);
    }

    private UUID say(UUID session, String text) {
        return jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) VALUES (?, 'user', ?) "
                + "RETURNING id", UUID.class, session, text);
    }

    private List<Map<String, Object>> rows(UUID session) {
        return jdbcTemplate.queryForList("SELECT role, content, metadata::text AS metadata, "
                + "metadata->'toolResponse'->>'id' AS response_id, metadata->'toolResponse'->>'name' AS response_name, "
                + "(SELECT string_agg(c->>'id', ' ') FROM jsonb_array_elements(COALESCE(metadata->'toolCalls', '[]')) c) AS call_ids "
                + "FROM chat_message WHERE session_id = ? ORDER BY created_at", session);
    }

    private static void log(String label, List<Map<String, Object>> rows) {
        rows.forEach(row -> log.info("{} | {}: {} | {}", label, row.get("role"), row.get("content"), row.get("metadata")));
    }

    /** Every tool row answers a call, by id, of the assistant row it follows; every id is set. */
    private static void assertToolRowsAnswerEarlierCalls(List<Map<String, Object>> rows) {
        Set<String> openCalls = new HashSet<>();
        for (Map<String, Object> row : rows) {
            if ("assistant".equals(row.get("role"))) {
                openCalls.clear();
                String ids = (String) row.get("call_ids");
                for (String id : ids == null ? new String[0] : ids.split(" ")) {
                    if (!id.isBlank()) {
                        openCalls.add(id);
                    }
                }
            } else if ("tool".equals(row.get("role"))) {
                assertThat((String) row.get("response_id")).isNotBlank().isIn(openCalls);
                openCalls.remove(row.get("response_id"));
            } else {
                openCalls.clear();
            }
        }
    }

    private static Set<Object> toolNames(List<Map<String, Object>> rows) {
        Set<Object> names = new HashSet<>();
        rows.stream().filter(row -> "tool".equals(row.get("role"))).forEach(row -> names.add(row.get("response_name")));
        return names;
    }

    /**
     * The run ended with text for the user: the last assistant row has some. Results may follow it only if it
     * called {@code terminate} (with other tools in the same message, their results come first).
     */
    private static void assertEndsWithAnAnswer(List<Map<String, Object>> rows) {
        int last = rows.size() - 1;
        boolean terminated = false;
        while (last >= 0 && "tool".equals(rows.get(last).get("role"))) {
            terminated |= "terminate".equals(rows.get(last).get("response_name"));
            last--;
        }
        assertThat(terminated || last == rows.size() - 1).as("results after the answer only with terminate").isTrue();
        assertThat(last).isNotNegative();
        assertThat(rows.get(last).get("role")).isEqualTo("assistant");
        assertThat((String) rows.get(last).get("content")).isNotBlank().isNotIn(NOTICES);
    }

}
