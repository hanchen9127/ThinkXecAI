package com.thinkxecai.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.thinkxecai.agent.memory.AgentMemoryWindow;
import com.thinkxecai.agent.memory.MemoryMessages;
import com.thinkxecai.agent.memory.MemorySanitizer;
import com.thinkxecai.agent.memory.RunTurn;
import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.agent.model.ModelStream;
import com.thinkxecai.agent.model.ToolCallMarkup;
import com.thinkxecai.agent.tool.RunClock;
import com.thinkxecai.conditions.ConditionExtractor;
import com.thinkxecai.conditions.ConditionFields;
import com.thinkxecai.conditions.ConditionInstructions;
import com.thinkxecai.conditions.ConditionReading;
import com.thinkxecai.datatool.DataToolLog;
import com.thinkxecai.rag.tool.KnowledgeScope;
import com.thinkxecai.rag.tool.KnowledgeToolLog;
import com.thinkxecai.rag.tool.ReturnedSections;
import com.thinkxecai.datatool.DataToolPackRegistry;
import com.thinkxecai.agent.tool.ToolCallFailure;
import com.thinkxecai.converter.AgentConverter;
import com.thinkxecai.converter.ChatMessageConverter;
import com.thinkxecai.converter.KnowledgeBaseConverter;
import com.thinkxecai.mapper.AgentMapper;
import com.thinkxecai.mapper.ChatMessageMapper;
import com.thinkxecai.mapper.KnowledgeBaseMapper;
import com.thinkxecai.model.ChatMessageRole;
import com.thinkxecai.model.dto.AgentDTO;
import com.thinkxecai.model.dto.ChatMessageDTO;
import com.thinkxecai.model.dto.KnowledgeBaseDTO;
import com.thinkxecai.model.entity.AgentEntity;
import com.thinkxecai.model.entity.ChatMessageEntity;
import com.thinkxecai.rag.mode.RagContext;
import com.thinkxecai.rag.mode.RagMode;
import com.thinkxecai.rag.mode.RagModeRegistry;
import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.RetrievalStrategyRegistry;
import com.thinkxecai.service.CaseConditionService;
import com.thinkxecai.service.GeneratedMessageService;
import com.thinkxecai.service.RetrievalLogService;
import com.thinkxecai.service.ToolFacadeService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.execution.ToolExecutionException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Builds the runtime for one run from the agent and session as stored now: the agent is read again
 * (it may have been deleted after the message was saved), its model's client, the knowledge bases that
 * still exist, its tools, the one system message, the session's sanitized recent memory, and what the
 * agent's RAG mode plans (a fixed retrieval before the first Think, retrieval tools, its guidance; ADR 070, 071),
 * and the run's clock, read once here, when the run starts (ADR 073). A mode that keeps case conditions (Agentic) has
 * the message the run answers read for them here, before the system message is built (ADR 096).
 */
@Slf4j
@Component
public class AgentRuntimeFactory {

    private final AgentMapper agentMapper;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final ChatMessageMapper chatMessageMapper;
    private final AgentConverter agentConverter;
    private final KnowledgeBaseConverter knowledgeBaseConverter;
    private final ChatMessageConverter chatMessageConverter;
    private final ChatClientRegistry chatClientRegistry;
    private final ToolFacadeService toolFacadeService;
    private final GeneratedMessageService generatedMessageService;
    private final GeneratedMessagePublisher publisher;
    private final RetrievalLogService retrievalLog;
    private final ToolCallingManager toolCallingManager;
    private final RetrievalStrategyRegistry strategies;
    private final RagModeRegistry ragModes;
    private final RunClockFactory runClocks;
    private final DataToolPackRegistry dataToolPacks;
    private final ConditionExtractor conditionExtractor;
    private final CaseConditionService caseConditions;
    private final ModelStream modelStream;
    private final ToolCallMarkup toolCallMarkup;

    public AgentRuntimeFactory(AgentMapper agentMapper, KnowledgeBaseMapper knowledgeBaseMapper,
                               ChatMessageMapper chatMessageMapper, AgentConverter agentConverter,
                               KnowledgeBaseConverter knowledgeBaseConverter, ChatMessageConverter chatMessageConverter,
                               ChatClientRegistry chatClientRegistry, ToolFacadeService toolFacadeService,
                               GeneratedMessageService generatedMessageService, GeneratedMessagePublisher publisher,
                               RagModeRegistry ragModes, RetrievalStrategyRegistry strategies,
                               RunClockFactory runClocks, RetrievalLogService retrievalLog,
                               DataToolPackRegistry dataToolPacks, ConditionExtractor conditionExtractor,
                               CaseConditionService caseConditions, ModelStream modelStream,
                               ToolCallMarkup toolCallMarkup) {
        this.agentMapper = agentMapper;
        this.knowledgeBaseMapper = knowledgeBaseMapper;
        this.chatMessageMapper = chatMessageMapper;
        this.agentConverter = agentConverter;
        this.knowledgeBaseConverter = knowledgeBaseConverter;
        this.chatMessageConverter = chatMessageConverter;
        this.chatClientRegistry = chatClientRegistry;
        this.toolFacadeService = toolFacadeService;
        this.generatedMessageService = generatedMessageService;
        this.publisher = publisher;
        this.strategies = strategies;
        this.ragModes = ragModes;
        this.runClocks = runClocks;
        this.retrievalLog = retrievalLog;
        this.dataToolPacks = dataToolPacks;
        this.conditionExtractor = conditionExtractor;
        this.caseConditions = caseConditions;
        this.modelStream = modelStream;
        this.toolCallMarkup = toolCallMarkup;
        // Tools come only from the run's options. Spring AI's default would look a name the model made up
        // in the application context and fail the run when it is missing; here the model is told instead.
        this.toolCallingManager = ToolCallingManager.builder()
                .toolCallbackResolver(AgentRuntimeFactory::unknownTool)
                // Spring AI's default rethrows a failure without a runtime cause, such as arguments that are not
                // JSON, and that ends the run; here every tool failure is told to the model instead (ADR 041).
                .toolExecutionExceptionProcessor(AgentRuntimeFactory::toolFailed)
                .build();
    }

    /**
     * A run that starts now: its one time, for the instructions and the tools that tell the time (ADR 073).
     *
     * @param triggerId the user message this run answers (ADR 046); null keeps the stored order
     * @throws AgentRunFailure if the agent no longer exists or its model is not registered
     */
    public AgentRuntime create(UUID agentId, UUID sessionId, UUID triggerId) {
        return create(agentId, sessionId, triggerId, runClocks.startRun(), false);
    }

    /**
     * As {@link #create(UUID, UUID, UUID)}, at the time of {@code runClock}: an evaluation case's moment (ADR 097).
     * The run loads the whole session, whatever the agent's message length: a case played with the simulated user
     * keeps its question and every earlier turn's evidence (ADR 100).
     */
    public AgentRuntime create(UUID agentId, UUID sessionId, UUID triggerId, RunClock runClock) {
        return create(agentId, sessionId, triggerId, runClock, true);
    }

    private AgentRuntime create(UUID agentId, UUID sessionId, UUID triggerId, RunClock runClock,
                                boolean wholeSession) {
        AgentEntity entity = agentMapper.selectById(agentId);
        if (entity == null) {
            throw new AgentRunFailure(AgentNotices.AGENT_GONE, "Agent not found: " + agentId, null);
        }
        AgentDTO agent = agentConverter.toDTO(entity);
        Model model = model(agent, sessionId, wholeSession);

        // The agent's own mode, read for each run, so a change applies from its next run (ADR 071). Startup
        // refuses a stored name that is not registered, so get() finds it; if it did not, the run would end
        // with the generic notice through the runner's failure path.
        RagMode ragMode = ragModes.get(agent.getRagMode());
        List<KnowledgeBaseDTO> knowledgeBases = knowledgeBases(agent.getAllowedKbs());
        RagContext ragContext = new RagContext(knowledgeBases.stream().map(KnowledgeBaseDTO::getId).toList());
        // The agent's sampling options as the run starts, sent with every model call of the run (ADR 076).
        double temperature = agent.getChatOptions().getTemperature();
        double topP = agent.getChatOptions().getTopP();
        ToolCallingChatOptions answerOnlyOptions = answerOnlyOptions(temperature, topP);
        RunTools tools = tools(agent, ragMode, ragContext, sessionId, triggerId, model.client(), answerOnlyOptions,
                runClock);
        ToolCallingChatOptions options = runOptions(tools, runClock, ragContext, temperature, topP);
        FixedRetrieval fixedRetrieval = ragMode.plan(ragContext)
                .map(plan -> new FixedRetrieval(ragMode.name(), strategies.get(plan.strategy()),
                        ragContext.knowledgeBaseIds(), MetadataFilter.NONE, plan.k()))
                .orElse(null);

        SystemMessage systemMessage = RuntimeInstructions.systemMessage(agent.getSystemPrompt(), knowledgeBases,
                ragMode.guidance(ragContext), runClock, tools.conditions() == null ? null
                        : ConditionInstructions.block(tools.conditions(), tools.packTools().waitingFor()));
        AskUserTool askUser = tools.callbacks().stream().filter(AskUserTool.class::isInstance)
                .map(AskUserTool.class::cast).findFirst().orElse(null);
        ChatMemory memory = memory(agent, sessionId, triggerId, wholeSession, systemMessage);

        return new AgentRuntime(agentId, sessionId, model.client(), memory, options, answerOnlyOptions,
                toolCallingManager, tools.outcomes(), generatedMessageService, publisher, fixedRetrieval, retrievalLog,
                ragMode.name(), tools.budget(), askUser,
                // An evaluation's run has no chat run to keep up to date (ADR 102).
                wholeSession ? null : triggerId, model.streamed());
    }

    /** The agent's model: its client, and the streamed calls of a chat run; null for an evaluation's run. */
    private record Model(ChatClient client, StreamedCall streamed) {
    }

    /**
     * The run's tools: every callback it offers, the conditions it starts with (null for a mode without them), the
     * pack tools offered and those waiting, the budget (null for a mode without limits), and the recording around
     * the callbacks that the model calls.
     */
    private record RunTools(List<ToolCallback> callbacks, ConditionReading conditions,
                            DataToolPackRegistry.Offer packTools, RunBudget budget, ToolOutcomes outcomes) {
    }

    /**
     * The agent's model's client and, for a chat run, its streamed calls (ADR 103); an evaluation's run (the whole
     * session) does not stream.
     *
     * @throws AgentRunFailure with {@code MODEL_UNAVAILABLE} if the model is not registered
     */
    private Model model(AgentDTO agent, UUID sessionId, boolean wholeSession) {
        try {
            ChatClient chatClient = chatClientRegistry.get(agent.getModel());
            StreamedCall streamed = wholeSession ? null
                    : new StreamedCall(chatClientRegistry.getForStreaming(agent.getModel()), modelStream, publisher,
                            sessionId, System::nanoTime, chatClientRegistry.streamEndsWithFinish(agent.getModel()),
                            toolCallMarkup);
            return new Model(chatClient, streamed);
        } catch (IllegalArgumentException e) {
            throw new AgentRunFailure(AgentNotices.MODEL_UNAVAILABLE, e.getMessage(), e);
        }
    }

    /** The agent's tools and its mode's, the conditions the run starts with, and the budget and recording. */
    private RunTools tools(AgentDTO agent, RagMode ragMode, RagContext ragContext, UUID sessionId, UUID triggerId,
                           ChatClient chatClient, ToolCallingChatOptions answerOnlyOptions, RunClock runClock) {
        List<ToolCallback> callbacks = new ArrayList<>(toolFacadeService.toolCallbacksFor(agent.getAllowedTools()));
        callbacks.addAll(ragMode.retrievalTools(ragContext));
        // Read before the first Think and outside any transaction, so no lock is held during the call (ADR 096 §2);
        // before the tools are chosen, since a pack tool waits for the scope it requires.
        ConditionReading conditions = ragMode.keepsConditions()
                ? readConditions(agent, sessionId, triggerId, chatClient, answerOnlyOptions, runClock) : null;
        DataToolPackRegistry.Offer packTools = packTools(ragMode, agent.getAllowedToolPacks(), conditions);
        callbacks.addAll(packTools.callbacks());
        // A mode with limits (Agentic) gets a budget, asked before every call (ADR 095); it sits inside the recording,
        // so a refused call is stored as REFUSED like any other failure.
        RunBudget budget = ragMode.limits().map(RunBudget::new).orElse(null);
        // Each call records why it failed, if it did, to be stored with its result (ADR 064).
        ToolOutcomes outcomes = new ToolOutcomes(budget == null ? callbacks : budget.guard(callbacks));
        return new RunTools(callbacks, conditions, packTools, budget, outcomes);
    }

    /** The options of every model call of the run: its recorded tools, its tool context and its sampling options. */
    private static ToolCallingChatOptions runOptions(RunTools tools, RunClock runClock, RagContext ragContext,
                                                     double temperature, double topP) {
        return ToolCallingChatOptions.builder()
                .toolCallbacks(tools.outcomes().callbacks())
                // Request options replace the client's defaults, so this is set again here (ADR 040).
                .internalToolExecutionEnabled(false)
                .toolContext(toolContext(runClock, ragContext, tools.budget()))
                .temperature(temperature)
                .topP(topP)
                .build();
    }

    /**
     * The run's memory: the system message, then the session's sanitized rows, the whole session for an evaluation's
     * run (ADR 100) and the agent's message length for a chat run.
     */
    private ChatMemory memory(AgentDTO agent, UUID sessionId, UUID triggerId, boolean wholeSession,
                              SystemMessage systemMessage) {
        int messageLength = agent.getChatOptions().getMessageLength();
        return AgentMemoryWindow.create(sessionId.toString(), systemMessage,
                MemoryMessages.toSpringAi(MemorySanitizer.sanitize(wholeSession
                        ? wholeSession(sessionId, triggerId)
                        : storedTurn(sessionId, triggerId, messageLength))),
                messageLength);
    }

    /**
     * The tools of the agent's packs that the run offers. Only a mode that offers packs gets any; the fixed pipelines
     * keep the list unused (ADR 083). With conditions, a tool waits for the scope fields it requires (ADR 098); all
     * are offered when the message could not be read, since it may have given them.
     */
    private DataToolPackRegistry.Offer packTools(RagMode ragMode, List<String> packs, ConditionReading conditions) {
        if (!ragMode.offersDataToolPacks()) {
            return new DataToolPackRegistry.Offer(List.of(), List.of());
        }
        if (conditions == null || conditions.failed()) {
            return new DataToolPackRegistry.Offer(dataToolPacks.callbacksFor(packs), List.of());
        }
        return dataToolPacks.offerFor(packs, conditions.conditions().values().keySet());
    }

    /**
     * The conditions the run starts with (ADR 096 §2–§6): the message it answers is read by the extraction call and
     * merged into the session's change log. Without a user message of this session to read (a trigger deleted
     * meanwhile), the conditions so far, with no change.
     *
     * @throws com.thinkxecai.exception.ChatSessionGoneException when the session was deleted
     */
    private ConditionReading readConditions(AgentDTO agent, UUID sessionId, UUID triggerId, ChatClient chatClient,
                                            ToolCallingChatOptions options, RunClock runClock) {
        ConditionFields fields = ConditionFields.forAgent(dataToolPacks.conditionFieldsFor(agent.getAllowedToolPacks()));
        ChatMessageEntity trigger = triggerId == null ? null : chatMessageMapper.selectById(triggerId);
        if (trigger == null || !sessionId.equals(trigger.getSessionId())
                || !ChatMessageRole.USER.toJson().equals(trigger.getRole())) {
            return new ConditionReading(caseConditions.current(sessionId), List.of(), false);
        }
        Optional<ConditionFields.Extracted> extracted = conditionExtractor.extract(chatClient, options, fields,
                caseConditions.current(sessionId), runClock, trigger.getContent());
        return caseConditions.record(sessionId, triggerId, fields, extracted);
    }

    /**
     * The options of the call without tools that follows a refused {@code terminate}: the run's sampling options,
     * and no tool execution by the client, which request options would otherwise reset (ADR 040, 076).
     */
    public static ToolCallingChatOptions answerOnlyOptions(double temperature, double topP) {
        return ToolCallingChatOptions.builder()
                .internalToolExecutionEnabled(false)
                .temperature(temperature)
                .topP(topP)
                .build();
    }

    /**
     * Every row of the session, ending with the message the run answers when it is still stored. Today that message is
     * the session's last row, posted just before the turn runs; the lookup keeps it last should a row ever follow it.
     */
    private List<ChatMessageDTO> wholeSession(UUID sessionId, UUID triggerId) {
        List<ChatMessageDTO> session = toDTOs(chatMessageMapper.listBySessionId(sessionId));
        ChatMessageDTO trigger = session.stream()
                .filter(message -> message.getId().equals(triggerId) && message.getRole() == ChatMessageRole.USER)
                .findFirst()
                .orElse(null);
        return RunTurn.endWith(session, trigger);
    }

    /**
     * The stored rows the run remembers, its own message last (ADR 046). A trigger that is gone (deleted
     * meanwhile) or is not a user message of this session leaves the latest rows in their stored order.
     */
    private List<ChatMessageDTO> storedTurn(UUID sessionId, UUID triggerId, int messageLength) {
        if (triggerId != null) {
            // after the trigger: about one earlier run's full output, so queued runs cannot grow memory without bound
            int laterLimit = messageLength + 2 * AgentLimits.MAX_STEPS + 1;
            List<ChatMessageDTO> turn = toDTOs(
                    chatMessageMapper.selectTurnBySessionId(sessionId, triggerId, messageLength, laterLimit));
            ChatMessageDTO trigger = turn.stream()
                    .filter(message -> triggerId.equals(message.getId()) && message.getRole() == ChatMessageRole.USER)
                    .findFirst()
                    .orElse(null);
            if (trigger != null) {
                return RunTurn.endWith(turn, trigger);
            }
        }
        return toDTOs(chatMessageMapper.selectRecentBySessionId(sessionId, messageLength));
    }

    private List<ChatMessageDTO> toDTOs(List<ChatMessageEntity> entities) {
        return entities.stream().map(chatMessageConverter::toDTO).toList();
    }

    /** The agent's knowledge bases that still exist, in the agent's order. */
    private List<KnowledgeBaseDTO> knowledgeBases(List<String> allowedKbs) {
        if (allowedKbs == null || allowedKbs.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = allowedKbs.stream().map(UUID::fromString).toList();
        Map<UUID, KnowledgeBaseDTO> found = knowledgeBaseMapper.selectByIds(ids.toArray(UUID[]::new)).stream()
                .map(knowledgeBaseConverter::toDTO)
                .collect(Collectors.toMap(KnowledgeBaseDTO::getId, Function.identity()));
        return ids.stream().filter(found::containsKey).map(found::get).toList();
    }

    /**
     * A failed tool call: the model gets the reason and can correct itself. A tool's own {@link ToolCallFailure}
     * is passed on as it is: its text was written for the model (ADR 064). An {@link Error} still ends the run.
     */
    static String toolFailed(ToolExecutionException exception) {
        String name = exception.getToolDefinition().name();
        Throwable cause = exception.getCause() != null ? exception.getCause() : exception;
        if (cause instanceof Error error) {
            throw error;
        }
        if (cause instanceof ToolCallFailure failure) {
            log.debug("Tool {} did not succeed: {}", name, failure.kind());
            return failure.getMessage();
        }
        // The message can quote the model's arguments: only the type at warn level.
        log.warn("Tool {} failed: {}", name, cause.getClass().getSimpleName());
        log.debug("Tool {} failure", name, exception);
        String reason = cause instanceof JsonProcessingException
                ? "the arguments are not valid JSON for this tool"
                : cause.getClass().getSimpleName();
        return "Tool " + name + " failed: " + reason + ".";
    }

    /**
     * Passed to every tool call of the run, never to the model: the clock, the logs the data and knowledge tools write
     * their calls to (ADR 094), the knowledge bases the knowledge tools read, the sections they
     * returned (ADR 098), and the budget, if the mode has one.
     */
    private static Map<String, Object> toolContext(RunClock runClock, RagContext ragContext, RunBudget budget) {
        Map<String, Object> context = new HashMap<>();
        context.put(RunClock.CONTEXT_KEY, runClock);
        context.put(DataToolLog.CONTEXT_KEY, new DataToolLog());
        context.put(KnowledgeToolLog.CONTEXT_KEY, new KnowledgeToolLog());
        context.put(ReturnedSections.CONTEXT_KEY, new ReturnedSections());
        context.put(KnowledgeScope.CONTEXT_KEY, new KnowledgeScope(ragContext.knowledgeBaseIds()));
        if (budget != null) {
            context.put(RunBudget.CONTEXT_KEY, budget);
        }
        return context;
    }

    /** A tool the agent does not have: the model gets an error text and can correct itself. */
    private static ToolCallback unknownTool(String name) {
        return new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return ToolDefinition.builder()
                        .name(name)
                        .description("Not available to this agent.")
                        .inputSchema("{\"type\":\"object\"}")
                        .build();
            }

            @Override
            public String call(String toolInput) {
                return "Unknown tool: " + name + ". Use only the tools you were given.";
            }

            // Every call of a run gets the run's tool context (ADR 073); Spring AI's default for this method logs
            // that the context is ignored, once per made-up name. A run with a budget counts the call (ADR 095).
            @Override
            public String call(String toolInput, ToolContext toolContext) {
                Object budget = toolContext == null ? null : toolContext.getContext().get(RunBudget.CONTEXT_KEY);
                if (budget instanceof RunBudget runBudget) {
                    runBudget.unknownToolCalled();
                }
                return call(toolInput);
            }
        };
    }

}
