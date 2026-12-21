package com.thinkxecai.service.impl;

import com.thinkxecai.exception.BizException;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The one background job this backend runs at a time: a benchmark import or an evaluation run (ADR 077, ADR 079).
 * Both write and read the same knowledge bases, so neither starts while the other runs. The job started here is
 * held until its worker ends; it counts as running only while its row is RUNNING, so a client that reads it
 * finished may start the next job at once.
 */
@Component
public class BackgroundWork {

    /** The kinds of job, each with the refusal a job of the other kind gets while it runs. */
    public enum Kind {
        IMPORT("A benchmark import is running; start the evaluation run when it has finished."),
        RUN("An evaluation run is running; start the import when it has finished.");

        private final String refusal;

        Kind(String refusal) {
            this.refusal = refusal;
        }
    }

    private record Job(Kind kind, UUID id, Predicate<UUID> stillRunning) {
    }

    private Job held;
    /** Whether the held job was asked to stop; reset when the next job starts, and read only for the job held. */
    private boolean stopRequested;

    /**
     * Starts a job unless the one held here still runs: then refused with 409, saying {@code alreadyRunning} for one
     * of the same kind and naming the other kind otherwise. {@code record} runs under the lock: it records the job's
     * RUNNING row (and may refuse, creating nothing) and returns its id, which is held until {@link #finished}.
     *
     * @param stillRunning whether a job of this kind is still RUNNING, by id
     */
    public synchronized UUID start(Kind kind, String alreadyRunning, Predicate<UUID> stillRunning,
                                   Supplier<UUID> record) {
        if (held != null && held.stillRunning().test(held.id())) {
            throw new BizException(409, held.kind() == kind ? alreadyRunning : held.kind().refusal);
        }
        UUID id = record.get();
        held = new Job(kind, id, stillRunning);
        stopRequested = false;
        return id;
    }

    /**
     * Runs {@code action} while no job can start. When an evaluation run held here still runs, {@code check} is given
     * its id first and may refuse the action.
     */
    synchronized <T> T whileNoJobStarts(Consumer<UUID> check, Supplier<T> action) {
        if (held != null && held.kind() == Kind.RUN && held.stillRunning().test(held.id())) {
            check.accept(held.id());
        }
        return action.get();
    }

    /** Asks the job to stop when it is the one held here; a job not held here is left as it is. */
    synchronized void requestStop(UUID id) {
        if (isHeld(id)) {
            stopRequested = true;
        }
    }

    /** Whether the job held here, {@code id}, was asked to stop. */
    synchronized boolean stopRequested(UUID id) {
        return isHeld(id) && stopRequested;
    }

    /** Called when a job's worker ends, or the job could not be handed to it. */
    public synchronized void finished(UUID id) {
        if (isHeld(id)) {
            held = null;
        }
    }

    private boolean isHeld(UUID id) {
        return held != null && held.id().equals(id);
    }

}
