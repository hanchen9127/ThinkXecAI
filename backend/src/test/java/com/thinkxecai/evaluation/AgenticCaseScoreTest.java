package com.thinkxecai.evaluation;

import com.thinkxecai.evaluation.metric.SetScores;
import com.thinkxecai.model.AskUserMetadata;
import com.thinkxecai.model.ChatMessageMetadata;
import com.thinkxecai.model.ChatMessageRole;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.TokenUsage;
import com.thinkxecai.model.ToolCallMetadata;
import com.thinkxecai.model.ToolFailureKind;
import com.thinkxecai.model.ToolResponseMetadata;
import com.thinkxecai.model.dto.ChatMessageDTO;
import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** What a case's session says about its run, with values counted by hand. */
class AgenticCaseScoreTest {

    private static final UUID X = UUID.randomUUID();
    private static final UUID A = UUID.randomUUID();
    private static final UUID Y = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();

    // Scenario: Sections seen twice count once (over all sections; at k: AgenticEvaluationTest)
    @Test
    void sectionsSeenTwiceCountOnceInTheOrderFirstSeen() {
        AgenticCaseScore score = AgenticCaseScore.of(List.of(), List.of(sections(X, A, Y), sections(A, B)), null);

        assertThat(score.sections()).containsExactly(X, A, Y, B);
        assertThat(score.sectionScores(Set.of(A, B))).isEqualTo(new SetScores(1, 0.5));
        assertThat(score.sectionScores(Set.of())).isNull();
    }

    // Scenario: No knowledge tool was called
    @Test
    void aRunWithoutKnowledgeToolsScoresZero() {
        AgenticCaseScore score = AgenticCaseScore.of(List.of(), List.of(records("R1")), null);

        assertThat(score.sections()).isEmpty();
        assertThat(score.sectionScores(Set.of(A))).isEqualTo(new SetScores(0, 0));
    }

    // Scenarios: Records by hand; A case without record evidence
    @Test
    void recordsCountOnceAndAreNotMeasuredWhenNoneIsExpected() {
        AgenticCaseScore score = AgenticCaseScore.of(List.of(),
                List.of(records("R1", "R3"), sections(X), records(), records("R1")), null);

        assertThat(score.records()).containsExactly("R1", "R3");
        assertThat(score.recordScores(Set.of("R1", "R2"))).isEqualTo(new SetScores(0.5, 0.5));
        assertThat(score.recordScores(Set.of())).isNull();
    }

    // Scenario: Usage is read from the replies
    @Test
    void callsTokensAndCharactersAreCountedFromTheMessages() {
        AgenticCaseScore score = AgenticCaseScore.of(List.of(
                message(ChatMessageRole.USER, "The question is not counted", null),
                message(ChatMessageRole.ASSISTANT, "", new ChatMessageMetadata(calls(2), null,
                        new TokenUsage(1200, 100, 1300))),
                message(ChatMessageRole.TOOL, "12345", null),
                message(ChatMessageRole.TOOL, "678", null),
                message(ChatMessageRole.ASSISTANT, "Answer", new ChatMessageMetadata(null, null,
                        new TokenUsage(1900, 200, 2100)))), List.of(), null);

        assertThat(score.modelCalls()).isEqualTo(2);
        assertThat(score.toolCalls()).isEqualTo(2);
        assertThat(score.maxPromptTokens()).isEqualTo(1900);
        assertThat(score.totalTokens()).isEqualTo(3400);
        assertThat(score.toolResultChars()).isEqualTo(8);
    }

    @Test
    void theLargestPromptNeedNotBeTheLast() {
        AgenticCaseScore score = AgenticCaseScore.of(Stream.of(1900, 1200)
                .map(prompt -> message(ChatMessageRole.ASSISTANT, "a", new ChatMessageMetadata(null, null,
                        new TokenUsage(prompt, 0, prompt)))).toList(), List.of(), null);

        assertThat(score.maxPromptTokens()).isEqualTo(1900);
    }

    // Scenario: A provider without usage
    @Test
    void withoutUsageTheTokensAreNullAndTheRestIsCounted() {
        AgenticCaseScore score = AgenticCaseScore.of(List.of(
                message(ChatMessageRole.ASSISTANT, "", new ChatMessageMetadata(calls(1), null)),
                message(ChatMessageRole.TOOL, "1234", null),
                message(ChatMessageRole.ASSISTANT, "Answer", null)), List.of(), null);

        assertThat(score.maxPromptTokens()).isNull();
        assertThat(score.totalTokens()).isNull();
        assertThat(score.modelCalls()).isEqualTo(2);
        assertThat(score.toolResultChars()).isEqualTo(4);
    }

    /** Saved as replies, but no model call made them. */
    @Test
    void aQuestionToTheUserAndTheClosingNoticeAreNoModelCalls() {
        ChatMessageDTO call = message(ChatMessageRole.ASSISTANT, "", new ChatMessageMetadata(calls(1), null));
        ChatMessageDTO question = message(ChatMessageRole.ASSISTANT, "Which account?", new ChatMessageMetadata(null, null,
                null, new AskUserMetadata(List.of("account"), "Which account?")));
        ChatMessageDTO notice = message(ChatMessageRole.ASSISTANT, "Stopped early.", null);

        assertThat(AgenticCaseScore.of(List.of(call, question), List.of(), null).modelCalls()).isEqualTo(1);
        assertThat(AgenticCaseScore.of(List.of(call, notice), List.of(), "Stopped early.").modelCalls()).isEqualTo(1);
        // The notice could not be saved: the last reply is the model's.
        assertThat(AgenticCaseScore.of(List.of(call, message(ChatMessageRole.ASSISTANT, "Text", null)), List.of(),
                "Stopped early.").modelCalls()).isEqualTo(2);
    }

    // Requirement: A case whose tool broke for good is a failed case
    @Test
    void aToolIsBrokenUntilItReturnsAResultAgain() {
        ChatMessageDTO broke = tool("search", ToolFailureKind.TOOL_ERROR);

        assertThat(AgenticCaseScore.brokenTools(List.of(broke, tool("lookup", null)))).containsExactly("search");
        assertThat(AgenticCaseScore.brokenTools(List.of(broke, tool("search", null)))).isEmpty();
        assertThat(AgenticCaseScore.brokenTools(List.of(broke, tool("search", ToolFailureKind.TRUNCATED)))).isEmpty();
        assertThat(AgenticCaseScore.brokenTools(List.of(tool("search", null), broke))).containsExactly("search");
        // A call turned back before it ran says nothing about the tool.
        for (ToolFailureKind kind : List.of(ToolFailureKind.REFUSED, ToolFailureKind.INVALID_ARGUMENTS,
                ToolFailureKind.UNKNOWN_TOOL)) {
            assertThat(AgenticCaseScore.brokenTools(List.of(tool("search", kind)))).isEmpty();
            assertThat(AgenticCaseScore.brokenTools(List.of(broke, tool("search", kind)))).containsExactly("search");
        }
    }

    private static ChatMessageDTO tool(String name, ToolFailureKind failure) {
        return message(ChatMessageRole.TOOL, "", new ChatMessageMetadata(null,
                new ToolResponseMetadata("c1", name, "", failure)));
    }

    private static List<ToolCallMetadata> calls(int count) {
        return IntStream.range(0, count).mapToObj(i -> new ToolCallMetadata("c" + i, "function", "tool", "{}")).toList();
    }

    private static ChatMessageDTO message(ChatMessageRole role, String content, ChatMessageMetadata metadata) {
        return ChatMessageDTO.builder().role(role).content(content).metadata(metadata).build();
    }

    private static RetrievalLogEntry sections(UUID... ids) {
        List<RetrievedChunk> chunks = Stream.of(ids).map(id -> new RetrievedChunk(id, null, null, "t", null, "c", "d",
                "k", 1, null, null)).toList();
        return RetrievalLogEntry.knowledgeTool(X, X, X, "AGENTIC", "search", "hybrid", "q", MetadataFilter.NONE,
                List.of(), chunks, 1);
    }

    private static RetrievalLogEntry records(String... ids) {
        return RetrievalLogEntry.dataTool(X, X, X, "AGENTIC", "lookup", "{}", List.of(ids), 1);
    }

}
