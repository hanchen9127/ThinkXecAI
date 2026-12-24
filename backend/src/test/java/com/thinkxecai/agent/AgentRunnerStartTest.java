package com.thinkxecai.agent;

import com.thinkxecai.mapper.ChatRunMapper;
import com.thinkxecai.model.ChatRunOutcome;
import com.thinkxecai.model.dto.ChatMessageDTO;
import com.thinkxecai.model.dto.RunCheckpoint;
import com.thinkxecai.service.GeneratedMessageService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** A chat run whose start cannot be stored ends like any failed run (ADR 102), without a database. */
class AgentRunnerStartTest {

    @Test
    @SuppressWarnings("unchecked")
    void aRunThatCannotBeMarkedRunningEndsFailedWithTheUnexpectedNotice() {
        AgentRuntimeFactory factory = mock(AgentRuntimeFactory.class);
        GeneratedMessageService messages = mock(GeneratedMessageService.class);
        ChatRunMapper chatRuns = mock(ChatRunMapper.class);
        UUID agent = UUID.randomUUID();
        UUID session = UUID.randomUUID();
        UUID question = UUID.randomUUID();
        doThrow(new DataAccessResourceFailureException("database unavailable")).when(chatRuns).start(question);
        when(messages.save(eq(session), anyList(), any())).thenReturn(List.of());

        new AgentRunner(factory, messages, mock(GeneratedMessagePublisher.class), chatRuns)
                .run(agent, session, question, () -> false);

        verify(factory, never()).create(any(), any(), any());
        ArgumentCaptor<List<ChatMessageDTO>> saved = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<RunCheckpoint> checkpoint = ArgumentCaptor.forClass(RunCheckpoint.class);
        verify(messages).save(eq(session), saved.capture(), checkpoint.capture());
        assertThat(saved.getValue()).extracting(ChatMessageDTO::getContent).containsExactly(AgentNotices.UNEXPECTED);
        assertThat(checkpoint.getValue()).isEqualTo(RunCheckpoint.notice(question, ChatRunOutcome.FAILED));
    }
}
