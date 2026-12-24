package com.thinkxecai.agent;

import com.thinkxecai.mapper.ChatRunMapper;
import com.thinkxecai.model.entity.ChatRunEntity;
import com.thinkxecai.model.vo.ChatMessageVO;
import com.thinkxecai.service.GeneratedMessageService;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The startup check's start and its transaction, without a database (ADR 102). */
class ChatRunRecoveryStartTest {

    @Test
    void theCheckListsTheRunsQueuedBeforeItWasCreated() {
        ChatRunMapper chatRuns = mock(ChatRunMapper.class);
        LocalDateTime created = LocalDateTime.of(2026, 12, 24, 9, 0);
        // A message posted while the backend starts is queued after the creation, before the check runs.
        when(chatRuns.now()).thenReturn(created, created.plusSeconds(5));
        when(chatRuns.listUnfinishedQueuedBefore(created)).thenReturn(List.of());

        ChatRunRecovery recovery = new ChatRunRecovery(chatRuns, mock(GeneratedMessageService.class),
                mock(GeneratedMessagePublisher.class), mock(PlatformTransactionManager.class));
        recovery.recover();

        verify(chatRuns).listUnfinishedQueuedBefore(created);
    }

    @Test
    void aRunThatEndedBeforeItWasMarkedRollsItsNoticeBackAndIsNotTold() {
        ChatRunMapper chatRuns = mock(ChatRunMapper.class);
        GeneratedMessageService messages = mock(GeneratedMessageService.class);
        GeneratedMessagePublisher publisher = mock(GeneratedMessagePublisher.class);
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        SimpleTransactionStatus transaction = new SimpleTransactionStatus();
        when(transactions.getTransaction(any())).thenReturn(transaction);
        LocalDateTime created = LocalDateTime.of(2026, 12, 24, 9, 0);
        UUID session = UUID.randomUUID();
        UUID question = UUID.randomUUID();
        when(chatRuns.now()).thenReturn(created);
        when(chatRuns.listUnfinishedQueuedBefore(created)).thenReturn(List.of(
                ChatRunEntity.builder().id(UUID.randomUUID()).sessionId(session).messageId(question).build()));
        when(messages.save(eq(session), anyList(), any())).thenReturn(List.of(new ChatMessageVO()));
        // It ended between the listing and the update: its own ending stands.
        when(chatRuns.interrupt(question)).thenReturn(0);

        new ChatRunRecovery(chatRuns, messages, publisher, transactions).recover();

        // The template hands the status to commit, where a status marked rollback-only is rolled back.
        verify(transactions).commit(transaction);
        assertThat(transaction.isRollbackOnly()).isTrue();
        verify(publisher, never()).publish(any(), any());
    }
}
