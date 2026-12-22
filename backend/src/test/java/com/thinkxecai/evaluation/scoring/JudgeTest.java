package com.thinkxecai.evaluation.scoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.model.ChatModelNames;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The judge's calls on a scripted model, whose replies are written by hand for each call. */
class JudgeTest {

    private static final String STATEMENTS = JudgePrompts.STATEMENTS;
    private static final String CLAIMS = JudgePrompts.CLAIMS;
    private static final String FAITHFULNESS = JudgePrompts.FAITHFULNESS;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<String, Deque<String>> replies = new LinkedHashMap<>();
    private final List<Prompt> sent = new ArrayList<>();
    private Integer tokensPerCall;

    private static final Judge.Answer ANSWER = new Judge.Answer("Why did it fail?", "The answer.",
            List.of("Required one", "Required two"), List.of("Forbidden one"), List.of("Result one", "Result two"));

    // Scenario: An unknown judge stops startup
    @Test
    void aJudgeThatIsNoChatModelIsRefusedNamingTheSetting() {
        assertThatThrownBy(() -> new Judge(registry(), objectMapper, "gpt-unknown"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("thinkxecai.evaluation.judge-model")
                .hasMessageContaining("THINKXECAI_JUDGE_MODEL")
                .hasMessageContaining("gpt-unknown");
        assertThat(new Judge(registry(), objectMapper, ChatModelNames.QWEN_FLASH).model())
                .isEqualTo(ChatModelNames.QWEN_FLASH);
    }

    // Scenario: An unknown judge stops startup (the context does not start)
    @Test
    void theBackendDoesNotStartWithAnUnknownJudge() {
        new ApplicationContextRunner()
                .withBean(ChatClientRegistry.class, this::registry)
                .withBean(ObjectMapper.class, () -> objectMapper)
                .withUserConfiguration(Judge.class)
                .withPropertyValues("thinkxecai.evaluation.judge-model=gpt-unknown")
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .hasStackTraceContaining("thinkxecai.evaluation.judge-model (THINKXECAI_JUDGE_MODEL)"));
        new ApplicationContextRunner()
                .withBean(ChatClientRegistry.class, this::registry)
                .withBean(ObjectMapper.class, () -> objectMapper)
                .withUserConfiguration(Judge.class)
                .withPropertyValues("thinkxecai.evaluation.judge-model=" + ChatModelNames.GEMINI_FLASH)
                .run(context -> assertThat(context.getBean(Judge.class).model())
                        .isEqualTo(ChatModelNames.GEMINI_FLASH));
    }

    // Scenario: A case fails on one missing statement
    @Test
    void eachStatementHasItsVerdictAndReasonAndOneMissingFailsTheCase() {
        script(STATEMENTS, verdicts("R1", true, "R2", false, "F1", false));
        script(CLAIMS, "{\"claims\": []}");

        Judgement judgement = judge().judge(ANSWER);

        assertThat(judgement.required()).containsExactly(new Judgement.Verdict(true, "reason R1"),
                new Judgement.Verdict(false, "reason R2"));
        assertThat(judgement.forbidden()).containsExactly(new Judgement.Verdict(false, "reason F1"));
        assertThat(Judgement.passes(Judgement.holds(judgement.required()), Judgement.holds(judgement.forbidden())))
                .isFalse();
    }

    // Scenario: A forbidden statement fails the case
    @Test
    void aForbiddenStatementMadeFailsTheCase() {
        assertThat(Judgement.passes(List.of(true, true), List.of(true))).isFalse();
        assertThat(Judgement.passes(List.of(true, true), List.of(false))).isTrue();
    }

    @Test
    void aWaitingVerdictLeavesThePassUndecidedUnlessAnotherFailsIt() {
        assertThat(Judgement.passes(Arrays.asList(true, null), List.of(false))).isNull();
        assertThat(Judgement.passes(List.of(true), Arrays.asList((Boolean) null))).isNull();
        assertThat(Judgement.passes(Arrays.asList(false, null), List.of(false))).isFalse();
        assertThat(Judgement.passes(Arrays.asList(true, null), List.of(true))).isFalse();
    }

    // Scenario: Scores by hand
    @Test
    void faithfulnessAndRelevancyAreSharesOfTheClaims() {
        script(STATEMENTS, verdicts("R1", true, "R2", true, "F1", false));
        script(CLAIMS, claims(true, true, false, false));
        script(FAITHFULNESS, "{\"verdicts\": [{\"id\": \"C1\", \"supported\": true}, {\"id\": \"C2\", "
                + "\"supported\": true}, {\"id\": \"C3\", \"supported\": false}, {\"id\": \"C4\", "
                + "\"supported\": true}]}");

        Judgement judgement = judge().judge(ANSWER);

        assertThat(judgement.faithfulness()).isEqualTo(new Count(3, 4));
        assertThat(judgement.faithfulness().share()).isEqualTo(0.75);
        assertThat(judgement.relevancy().share()).isEqualTo(0.5);
        assertThat(judgement.claims()).extracting(Judgement.Claim::text)
                .containsExactly("claim 1", "claim 2", "claim 3", "claim 4");
        assertThat(judgement.calls()).isEqualTo(3);
        JsonNode input = input(2);
        assertThat(input.get("claims").get(3).get("id").asText()).isEqualTo("C4");
        assertThat(input.get("toolResults").get(1).asText()).isEqualTo("Result two");
    }

    // Scenario: Nothing was retrieved
    @Test
    void withoutToolResultsNoClaimIsSupportedAndTheJudgeIsNotAsked() {
        script(STATEMENTS, verdicts("R1", true, "R2", true, "F1", false));
        script(CLAIMS, claims(true, false));

        Judgement judgement = judge().judge(new Judge.Answer("Q", "A", ANSWER.required(), ANSWER.forbidden(),
                List.of()));

        assertThat(judgement.faithfulness()).isEqualTo(new Count(0, 2));
        assertThat(judgement.calls()).isEqualTo(2);
        assertThat(sent).noneMatch(prompt -> system(prompt).startsWith(FAITHFULNESS));
    }

    @Test
    void anAnswerWithoutClaimsHasNeitherScore() {
        script(STATEMENTS, verdicts("R1", true, "R2", true, "F1", false));
        script(CLAIMS, "{\"claims\": []}");

        Judgement judgement = judge().judge(ANSWER);

        assertThat(judgement.claims()).isEmpty();
        assertThat(judgement.faithfulness()).isNull();
        assertThat(judgement.relevancy()).isNull();
        assertThat(judgement.faithfulnessWaits()).isFalse();
        assertThat(judgement.calls()).isEqualTo(2);
    }

    // Scenario: The second reply is usable
    @Test
    void aReplyThatIsNotJsonIsAskedForOnceMore() {
        script(STATEMENTS, "I think R1 holds.", "```json\n" + verdicts("R1", true, "R2", true, "F1", false) + "\n```");
        script(CLAIMS, "{\"claims\": [{\"text\": \"c\"}]}", claims(true));
        script(FAITHFULNESS, "{\"verdicts\": []}", "{\"verdicts\": [{\"id\": \"C1\", \"supported\": true}]}");

        Judgement judgement = judge().judge(ANSWER);

        assertThat(judgement.required()).noneMatch(Judgement.Verdict::waits);
        assertThat(judgement.forbidden()).noneMatch(Judgement.Verdict::waits);
        assertThat(judgement.claims()).containsExactly(new Judgement.Claim("claim 1", true, true));
        assertThat(judgement.faithfulnessWaits()).isFalse();
        assertThat(judgement.calls()).isEqualTo(6);
        assertThat(system(sent.get(1))).isEqualTo(STATEMENTS + JudgePrompts.RETRY);
        assertThat(input(1).get("required")).hasSize(2);
    }

    // Scenario: Both replies are unusable
    @Test
    void whatBothRepliesLeaveUndecidedWaitsAndTheRestKeepsItsVerdict() {
        script(STATEMENTS, verdicts("R1", true, "F1", false), "{\"verdicts\": [{\"id\": \"R2\", \"verdict\": \"yes\","
                + " \"reason\": \"r\"}]}");
        script(CLAIMS, "not json", "{\"claims\": \"none\"}");

        Judgement judgement = judge().judge(ANSWER);

        assertThat(judgement.required()).containsExactly(new Judgement.Verdict(true, "reason R1"),
                Judgement.Verdict.WAITS);
        assertThat(judgement.forbidden()).containsExactly(new Judgement.Verdict(false, "reason F1"));
        // The retry asks only for what is undecided.
        JsonNode retry = input(1);
        assertThat(retry.get("required")).hasSize(1);
        assertThat(retry.at("/required/0/id").asText()).isEqualTo("R2");
        assertThat(retry.get("forbidden")).isEmpty();
        // Without claims, relevancy and faithfulness both wait, and the claims are not checked.
        assertThat(judgement.claims()).isNull();
        assertThat(judgement.faithfulnessWaits()).isTrue();
        assertThat(judgement.relevancy()).isNull();
        assertThat(judgement.faithfulness()).isNull();
        assertThat(judgement.calls()).isEqualTo(4);
    }

    @Test
    void verdictsOnThingsNotAskedAndVerdictsWithoutAReasonAreIgnored() {
        script(STATEMENTS, "{\"verdicts\": [{\"id\": \"R9\", \"verdict\": true, \"reason\": \"r\"}, {\"id\": \"R1\", "
                + "\"verdict\": true, \"reason\": \" \"}, {\"id\": \"R2\", \"verdict\": true, \"reason\": \"r2\"}, "
                + "{\"id\": \"F1\", \"verdict\": false, \"reason\": \"f\"}, {\"id\": \"R2\", \"verdict\": false, "
                + "\"reason\": \"later\"}]}", verdicts("R1", false, "R2", false));
        script(CLAIMS, "{\"claims\": []}");

        Judgement judgement = judge().judge(ANSWER);

        assertThat(judgement.required()).containsExactly(new Judgement.Verdict(false, "reason R1"),
                new Judgement.Verdict(true, "r2"));
        assertThat(judgement.forbidden()).containsExactly(new Judgement.Verdict(false, "f"));
    }

    @Test
    void aClaimCheckThatStaysIncompleteMakesTheFaithfulnessWait() {
        script(STATEMENTS, verdicts("R1", true, "R2", true, "F1", false));
        script(CLAIMS, claims(true, false));
        // C9 was not asked: it does not stand in for the missing C2.
        script(FAITHFULNESS, "{\"verdicts\": [{\"id\": \"C1\", \"supported\": true}, {\"id\": \"C9\", "
                        + "\"supported\": true}]}",
                "{\"verdicts\": [{\"id\": \"C1\", \"supported\": false}, {\"id\": \"C2\", \"supported\": null}]}");

        Judgement judgement = judge().judge(ANSWER);

        assertThat(judgement.faithfulnessWaits()).isTrue();
        assertThat(judgement.faithfulness()).isNull();
        assertThat(judgement.claims()).extracting(Judgement.Claim::supported).containsExactly(null, null);
        assertThat(judgement.relevancy()).isEqualTo(new Count(1, 2));
        assertThat(input(3).get("claims")).hasSize(1);
    }

    @Test
    void theCallsHaveTemperatureZeroNoToolsAndTheirInputAsJson() {
        script(STATEMENTS, verdicts("R1", true, "R2", true, "F1", false));
        script(CLAIMS, "{\"claims\": []}");

        judge().judge(ANSWER);

        Prompt first = sent.get(0);
        assertThat(first.getInstructions()).hasSize(2);
        assertThat(first.getInstructions().get(0)).isInstanceOf(SystemMessage.class);
        ToolCallingChatOptions options = (ToolCallingChatOptions) first.getOptions();
        assertThat(options.getTemperature()).isEqualTo(0.0);
        assertThat(options.getToolCallbacks()).isEmpty();
        assertThat(options.getInternalToolExecutionEnabled()).isFalse();
        JsonNode input = input(0);
        assertThat(input.get("question").asText()).isEqualTo("Why did it fail?");
        assertThat(input.get("answer").asText()).isEqualTo("The answer.");
        assertThat(input.at("/required/1/text").asText()).isEqualTo("Required two");
        assertThat(input.at("/forbidden/0/id").asText()).isEqualTo("F1");
        assertThat(input.has("toolResults")).isFalse();
        assertThat(input(1).has("toolResults")).isFalse();
    }

    @Test
    void tokensAreSummedOverTheCallsAndNullWhenNoneWasReported() {
        script(STATEMENTS, verdicts("R1", true, "R2", true, "F1", false));
        script(CLAIMS, "{\"claims\": []}");
        assertThat(judge().judge(ANSWER).tokens()).isNull();

        script(STATEMENTS, verdicts("R1", true, "R2", true, "F1", false));
        script(CLAIMS, "{\"claims\": []}");
        tokensPerCall = 150;
        assertThat(judge().judge(ANSWER).tokens()).isEqualTo(300);
    }

    @Test
    void aCallThatThrowsIsPassedOn() {
        replies.put(STATEMENTS, null);

        assertThatThrownBy(() -> judge().judge(ANSWER)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("provider down");
    }

    private Judge judge() {
        return new Judge(registry(), objectMapper, ChatModelNames.QWEN_FLASH);
    }

    private ChatClientRegistry registry() {
        ChatModel model = new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                sent.add(prompt);
                String system = system(prompt);
                String key = replies.keySet().stream().filter(system::startsWith).findFirst()
                        .orElseThrow(() -> new AssertionError("No reply scripted for " + system));
                Deque<String> queue = replies.get(key);
                if (queue == null) {
                    throw new IllegalStateException("provider down");
                }
                String reply = queue.isEmpty() ? "not scripted" : queue.poll();
                ChatResponseMetadata metadata = tokensPerCall == null ? ChatResponseMetadata.builder().build()
                        : ChatResponseMetadata.builder().usage(new DefaultUsage(tokensPerCall - 50, 50)).build();
                return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content(reply).build())),
                        metadata);
            }
        };
        ChatClient client = ChatClient.builder(model).build();
        return new ChatClientRegistry(Map.of(ChatModelNames.DEEPSEEK_CHAT, client, ChatModelNames.GEMINI_FLASH, client,
                ChatModelNames.QWEN_FLASH, client), "key");
    }

    private void script(String system, String... texts) {
        replies.put(system, new ArrayDeque<>(List.of(texts)));
    }

    private static String system(Prompt prompt) {
        return prompt.getInstructions().get(0).getText();
    }

    private JsonNode input(int call) {
        try {
            return objectMapper.readTree(sent.get(call).getInstructions().get(1).getText());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    /** Pairs of id and verdict, each with the reason "reason <id>". */
    private static String verdicts(Object... pairs) {
        StringBuilder json = new StringBuilder("{\"verdicts\": [");
        for (int i = 0; i < pairs.length; i += 2) {
            json.append(i == 0 ? "" : ", ").append("{\"id\": \"").append(pairs[i]).append("\", \"verdict\": ")
                    .append(pairs[i + 1]).append(", \"reason\": \"reason ").append(pairs[i]).append("\"}");
        }
        return json.append("]}").toString();
    }

    private static String claims(boolean... relevant) {
        StringBuilder json = new StringBuilder("{\"claims\": [");
        for (int i = 0; i < relevant.length; i++) {
            json.append(i == 0 ? "" : ", ").append("{\"text\": \"claim ").append(i + 1).append("\", \"relevant\": ")
                    .append(relevant[i]).append("}");
        }
        return json.append("]}").toString();
    }

}
