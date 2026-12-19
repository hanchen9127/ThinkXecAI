package com.thinkxecai.conditions;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.thinkxecai.agent.tool.RunClock;
import com.thinkxecai.common.LogText;
import com.thinkxecai.datatool.ConditionField;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The extraction call before an Agentic run (ADR 096 §2): the agent's model, with no tools, reads the user message the
 * run answers and returns the values it gives, by field, as one JSON object. The reply is checked by
 * {@link ConditionFields#check}; a failed call, or a reply that is not one JSON object, is empty. Nothing the user
 * wrote is logged.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ConditionExtractor {

    /** The extraction call's system message; public for the runtime's scripted tests. */
    public static final String INSTRUCTIONS = """
            You read one message a user wrote to a support agent and pick out the case conditions it gives: the \
            values of the fields listed below that the user states in this message. Reply with one JSON object and \
            nothing else. Use only the listed field names. Give a scope field or plain value as a string, and an id \
            kind as a list of strings. Leave out every field the message does not give; never guess, and never \
            repeat a current value the message does not state again. Write values as the user wrote them, except \
            that a field with allowed values takes the allowed value the user means, or is left out when none \
            fits, and a time is an ISO-8601 date or date-time, resolved against the current time given. Reply {} \
            when the message gives none.""";

    private static final Pattern FENCED = Pattern.compile("^```(?:json)?\\s*(.*?)\\s*```$", Pattern.DOTALL);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private final ObjectMapper objectMapper;

    /**
     * @param options the run's options for a call without tools
     * @return the checked values, or empty when the call failed or its reply was not one JSON object
     */
    public Optional<ConditionFields.Extracted> extract(ChatClient chatClient, ChatOptions options,
                                                       ConditionFields fields, CaseConditions current,
                                                       RunClock runClock, String message) {
        String reply;
        try {
            ChatResponse response = chatClient.prompt(new Prompt(List.of(new SystemMessage(INSTRUCTIONS),
                    new UserMessage(input(fields, current, runClock, message))), options)).call().chatResponse();
            reply = response == null || response.getResult() == null ? null
                    : response.getResult().getOutput().getText();
        } catch (RuntimeException e) {
            log.warn("Case-condition extraction call failed", e);
            return Optional.empty();
        }
        Optional<JsonNode> object = object(reply);
        if (object.isEmpty()) {
            log.warn("Case-condition extraction reply was not one JSON object");
            return Optional.empty();
        }
        ConditionFields.Extracted extracted = fields.check(object.get());
        if (!extracted.dropped().isEmpty()) {
            log.info("Case-condition values dropped for fields {}", LogText.safe(extracted.dropped()));
        }
        return Optional.of(extracted);
    }

    /** The JSON the model reads: the fields, the current conditions, the current time, and the message. */
    String input(ConditionFields fields, CaseConditions current, RunClock runClock, String message) {
        ObjectNode input = objectMapper.createObjectNode();
        ArrayNode list = input.putArray("fields");
        for (ConditionField field : fields.list()) {
            ObjectNode entry = list.addObject();
            entry.put("name", field.name());
            entry.put("kind", switch (field.kind()) {
                case SCOPE -> "scope field";
                case ID -> "id kind";
                case VALUE -> "plain value";
            });
            entry.put("description", field.description());
            if (!field.allowedValues().isEmpty()) {
                field.allowedValues().forEach(entry.putArray("allowedValues")::add);
            }
        }
        ObjectNode now = input.putObject("currentConditions");
        current.values().forEach(now::put);
        current.ids().forEach((kind, ids) -> ids.forEach(now.putArray(kind)::add));
        input.put("currentTime", runClock.time().format(TIME));
        input.put("message", message == null ? "" : message);
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(input);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Extraction input could not be written", e);
        }
    }

    /** One JSON object, also inside a Markdown code fence, which models add unasked. */
    private Optional<JsonNode> object(String reply) {
        if (reply == null) {
            return Optional.empty();
        }
        String text = reply.strip();
        Matcher fenced = FENCED.matcher(text);
        if (fenced.matches()) {
            text = fenced.group(1);
        }
        try {
            JsonNode node = objectMapper.readTree(text);
            return node != null && node.isObject() ? Optional.of(node) : Optional.empty();
        } catch (JsonProcessingException e) {
            return Optional.empty();
        }
    }

}
