package com.thinkxecai.evaluation.scoring;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.common.JsonReply;
import com.thinkxecai.model.ChatModelNames;
import com.thinkxecai.model.TokenUsage;
import jakarta.annotation.Nullable;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * The judge of stored answers (ADR 099): the chat model the setting names, called with temperature 0 and no tools.
 * Three calls per answer, each reply checked against what was asked: the statements; the answer's claims, each with
 * whether it is relevant; and the claims against the session's tool results, skipped when there are none. A reply
 * that cannot be used is asked for once more, with only what it left undecided; what the second leaves undecided
 * waits for the second judge. Verdicts on things not asked are ignored. A call that throws is passed on: an outage
 * ends the scoring and never fills the second judge's list.
 */
@Component
public class Judge {

    /** The setting, named when it is wrong. */
    public static final String SETTING = "thinkxecai.evaluation.judge-model";

    private static final ToolCallingChatOptions OPTIONS = ToolCallingChatOptions.builder()
            .internalToolExecutionEnabled(false)
            .temperature(0.0)
            .build();

    private final ChatClientRegistry chatClients;
    private final ObjectMapper objectMapper;
    private final String model;

    public Judge(ChatClientRegistry chatClients, ObjectMapper objectMapper, @Value("${" + SETTING + "}") String model) {
        if (!ChatModelNames.ALL.contains(model)) {
            throw new IllegalStateException(SETTING + " (THINKXECAI_JUDGE_MODEL) must be one of "
                    + String.join(", ", ChatModelNames.ALL) + ", not \"" + model + "\"");
        }
        this.chatClients = chatClients;
        this.objectMapper = objectMapper;
        this.model = model;
    }

    /** The chat model that judges; a run whose agent used it is not scored. */
    public String model() {
        return model;
    }

    /**
     * What one answer is judged on.
     *
     * @param required    the required statements, in their order
     * @param forbidden   the forbidden statements, in their order
     * @param toolResults what the session's tool calls returned, as the agent read it
     */
    public record Answer(String question, String answer, List<String> required, List<String> forbidden,
                         List<String> toolResults) {

        public Answer {
            required = List.copyOf(required);
            forbidden = List.copyOf(forbidden);
            toolResults = List.copyOf(toolResults);
        }

    }

    /** Judges one answer; a call that throws is passed on. */
    public Judgement judge(Answer answer) {
        Calls calls = new Calls(chatClients.get(model));

        Map<String, String> statements = new LinkedHashMap<>();
        for (int i = 0; i < answer.required().size(); i++) {
            statements.put("R" + (i + 1), answer.required().get(i));
        }
        for (int i = 0; i < answer.forbidden().size(); i++) {
            statements.put("F" + (i + 1), answer.forbidden().get(i));
        }
        Map<String, Judgement.Verdict> verdicts = statements.isEmpty() ? Map.of()
                : calls.byId(JudgePrompts.STATEMENTS, statements, asked -> {
                    ObjectNode input = objectMapper.createObjectNode();
                    input.put("question", answer.question());
                    input.put("answer", answer.answer());
                    ArrayNode required = input.putArray("required");
                    ArrayNode forbidden = input.putArray("forbidden");
                    asked.forEach((id, text) -> (id.startsWith("R") ? required : forbidden).addObject()
                            .put("id", id).put("text", text));
                    return input;
                }, Judge::statementVerdict);
        List<Judgement.Verdict> required = new ArrayList<>();
        for (int i = 0; i < answer.required().size(); i++) {
            required.add(verdicts.getOrDefault("R" + (i + 1), Judgement.Verdict.WAITS));
        }
        List<Judgement.Verdict> forbidden = new ArrayList<>();
        for (int i = 0; i < answer.forbidden().size(); i++) {
            forbidden.add(verdicts.getOrDefault("F" + (i + 1), Judgement.Verdict.WAITS));
        }

        ObjectNode claimsInput = objectMapper.createObjectNode();
        claimsInput.put("question", answer.question());
        claimsInput.put("answer", answer.answer());
        List<Judgement.Claim> claims = calls.whole(JudgePrompts.CLAIMS, claimsInput, Judge::claims).orElse(null);

        boolean faithfulnessWaits = claims == null;
        if (claims != null && !claims.isEmpty()) {
            if (answer.toolResults().isEmpty()) {
                claims = claims.stream().map(claim -> new Judgement.Claim(claim.text(), claim.relevant(), false))
                        .toList();
            } else {
                Map<String, String> texts = new LinkedHashMap<>();
                for (int i = 0; i < claims.size(); i++) {
                    texts.put("C" + (i + 1), claims.get(i).text());
                }
                Map<String, Boolean> supported = calls.byId(JudgePrompts.FAITHFULNESS, texts, asked -> {
                    ObjectNode input = objectMapper.createObjectNode();
                    ArrayNode list = input.putArray("claims");
                    asked.forEach((id, text) -> list.addObject().put("id", id).put("text", text));
                    answer.toolResults().forEach(input.putArray("toolResults")::add);
                    return input;
                }, Judge::supportVerdict);
                faithfulnessWaits = supported.size() < texts.size();
                List<Judgement.Claim> judged = new ArrayList<>();
                for (int i = 0; i < claims.size(); i++) {
                    Judgement.Claim claim = claims.get(i);
                    judged.add(new Judgement.Claim(claim.text(), claim.relevant(),
                            faithfulnessWaits ? null : supported.get("C" + (i + 1))));
                }
                claims = judged;
            }
        }
        return new Judgement(required, forbidden, claims, faithfulnessWaits, calls.made, calls.tokens);
    }

    /** A statement's verdict: a boolean {@code verdict} and a reason that is not blank; else none. */
    @Nullable
    private static Judgement.Verdict statementVerdict(JsonNode entry) {
        JsonNode verdict = entry.get("verdict");
        JsonNode reason = entry.get("reason");
        if (verdict == null || !verdict.isBoolean() || reason == null || !reason.isTextual()
                || reason.asText().isBlank()) {
            return null;
        }
        return new Judgement.Verdict(verdict.booleanValue(), reason.asText().strip());
    }

    /** A claim's verdict: a boolean {@code supported}; else none. */
    @Nullable
    private static Boolean supportVerdict(JsonNode entry) {
        JsonNode supported = entry.get("supported");
        return supported != null && supported.isBoolean() ? supported.booleanValue() : null;
    }

    /** The claims, each with a text that is not blank and a boolean {@code relevant}; else none at all. */
    private static Optional<List<Judgement.Claim>> claims(JsonNode reply) {
        JsonNode list = reply.get("claims");
        if (list == null || !list.isArray()) {
            return Optional.empty();
        }
        List<Judgement.Claim> claims = new ArrayList<>();
        for (JsonNode entry : list) {
            JsonNode text = entry.get("text");
            JsonNode relevant = entry.get("relevant");
            if (text == null || !text.isTextual() || text.asText().isBlank() || relevant == null
                    || !relevant.isBoolean()) {
                return Optional.empty();
            }
            claims.add(new Judgement.Claim(text.asText().strip(), relevant.booleanValue(), null));
        }
        return Optional.of(claims);
    }

    /** One answer's calls, counted with their tokens. */
    private final class Calls {

        private final ChatClient client;
        private int made;
        @Nullable
        private Integer tokens;

        private Calls(ChatClient client) {
            this.client = client;
        }

        /**
         * A call whose reply gives one verdict per id, asked once more for those it left undecided.
         *
         * @param input   the call's input for the ids asked
         * @param verdict an entry's verdict, or null when it gives none usable
         */
        private <V> Map<String, V> byId(String system, Map<String, String> asked,
                                        Function<Map<String, String>, ObjectNode> input,
                                        Function<JsonNode, V> verdict) {
            Map<String, V> found = new LinkedHashMap<>();
            Map<String, String> open = new LinkedHashMap<>(asked);
            for (int attempt = 0; attempt < 2 && !open.isEmpty(); attempt++) {
                Optional<JsonNode> reply = call(attempt == 0 ? system : system + JudgePrompts.RETRY,
                        input.apply(open));
                JsonNode list = reply.map(node -> node.get("verdicts")).orElse(null);
                if (list == null || !list.isArray()) {
                    continue;
                }
                for (JsonNode entry : list) {
                    String id = entry.path("id").asText();
                    if (open.containsKey(id) && !found.containsKey(id)) {
                        V value = verdict.apply(entry);
                        if (value != null) {
                            found.put(id, value);
                        }
                    }
                }
                open.keySet().removeAll(found.keySet());
            }
            return found;
        }

        /** A call whose reply is used whole or not at all, asked once more when it cannot be used. */
        private <V> Optional<V> whole(String system, ObjectNode input, Function<JsonNode, Optional<V>> read) {
            for (int attempt = 0; attempt < 2; attempt++) {
                Optional<V> value = call(attempt == 0 ? system : system + JudgePrompts.RETRY, input).flatMap(read);
                if (value.isPresent()) {
                    return value;
                }
            }
            return Optional.empty();
        }

        private Optional<JsonNode> call(String system, ObjectNode input) {
            String text;
            try {
                text = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(input);
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("The judge's input could not be written", e);
            }
            made++;
            ChatResponse response = client.prompt(new Prompt(List.of(new SystemMessage(system), new UserMessage(text)),
                    OPTIONS)).call().chatResponse();
            if (response == null) {
                return Optional.empty();
            }
            TokenUsage usage = TokenUsage.from(response.getMetadata().getUsage());
            if (usage != null) {
                tokens = (tokens == null ? 0 : tokens) + usage.totalTokens();
            }
            return response.getResult() == null ? Optional.empty()
                    : JsonReply.object(objectMapper, response.getResult().getOutput().getText());
        }

    }

}
