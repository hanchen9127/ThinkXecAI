package com.thinkxecai.evaluation.scoring;

import com.thinkxecai.agent.AskUserTool;
import com.thinkxecai.agent.tool.TerminateTool;
import com.thinkxecai.model.AskUserMetadata;
import com.thinkxecai.model.ChatMessageMetadata;
import com.thinkxecai.model.ChatMessageRole;
import com.thinkxecai.model.ToolFailureKind;
import com.thinkxecai.model.ToolResponseMetadata;
import com.thinkxecai.model.dto.ChatMessageDTO;
import com.thinkxecai.rag.tool.KnowledgeTools;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** What of a session the judge reads: the answer, and the tool results its claims are checked against. */
class AnswerScorerTest {

    private static final Trajectory.Expected EXPECTED = new Trajectory.Expected(List.of(), List.of(), Map.of(),
            Set.of(), Map.of("get_payment", "query_payments.get_payment"));

    @Test
    void theAnswerIsTheLastReplyWithTextThatIsNotAQuestionToTheUser() {
        ChatMessageDTO answer = message(ChatMessageRole.ASSISTANT, "The answer.", null);
        ChatMessageDTO question = message(ChatMessageRole.ASSISTANT, "Which account?",
                new ChatMessageMetadata(null, null, null, new AskUserMetadata(List.of("account"), "Which account?")));

        assertThat(AnswerScorer.answer(List.of(message(ChatMessageRole.USER, "Q", null), answer,
                tool(TerminateTool.NAME, null, "ended"), message(ChatMessageRole.ASSISTANT, " ", null))))
                .isEqualTo("The answer.");
        assertThat(AnswerScorer.answer(List.of(answer, question))).isEqualTo("The answer.");
        assertThat(AnswerScorer.answer(List.of(question))).isNull();
        assertThat(AnswerScorer.answer(List.of(message(ChatMessageRole.USER, "Q", null)))).isNull();
    }

    @Test
    void theToolResultsAreWhatKnowledgeAndDataToolsReturned() {
        List<ChatMessageDTO> messages = List.of(
                tool(KnowledgeTools.SEARCH, null, "sections"),
                tool("get_payment", ToolFailureKind.TRUNCATED, "rows cut at the cap"),
                tool("get_payment", ToolFailureKind.REFUSED, "a repeat"),
                tool("get_payment", ToolFailureKind.TOOL_ERROR, "down"),
                tool(AskUserTool.NAME, null, "asked"),
                tool("unknown_tool", null, "nothing"),
                message(ChatMessageRole.ASSISTANT, "not a tool", null));

        assertThat(AnswerScorer.toolResults(EXPECTED, messages)).containsExactly("sections", "rows cut at the cap");
    }

    private static ChatMessageDTO tool(String name, ToolFailureKind failure, String content) {
        return message(ChatMessageRole.TOOL, content,
                new ChatMessageMetadata(null, new ToolResponseMetadata("c", name, content, failure)));
    }

    private static ChatMessageDTO message(ChatMessageRole role, String content, ChatMessageMetadata metadata) {
        return ChatMessageDTO.builder().role(role).content(content).metadata(metadata).build();
    }

}
