package com.thinkxecai.evaluation.scoring;

import com.thinkxecai.agent.AskUserTool;
import com.thinkxecai.model.ChatMessageMetadata;
import com.thinkxecai.model.ChatMessageRole;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.ToolFailureKind;
import com.thinkxecai.model.ToolResponseMetadata;
import com.thinkxecai.model.dto.ChatMessageDTO;
import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import com.thinkxecai.rag.tool.KnowledgeTools;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** A case's trajectory from a trace built by hand. */
class TrajectoryTest {

    private static final UUID GUIDES = UUID.randomUUID();
    private static final UUID TICKETS = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();
    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();
    private static final UUID SESSION = UUID.randomUUID();

    private static final Map<UUID, String> SEARCH_TOOLS = Map.of(GUIDES, "search_guides", TICKETS, "search_tickets");
    private static final Map<String, String> OPERATIONS = Map.of("get_payment", "query_payments.get_payment",
            "get_event", "query_webhooks.get_event", "get_endpoint", "query_webhooks.get_endpoint");

    // Scenario: Tools are read from what they returned
    @Test
    void aToolIsUsedWhenItReturned() {
        Trajectory.Expected expected = expected(List.of("search_guides", "query_payments", "query_webhooks"),
                List.of());
        List<RetrievalLogEntry> log = List.of(sections(id(), GUIDES, A), records(id(), "get_payment"));

        Trajectory trajectory = Trajectory.of(expected, List.of(), log, true);

        assertThat(trajectory.tools()).isEqualTo(new Count(2, 3));
        assertThat(trajectory.tools().share()).isCloseTo(0.667, within(0.001));
    }

    @Test
    void aSectionOfAnotherCorpusOrALookupOfAnotherGroupUsesNoRequiredTool() {
        Trajectory.Expected expected = expected(List.of("search_guides", "query_payments", "query_payments"),
                List.of());
        List<RetrievalLogEntry> log = List.of(sections(id(), TICKETS, A), sections(id(), OTHER, B),
                records(id(), "get_event"), records(id(), "not_a_pack_tool"));

        assertThat(Trajectory.of(expected, List.of(), log, true).tools())
                .isEqualTo(new Count(0, 2));
    }

    @Test
    void aCaseThatRequiresNoToolHasNoToolShare() {
        Trajectory trajectory = Trajectory.of(expected(List.of(), List.of()), List.of(), List.of(), true);

        assertThat(trajectory.tools().share()).isNull();
        assertThat(trajectory.steps().count(true).share()).isNull();
        assertThat(trajectory.calls().share()).isNull();
    }

    // Scenario: Steps by hand
    @Test
    void oneMissedLookupLeavesTheLookupStepIncomplete() {
        List<Hop> hops = List.of(new Hop(List.of("search_guides"), List.of(), List.of()),
                new Hop(List.of(), List.of("query_payments.get_payment", "query_webhooks.get_event"), List.of()),
                new Hop(List.of(), List.of(), List.of("evidence")));
        Trajectory.Expected expected = expected(List.of("search_guides", "query_payments", "query_webhooks"), hops);
        List<RetrievalLogEntry> log = List.of(sections(id(), GUIDES, A), records(id(), "get_payment"),
                records(id(), "get_endpoint"));

        Trajectory.Steps steps = Trajectory.of(expected, List.of(), log, true).steps();
        assertThat(steps).isEqualTo(new Trajectory.Steps(1, 3, true));
        assertThat(steps.count(true)).isEqualTo(new Count(2, 3));
        assertThat(steps.count(true).share()).isCloseTo(0.667, within(0.001));

        assertThat(steps.count(false)).isEqualTo(new Count(1, 3));
        List<RetrievalLogEntry> all = new ArrayList<>(log);
        all.add(records(id(), "get_event"));
        assertThat(Trajectory.of(expected, List.of(), all, true).steps().count(true))
                .isEqualTo(new Count(3, 3));
    }

    @Test
    void aConclusionThatWaitsLeavesNoStepShare() {
        List<Hop> withConclusion = List.of(new Hop(List.of("search_guides"), List.of(), List.of()),
                new Hop(List.of(), List.of(), List.of("evidence")));
        List<Hop> searchesOnly = List.of(new Hop(List.of("search_guides"), List.of(), List.of()));
        List<RetrievalLogEntry> log = List.of(sections(id(), GUIDES, A));

        assertThat(Trajectory.of(expected(List.of("search_guides"), withConclusion), List.of(), log, true)
                .steps().count(null)).isNull();
        assertThat(Trajectory.of(expected(List.of("search_guides"), searchesOnly), List.of(), log, true)
                .steps().count(null)).isEqualTo(new Count(1, 1));
    }

    @Test
    void aStepOfSeveralSearchesNeedsThemAll() {
        List<Hop> hops = List.of(new Hop(List.of("search_guides", "search_tickets"), List.of(), List.of()));
        Trajectory.Expected expected = expected(List.of("search_guides", "search_tickets"), hops);

        assertThat(Trajectory.of(expected, List.of(), List.of(sections(id(), GUIDES, A)), true).steps().count(true))
                .isEqualTo(new Count(0, 1));
        assertThat(Trajectory.of(expected, List.of(), List.of(sections(id(), GUIDES, A), sections(id(), TICKETS, B)),
                true).steps().count(true)).isEqualTo(new Count(1, 1));
    }

    // Scenario: No support corpus is set
    @Test
    void withoutASupportCorpusTheFlagIsNullAndTheRestIsScored() {
        Trajectory.Expected expected = new Trajectory.Expected(List.of("search_tickets"), List.of(), SEARCH_TOOLS, null,
                OPERATIONS);

        Trajectory trajectory = Trajectory.of(expected, List.of(), List.of(sections(id(), TICKETS, A)), true);

        assertThat(trajectory.onlySupportCases()).isNull();
        assertThat(trajectory.tools()).isEqualTo(new Count(1, 1));
    }

    // Scenario: Wasted calls
    @Test
    void aRefusedRepeatAndACallWithNothingNewAreWasted() {
        UUID first = id();
        UUID repeated = id();
        UUID again = id();
        UUID lookup = id();
        UUID last = id();
        List<ChatMessageDTO> messages = List.of(
                tool(first, KnowledgeTools.SEARCH, null),
                tool(repeated, KnowledgeTools.SEARCH, ToolFailureKind.REFUSED),
                tool(again, KnowledgeTools.DOCUMENT, null),
                tool(lookup, "get_payment", null),
                tool(id(), AskUserTool.NAME, null),
                tool(last, KnowledgeTools.NEIGHBOURS, null));
        List<RetrievalLogEntry> log = List.of(sections(first, GUIDES, A), sections(again, GUIDES, A),
                records(lookup, "get_payment", "R1"), sections(last, GUIDES, A, B));

        Trajectory trajectory = Trajectory.of(expected(List.of(), List.of()), messages, log, true);

        assertThat(trajectory.calls()).isEqualTo(new Count(2, 5));
        assertThat(trajectory.calls().share()).isEqualTo(0.4);
    }

    @Test
    void aLookupWithoutRecordsOrWithOnlyKnownOnesFindsNothingNew() {
        UUID empty = id();
        UUID first = id();
        UUID known = id();
        List<ChatMessageDTO> messages = List.of(tool(empty, "get_event", null), tool(first, "get_payment", null),
                tool(known, "get_payment", null), tool(id(), "get_endpoint", ToolFailureKind.TOOL_ERROR));
        List<RetrievalLogEntry> log = List.of(records(empty, "get_event"), records(first, "get_payment", "R1"),
                records(known, "get_payment", "R1"));

        assertThat(Trajectory.of(expected(List.of(), List.of()), messages, log, true).calls())
                .isEqualTo(new Count(3, 4));
    }

    // Scenario: Only support cases
    @Test
    void anAnswerRestingOnlyOnSupportCasesIsFlagged() {
        Trajectory.Expected expected = expected(List.of(), List.of());
        List<RetrievalLogEntry> support = List.of(sections(id(), TICKETS, A), sections(id(), TICKETS, B));

        assertThat(Trajectory.of(expected, List.of(), support, true).onlySupportCases()).isTrue();

        List<RetrievalLogEntry> withARule = Stream.concat(support.stream(), Stream.of(sections(id(), GUIDES, B)))
                .toList();
        assertThat(Trajectory.of(expected, List.of(), withARule, true).onlySupportCases()).isFalse();
        List<RetrievalLogEntry> withARecord = Stream.concat(support.stream(),
                Stream.of(records(id(), "get_payment", "R1"))).toList();
        assertThat(Trajectory.of(expected, List.of(), withARecord, true).onlySupportCases()).isFalse();
        assertThat(Trajectory.of(expected, List.of(), support, false).onlySupportCases()).isFalse();
        assertThat(Trajectory.of(expected, List.of(), List.of(), true).onlySupportCases()).isFalse();
    }

    @Test
    void theStepsAreReadFromTheCasesJson() {
        String json = "[{\"step\":1,\"tools\":[\"search_guides\"],\"purpose\":\"p\"},"
                + "{\"step\":2,\"operations\":[\"query_payments.get_payment\"],\"purpose\":\"p\"},"
                + "{\"step\":3,\"expected\":[\"e1\",\"e2\"],\"purpose\":\"p\"}]";

        assertThat(Hop.parse(json)).containsExactly(new Hop(List.of("search_guides"), List.of(), List.of()),
                new Hop(List.of(), List.of("query_payments.get_payment"), List.of()),
                new Hop(List.of(), List.of(), List.of("e1", "e2")));
        assertThatThrownBy(() -> Hop.parse("{}")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Hop.parse("not json")).isInstanceOf(IllegalArgumentException.class);
    }

    private static Trajectory.Expected expected(List<String> requiredTools, List<Hop> hops) {
        return new Trajectory.Expected(requiredTools, hops, SEARCH_TOOLS, Set.of(TICKETS), OPERATIONS);
    }

    private static UUID id() {
        return UUID.randomUUID();
    }

    private static ChatMessageDTO tool(UUID id, String name, ToolFailureKind failure) {
        return ChatMessageDTO.builder().id(id).role(ChatMessageRole.TOOL).content("")
                .metadata(new ChatMessageMetadata(null, new ToolResponseMetadata("c", name, "", failure))).build();
    }

    private static RetrievalLogEntry sections(UUID toolMessageId, UUID kbId, UUID... ids) {
        List<RetrievedChunk> chunks = Stream.of(ids).map(id -> new RetrievedChunk(id, null, kbId, "t", null, "c", "d",
                "k", 1, null, null)).toList();
        return RetrievalLogEntry.knowledgeTool(SESSION, SESSION, toolMessageId, "AGENTIC", KnowledgeTools.SEARCH,
                "hybrid", "q", MetadataFilter.NONE, List.of(kbId), chunks, 1);
    }

    private static RetrievalLogEntry records(UUID toolMessageId, String toolName, String... ids) {
        return RetrievalLogEntry.dataTool(SESSION, SESSION, toolMessageId, "AGENTIC", toolName, "{}", List.of(ids), 1);
    }

}
