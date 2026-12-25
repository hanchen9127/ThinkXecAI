package com.thinkxecai.agent;

import com.thinkxecai.agent.memory.MemoryMessages;
import com.thinkxecai.agent.tool.TerminateTool;
import com.thinkxecai.datatool.DataToolLog;
import com.thinkxecai.rag.tool.KnowledgeToolLog;
import com.thinkxecai.model.ChatRunOutcome;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.TokenUsage;
import com.thinkxecai.model.ToolFailureKind;
import com.thinkxecai.model.dto.ChatMessageDTO;
import com.thinkxecai.model.dto.RunCheckpoint;
import com.thinkxecai.model.vo.ChatMessageVO;
import com.thinkxecai.rag.mode.RetrievedContext;
import com.thinkxecai.service.GeneratedMessageService;
import com.thinkxecai.service.RetrievalLogService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * One agent run: the Think-Execute loop over one session's memory. Think: call the model with the
 * memory and save its reply. Execute: run the tools it asked for and save their results. It ends when
 * a reply asks for no tool, when {@code terminate} was called, after {@link AgentLimits#MAX_STEPS}
 * steps, or when a stop was requested (checked before each Think and each Execute, so a model call or
 * tool already running finishes first; ADR 060). Spring AI never runs tools itself here (ADR 040): the loop does, so every step is saved.
 * Before the loop, the run makes its RAG mode's fixed retrieval, if any, records it in the retrieval log, and
 * attaches the sections to its in-memory copy of the question (ADR 069, 070, 074); that is not a step.
 * <p>
 * Each saved message is handed to the {@link GeneratedMessagePublisher}; whatever delivery does, the
 * run goes on (ISSUE-007). A chat run's model calls stream ({@link StreamedCall}, ADR 103), publishing the text so
 * far as it is written; an evaluation run's are plain calls. Built by {@link AgentRuntimeFactory}, run once by {@link AgentRunner}.
 */
@Slf4j
public class AgentRuntime {

    /** How a run that did not fail ended. */
    public enum Outcome { ANSWERED, TERMINATED, MAX_STEPS, MODEL_CALLS, STOPPED, ASKED_USER }

    /** How an Execute step ended: the run goes on, {@code terminate} ended it, or {@code ask_user} did (ADR 096). */
    private enum StepEnd { GO_ON, TERMINATED, ASKED_USER }

    private final UUID agentId;
    private final UUID sessionId;
    private final ChatClient chatClient;
    private final ChatMemory memory;
    private final ToolCallingChatOptions options;
    /**
     * No tools, the same sampling options: the models then answer a history with tool calls in text (checked
     * against the real APIs). Used after {@code terminate} without text.
     */
    private final ToolCallingChatOptions answerOnlyOptions;
    private final ToolCallingManager toolCallingManager;
    private final ToolOutcomes outcomes;
    private final GeneratedMessageService generatedMessageService;
    private final GeneratedMessagePublisher publisher;
    private AgentState state = AgentState.IDLE;
    /** Set when {@code terminate} came without text: the next call offers no tools, so its reply is text (ADR 045). */
    private boolean answerOnly;
    /** The mode's retrieval before the first Think; null when the mode plans none. */
    private final FixedRetrieval fixedRetrieval;
    private final RetrievalLogService retrievalLog;
    /** The agent's RAG mode, written on the run's data-tool log rows. */
    private final String mode;
    /** The mode's model-call and tool-call limits (ADR 095); null for a mode with only the step cap. */
    private final RunBudget budget;
    /** The run's {@code ask_user} (ADR 096 §7); null for a mode that does not offer it. */
    private final AskUserTool askUser;
    /** The user message a chat run answers, whose stored run each save updates (ADR 102); null for an evaluation. */
    private final UUID runMessageId;
    /** A chat run's streamed calls; null for an evaluation run, whose calls are plain (ADR 103). */
    private final StreamedCall streamed;
    /** The step under way, saved with each of its messages. */
    private int step;
    /** Whether the last Think was made without tools, which a reply asked again can change (ADR 106). */
    private boolean lastCallWithdrawn;

    AgentRuntime(UUID agentId, UUID sessionId, ChatClient chatClient, ChatMemory memory,
                 ToolCallingChatOptions options, ToolCallingChatOptions answerOnlyOptions,
                 ToolCallingManager toolCallingManager, ToolOutcomes outcomes,
                 GeneratedMessageService generatedMessageService, GeneratedMessagePublisher publisher,
                 FixedRetrieval fixedRetrieval, RetrievalLogService retrievalLog, String mode, RunBudget budget,
                 AskUserTool askUser, UUID runMessageId, StreamedCall streamed) {
        this.agentId = agentId;
        this.sessionId = sessionId;
        this.chatClient = chatClient;
        this.memory = memory;
        this.options = options;
        this.answerOnlyOptions = answerOnlyOptions;
        this.toolCallingManager = toolCallingManager;
        this.outcomes = outcomes;
        this.generatedMessageService = generatedMessageService;
        this.publisher = publisher;
        this.fixedRetrieval = fixedRetrieval;
        this.retrievalLog = retrievalLog;
        this.mode = mode;
        this.budget = budget;
        this.askUser = askUser;
        this.runMessageId = runMessageId;
        this.streamed = streamed;
    }

    /** The run's model-call limit; only for a mode with limits. */
    int maxModelCalls() {
        return budget.maxModelCalls();
    }

    public AgentState state() {
        return state;
    }

    /**
     * @param stopRequested asked before each Think and each Execute; true ends the run with {@code STOPPED}
     * @throws AgentRunFailure if the model call fails; any other exception is unexpected. The state is
     *                         {@code ERROR} afterwards.
     */
    public Outcome run(BooleanSupplier stopRequested) {
        if (state != AgentState.IDLE) {
            throw new IllegalStateException("An agent runtime runs once");
        }
        try {
            if (fixedRetrieval != null) {
                // A queued run that was stopped makes no retrieval; a stop during it is seen before the first Think.
                if (stopRequested.getAsBoolean()) {
                    return stopped(1);
                }
                attachRetrievedContext();
            }
            for (step = 1; step <= AgentLimits.MAX_STEPS; step++) {
                if (stopRequested.getAsBoolean()) {
                    return stopped(step);
                }
                moveTo(AgentState.THINKING, step);
                AssistantMessage reply = think(budget != null && budget.toolsWithdrawn());
                // A chat reply asked again may have become the call made without tools (ADR 106).
                boolean withdrawn = lastCallWithdrawn;
                if (!reply.hasToolCalls()) {
                    moveTo(AgentState.FINISHED, step);
                    return Outcome.ANSWERED;
                }
                // A call made without tools that still asks for them runs none (ADR 095).
                if (withdrawn) {
                    if (budget.modelCallsUsedUp()) {
                        moveTo(AgentState.FINISHED, step);
                        return Outcome.MODEL_CALLS;
                    }
                    continue;
                }
                // The saved reply keeps its calls; the next run's memory sanitizing drops calls without results.
                if (stopRequested.getAsBoolean()) {
                    return stopped(step);
                }
                moveTo(AgentState.EXECUTING, step);
                StepEnd end = execute(reply);
                if (end != StepEnd.GO_ON) {
                    moveTo(AgentState.FINISHED, step);
                    return end == StepEnd.TERMINATED ? Outcome.TERMINATED : Outcome.ASKED_USER;
                }
            }
            moveTo(AgentState.FINISHED, AgentLimits.MAX_STEPS);
            return Outcome.MAX_STEPS;
        } catch (RuntimeException e) {
            state = AgentState.ERROR;
            throw e;
        }
    }

    private Outcome stopped(int step) {
        log.info("Agent {} in session {} stopped before step {} went on", agentId, sessionId, step);
        moveTo(AgentState.FINISHED, step);
        return Outcome.STOPPED;
    }

    /**
     * Retrieves with the question this run answers, the last user message in memory (ADR 046 puts it last),
     * and replaces that message in memory by a copy with the sections attached; the stored row is not
     * touched. A failure ends the run with its notice: no other results replace it (ADR 070). That includes
     * results the block cannot be built from or logged (none at all, a section without content or provenance): a
     * strategy is plugged
     * in without runtime changes, so its mistakes are retrieval failures, not unexpected errors.
     * <p>
     * A retrieval that returned is logged, naming the message the sections are attached to (ADR 074). The write
     * is outside the retrieval's failure path: a deleted session ends the run quietly
     * ({@link com.thinkxecai.exception.ChatSessionGoneException}), any other write failure as unexpected.
     */
    private void attachRetrievedContext() {
        List<Message> messages = new ArrayList<>(conversation());
        int last = messages.size() - 1;
        while (last >= 0 && !(messages.get(last) instanceof UserMessage)) {
            last--;
        }
        if (last < 0) {
            return;
        }
        UserMessage question = (UserMessage) messages.get(last);
        // Never null for a stored question; without one the row's NOT NULL column fails as unexpected.
        UUID questionId = MemoryMessages.messageId(question);
        FixedRetrieval.Result result;
        String withContext;
        try {
            result = fixedRetrieval.retrieve(question.getText());
            withContext = RetrievedContext.attach(question.getText(), result.chunks());
        } catch (RuntimeException e) {
            throw new AgentRunFailure(AgentNotices.KNOWLEDGE_UNAVAILABLE, "Fixed retrieval failed", e);
        }
        retrievalLog.record(fixedRetrieval.logEntry(sessionId, questionId, question.getText(), result));
        log.debug("Agent {} in session {}: {} sections attached to the question", agentId, sessionId,
                result.chunks().size());
        messages.set(last, question.mutate().text(withContext).build());
        memory.clear(conversationId());
        memory.add(conversationId(), messages);
    }

    /**
     * Calls the model and saves its reply, with every tool call given an id first. With {@code withdrawn} the call
     * offers no tools and its system message ends with {@link RunBudget#ANSWER_NOW} (ADR 095); a reply that still
     * asks for tools is saved as it came, but remembered without its calls, which no result will answer.
     */
    private AssistantMessage think(boolean withdrawn) {
        Prompt prompt = prompt(withdrawn);
        ChatResponse response = ask(prompt);
        // A chat reply that wrote its tool calls as text is asked once more, then fails the run (ADR 106). The second
        // ask is a model call like any other: none past the limit, and the last one is made without tools.
        if (streamed != null && streamed.writesToolCallsAsText(response.getResult().getOutput())) {
            if (budget != null && budget.modelCallsUsedUp()) {
                throw new AgentRunFailure(AgentNotices.MODEL_FAILED,
                        "Model wrote tool calls as text with no model calls left", null);
            }
            log.warn("Agent {} in session {}: the reply wrote tool calls as text; asking again", agentId, sessionId);
            if (!withdrawn && budget != null && budget.toolsWithdrawn()) {
                withdrawn = true;
                prompt = prompt(true);
            }
            response = ask(prompt);
            if (streamed.writesToolCallsAsText(response.getResult().getOutput())) {
                throw new AgentRunFailure(AgentNotices.MODEL_FAILED, "Model wrote tool calls as text twice", null);
            }
        }
        lastCallWithdrawn = withdrawn;
        AssistantMessage output = response.getResult().getOutput();
        AssistantMessage reply = ToolCallIds.fill(output);
        // A reply without tool calls is the answer, so its save ends the run (ADR 102).
        save(List.of(GeneratedMessages.assistant(reply, TokenUsage.from(response.getMetadata().getUsage()))),
                reply.hasToolCalls() ? null : ChatRunOutcome.ANSWERED);
        if (!withdrawn || !reply.hasToolCalls()) {
            memory.add(conversationId(), reply);
        } else if (reply.getText() != null && !reply.getText().isBlank()) {
            memory.add(conversationId(), AssistantMessage.builder().content(reply.getText()).build());
        }
        return reply;
    }

    private Prompt prompt(boolean withdrawn) {
        return withdrawn
                ? new Prompt(withAnswerNow(conversation()), answerOnlyOptions)
                : new Prompt(conversation(), answerOnly ? answerOnlyOptions : options);
    }

    /** One model call, counted against the budget; a failed call, no reply or an empty reply fails the run. */
    private ChatResponse ask(Prompt prompt) {
        if (budget != null) {
            budget.modelCallMade();
        }
        ChatResponse response;
        try {
            response = streamed == null ? chatClient.prompt(prompt).call().chatResponse() : streamed.call(prompt);
        } catch (RuntimeException e) {
            throw new AgentRunFailure(AgentNotices.MODEL_FAILED, "Model call failed", e);
        }
        if (response == null || response.getResult() == null) {
            throw new AgentRunFailure(AgentNotices.MODEL_FAILED, "Model returned no reply", null);
        }
        AssistantMessage output = response.getResult().getOutput();
        // Saved, an empty reply would answer nothing and become a message Gemini refuses (no parts).
        if (!output.hasToolCalls() && (output.getText() == null || output.getText().isBlank())) {
            throw new AgentRunFailure(AgentNotices.MODEL_FAILED, "Model returned an empty reply", null);
        }
        return response;
    }

    /** The messages with the system message's text ending in {@link RunBudget#ANSWER_NOW}; memory is unchanged. */
    private static List<Message> withAnswerNow(List<Message> messages) {
        List<Message> copy = new ArrayList<>(messages);
        for (int i = 0; i < copy.size(); i++) {
            if (copy.get(i) instanceof SystemMessage system) {
                copy.set(i, new SystemMessage(system.getText() + "\n\n" + RunBudget.ANSWER_NOW));
                return copy;
            }
        }
        copy.add(0, new SystemMessage(RunBudget.ANSWER_NOW));
        return copy;
    }

    /**
     * Runs the reply's tool calls and saves their results, then says whether the run ends. A successful
     * {@code ask_user} ends it after the other calls, with its question saved as the run's reply (ADR 096 §7).
     * {@code terminate} ends it only
     * in a reply with text: the user sees no tool results, so a run ended without text would answer nothing.
     * Called alone, it is answered with {@link TerminateTool#NOT_ENDED} and the next call offers no tools: Gemini
     * was seen calling it without text again after that result.
     */
    private StepEnd execute(AssistantMessage reply) {
        // The prompt carries the tool callbacks and the tool context: the run's clock (ADR 073), to which Spring AI
        // adds the conversation so far.
        Prompt prompt = new Prompt(conversation(), options);
        ChatResponse calls = new ChatResponse(List.of(new Generation(reply)));
        outcomes.start();
        List<Message> history = toolCallingManager.executeToolCalls(prompt, calls).conversationHistory();
        boolean answered = reply.getText() != null && !reply.getText().isBlank();
        ToolResponseMessage executed = (ToolResponseMessage) history.get(history.size() - 1);
        ToolResponseMessage results = asJson(executed, answered);
        List<ToolOutcomes.Outcome> made = outcomes.outcomes(executed.getResponses());
        ToolResponseMessage.ToolResponse asked = askedUser(executed.getResponses(), made);
        boolean terminate = results.getResponses().stream().anyMatch(response -> TerminateTool.NAME.equals(response.name()));
        boolean terminated = asked == null && terminate && answered;
        // A successful ask_user ends the run with the save of its question; terminate with its results (ADR 102).
        List<ChatMessageVO> saved = save(GeneratedMessages.toolResults(results, kinds(executed, answered)),
                terminated ? ChatRunOutcome.TERMINATED : null);
        logToolCalls(made, saved);
        memory.add(conversationId(), results);
        if (asked != null) {
            save(List.of(GeneratedMessages.question(askUser.parse(arguments(reply, asked.id())))), ChatRunOutcome.ASKED_USER);
            return StepEnd.ASKED_USER;
        }
        answerOnly = terminate && !answered;
        return terminated ? StepEnd.TERMINATED : StepEnd.GO_ON;
    }

    /** The arguments of the reply's call with this id; the ids were filled before the reply was saved. */
    private static String arguments(AssistantMessage reply, String callId) {
        return reply.getToolCalls().stream()
                .filter(call -> callId.equals(call.id()))
                .map(AssistantMessage.ToolCall::arguments)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No tool call " + callId + " in the reply"));
    }

    /**
     * One {@code DATA_TOOL} row per data-tool call whose query ran (ADR 094), and one {@code KNOWLEDGE_TOOL} row per
     * knowledge search or read that returned, each naming its saved tool message. The rows follow the results, in the
     * same order, so the saved messages and the calls pair by position. A deleted session ends the run quietly, as
     * for the fixed retrieval's row.
     */
    private void logToolCalls(List<ToolOutcomes.Outcome> calls, List<ChatMessageVO> saved) {
        if (calls.stream().allMatch(call -> call.dataTool() == null
                && (call.knowledgeTool() == null || !call.knowledgeTool().logged()))) {
            return;
        }
        UUID questionId = questionId();
        for (int i = 0; i < calls.size(); i++) {
            UUID toolMessageId = UUID.fromString(saved.get(i).getId());
            DataToolLog.Entry entry = calls.get(i).dataTool();
            if (entry != null) {
                retrievalLog.record(RetrievalLogEntry.dataTool(sessionId, questionId, toolMessageId,
                        mode, entry.toolName(), entry.query(), entry.recordIds(), entry.durationMs()));
            }
            KnowledgeToolLog.Entry knowledge = calls.get(i).knowledgeTool();
            if (knowledge != null && knowledge.logged()) {
                retrievalLog.record(RetrievalLogEntry.knowledgeTool(sessionId, questionId, toolMessageId, mode,
                        knowledge.toolName(), knowledge.strategy(), knowledge.query(), knowledge.filters(),
                        knowledge.kbIds(), knowledge.chunks(), knowledge.durationMs()));
            }
        }
    }

    /** The user message the run answers: the last one in its memory (ADR 046). */
    private UUID questionId() {
        List<Message> messages = conversation();
        for (int i = messages.size() - 1; i >= 0; i--) {
            if (messages.get(i) instanceof UserMessage question) {
                return MemoryMessages.messageId(question);
            }
        }
        throw new IllegalStateException("A run with tool calls has no user message in its memory");
    }

    /**
     * Error texts and empty results become JSON strings, as the models need them (see {@link ToolJson});
     * {@code terminate} in a reply without text gets {@link TerminateTool#NOT_ENDED}.
     */
    private static ToolResponseMessage asJson(ToolResponseMessage results, boolean answered) {
        return ToolResponseMessage.builder()
                .responses(results.getResponses().stream()
                        .map(response -> new ToolResponseMessage.ToolResponse(
                                response.id(), response.name(), ToolJson.result(
                                        !answered && TerminateTool.NAME.equals(response.name())
                                                ? TerminateTool.NOT_ENDED : response.responseData())))
                        .toList())
                .metadata(results.getMetadata())
                .build();
    }

    /**
     * Why each call failed, if it did (ADR 064); {@code terminate} in a reply without text was declined by
     * the runtime's rule (ADR 045), so it is {@link ToolFailureKind#REFUSED}.
     */
    private List<ToolFailureKind> kinds(ToolResponseMessage executed, boolean answered) {
        List<ToolResponseMessage.ToolResponse> responses = executed.getResponses();
        List<ToolFailureKind> kinds = outcomes.kinds(responses);
        if (answered) {
            return kinds;
        }
        List<ToolFailureKind> adjusted = new ArrayList<>(kinds);
        for (int i = 0; i < responses.size(); i++) {
            if (TerminateTool.NAME.equals(responses.get(i).name())) {
                adjusted.set(i, ToolFailureKind.REFUSED);
            }
        }
        return adjusted;
    }

    private List<Message> conversation() {
        return memory.get(conversationId());
    }

    private String conversationId() {
        return sessionId.toString();
    }

    /**
     * The first successful {@code ask_user} call, or null. Null in a mode without ask_user, where a call of it is
     * UNKNOWN_TOOL and never succeeds: nothing to look for.
     */
    private ToolResponseMessage.ToolResponse askedUser(List<ToolResponseMessage.ToolResponse> responses,
                                                       List<ToolOutcomes.Outcome> made) {
        if (askUser == null) {
            return null;
        }
        for (int i = 0; i < responses.size(); i++) {
            if (AskUserTool.NAME.equals(responses.get(i).name()) && made.get(i).kind() == null) {
                return responses.get(i);
            }
        }
        return null;
    }

    /**
     * Saves and publishes the messages; for a chat run, with the step and the ending when this save ends the run
     * (ADR 102).
     */
    private List<ChatMessageVO> save(List<ChatMessageDTO> messages, ChatRunOutcome ending) {
        RunCheckpoint checkpoint = runMessageId == null ? null : new RunCheckpoint(runMessageId, step, ending);
        List<ChatMessageVO> all = generatedMessageService.save(sessionId, messages, checkpoint);
        for (ChatMessageVO saved : all) {
            try {
                publisher.publish(sessionId, saved);
            } catch (RuntimeException e) {
                log.warn("Delivering message {} of session {} failed; the run goes on", saved.getId(), sessionId, e);
            }
        }
        return all;
    }

    private void moveTo(AgentState next, int step) {
        log.debug("Agent {} in session {}: step {} {} -> {}", agentId, sessionId, step, state, next);
        state = next;
    }

}
