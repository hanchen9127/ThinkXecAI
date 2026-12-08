package com.thinkxecai.service.impl;

import org.junit.jupiter.api.Test;

import java.util.UUID;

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

    private UUID start() {
        return work.start(BackgroundWork.Kind.RUN, "running", id -> true, UUID::randomUUID);
    }
}
