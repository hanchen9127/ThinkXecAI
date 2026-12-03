package com.thinkxecai.agent;

import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.agent.tool.RunClock;
import com.thinkxecai.rag.mode.RagContext;
import com.thinkxecai.rag.mode.RagMode;
import com.thinkxecai.rag.mode.RetrievalPlan;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static com.thinkxecai.agent.ScriptedChatModel.call;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * A run's tools get the run's clock, read once when the run starts (ADR 073). The real time here is a clock
 * that moves a minute every time it is read, so a second reading anywhere in the run would show. The probe
 * tool exists only in this test, offered by a test-only RAG mode the agent stores.
 */
class RunClockRunTest extends ServiceTestSupport {

    private static final Instant START = Instant.parse("2026-12-03T14:05:00Z");
    private static final AtomicReference<Instant> NOW = new AtomicReference<>(START);
    private static final List<RunClock> SEEN = new CopyOnWriteArrayList<>();

    /** Moves one minute on every reading. */
    private static final Clock TICKING = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return NOW.getAndUpdate(now -> now.plus(Duration.ofMinutes(1)));
        }
    };

    @TestBean
    private RunClockFactory runClockFactory;

    static RunClockFactory runClockFactory() {
        return new RunClockFactory("Australia/Sydney", TICKING);
    }

    @TestConfiguration
    static class ClockProbe {

        @Bean
        RagMode clockProbeMode() {
            return new RagMode() {
                @Override
                public String name() {
                    return "CLOCK_PROBE";
                }

                @Override
                public String label() {
                    return "Clock probe";
                }

                @Override
                public String description() {
                    return "Offers a tool that records the run's clock.";
                }

                @Override
                public int order() {
                    return 95;
                }

                @Override
                public Set<String> strategies() {
                    return Set.of();
                }

                @Override
                public Optional<RetrievalPlan> plan(RagContext context) {
                    return Optional.empty();
                }

                @Override
                public List<ToolCallback> retrievalTools(RagContext context) {
                    return List.of(probe());
                }

                @Override
                public String guidance(RagContext context) {
                    return "";
                }
            };
        }

        private static ToolCallback probe() {
            return new ToolCallback() {
                @Override
                public ToolDefinition getToolDefinition() {
                    return ToolDefinition.builder().name("probeClock").description("Records the run's clock.")
                            .inputSchema("{\"type\":\"object\",\"properties\":{}}").build();
                }

                @Override
                public String call(String toolInput) {
                    throw new IllegalStateException("called without a tool context");
                }

                @Override
                public String call(String toolInput, ToolContext toolContext) {
                    SEEN.add(RunClock.from(toolContext));
                    return "\"recorded\"";
                }
            };
        }

    }

    @Autowired
    private AgentRunner runner;

    @MockitoBean
    private ChatClientRegistry chatClientRegistry;

    @MockitoBean
    private GeneratedMessagePublisher publisher;

    // Scenario: Tools and the text share the run's time (the tools' part)
    @Test
    void everyToolCallOfARunSeesTheTimeTheRunStarted() {
        ScriptedChatModel model = new ScriptedChatModel()
                .thenCall("", call("a", "probeClock", "{}"))
                .thenCall("", call("b", "probeClock", "{}"))
                .thenReply("Done.");
        when(chatClientRegistry.get("deepseek-chat")).thenReturn(ChatClient.builder(model).build());
        UUID agent = insertAgent("Clocked");
        jdbcTemplate.update("UPDATE agent SET rag_mode = 'CLOCK_PROBE' WHERE id = ?", agent);
        UUID session = insertChatSession(agent, "chat");
        UUID question = jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) "
                + "VALUES (?, 'user', 'What time is it?') RETURNING id", UUID.class, session);
        SEEN.clear();
        Instant start = NOW.get();

        runner.run(agent, session, question, () -> false);

        assertThat(SEEN).hasSize(2);
        assertThat(SEEN).allSatisfy(runClock -> {
            assertThat(runClock.time().toInstant()).isEqualTo(start);
            assertThat(runClock.zone()).isEqualTo(ZoneId.of("Australia/Sydney"));
        });
        assertThat(NOW.get()).isEqualTo(start.plus(Duration.ofMinutes(1)));
    }

}
