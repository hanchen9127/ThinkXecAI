package com.thinkxecai.service.impl;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/** The stop flag belongs to the job held: it is never set for another job and goes when its job ends. */
class BackgroundWorkTest {

    private final BackgroundWork work = new BackgroundWork();

    @Test
    void aStopIsRecordedForTheJobHeld() {
        UUID run = start();

        work.requestStop(run);

        assertThat(work.stopRequested(run)).isTrue();
    }

    @Test
    void aStopForAJobNotHeldChangesNothing() {
        UUID run = start();

        work.requestStop(UUID.randomUUID());

        assertThat(work.stopRequested(run)).isFalse();
    }

    @Test
    void aStopGoesWithItsJob() {
        UUID first = start();
        work.requestStop(first);
        work.finished(first);

        assertThat(work.stopRequested(first)).isFalse();
        assertThat(work.stopRequested(start())).isFalse();
    }

    @Test
    void theNextJobStartsWithoutTheStopOfAFinishedOne() {
        // The first job's row is finished, so the next may start while the first is still held.
        UUID first = work.start(BackgroundWork.Kind.RUN, "running", id -> false, UUID::randomUUID);
        work.requestStop(first);

        UUID next = start();

        assertThat(work.stopRequested(next)).isFalse();
    }

    /** A run locks its agent only while its row is RUNNING, not until its worker is done; an import never does. */
    @Test
    void onlyARunStillRunningIsChecked() {
        AtomicBoolean running = new AtomicBoolean(true);
        List<UUID> checked = new CopyOnWriteArrayList<>();
        UUID run = work.start(BackgroundWork.Kind.RUN, "running", id -> running.get(), UUID::randomUUID);

        assertThat(work.<String>whileNoJobStarts(checked::add, () -> "done")).isEqualTo("done");
        assertThat(checked).containsExactly(run);

        running.set(false);
        work.whileNoJobStarts(checked::add, () -> "done");
        work.start(BackgroundWork.Kind.IMPORT, "running", id -> true, UUID::randomUUID);
        work.whileNoJobStarts(checked::add, () -> "done");
        assertThat(checked).containsExactly(run);
    }

    /** An agent's change and a run's start take turns: the run then reads the changed agent (ADR 097). */
    @Test
    void noJobStartsWhileAnActionRuns() throws Exception {
        CountDownLatch acting = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        List<String> order = new CopyOnWriteArrayList<>();
        Thread change = new Thread(() -> work.whileNoJobStarts(id -> { }, () -> {
            acting.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return order.add("changed");
        }));
        change.start();
        assertThat(acting.await(10, TimeUnit.SECONDS)).isTrue();
        Thread starting = new Thread(() -> work.start(BackgroundWork.Kind.RUN, "running", id -> true, () -> {
            order.add("started");
            return UUID.randomUUID();
        }));
        starting.start();
        starting.join(200);
        release.countDown();
        change.join(10_000);
        starting.join(10_000);

        assertThat(order).containsExactly("changed", "started");
    }

    private UUID start() {
        return work.start(BackgroundWork.Kind.RUN, "running", id -> true, UUID::randomUUID);
    }
}
