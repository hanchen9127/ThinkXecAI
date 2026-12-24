# ADR 102: A chat run is stored with its message, a request id makes sending safe, and a restart marks runs interrupted

- **Status:** Accepted, 2026-12-24

## Context

A chat run lives only in memory: the user message is committed, and its run is handed to the scheduler after the
commit (ADR 042). Each step's messages are committed as the run goes, but nothing stores the run itself. Two problems
follow:

- **A message sent twice starts two runs.** A double click, or a client that retries a request whose response was
  lost, saves a second message and starts a second run.
- **A restart leaves no trace.** A run that was running or queued just ends. The question stays unanswered, and the
  chat shows the agent working until 7 minutes after its newest message (ADR 055).

Evaluation runs and imports already mark themselves interrupted at startup. Chat runs do not.

## Options considered

1. **Where a run's state lives.**
   - A chat run table: one row per run, with the message it answers.
   - Status columns on the user message: no table, but a message would carry run state, and running it again would
     overwrite that state.
2. **The request id.**
   - Required on every message.
   - Optional, behaving as today without it.
3. **Running an interrupted run again.**
   - The existing Try again, which sends the question again as a new message (ADR 060).
   - A rerun endpoint that answers the same message with a new run.
4. **What a checkpoint holds.**
   - Each step's messages with the run's progress, in one transaction.
   - Only the run's start and end.
5. **The chat's working state.**
   - Inferred from the newest message, as today.
   - Read from the stored run.

## Decision

Owner, 2026-12-24: the first option of each.

1. **A chat run table.**
   - Each run is a row: its session, the user message it answers, the message's request id, its status (`QUEUED`,
     `RUNNING`, `ENDED`, `INTERRUPTED`), its outcome, its progress, and when it was queued, started and ended.
   - The row is inserted in the transaction that saves the user message, so a committed message always has its run.
   - Evaluation runs keep their own state and are not stored here.
2. **A required request id.**
   - `POST /api/chat-messages` takes a client-made `requestId` (a UUID), unique within a session.
   - The same id with the same content returns the message already saved and starts no run.
   - The same id with other content is refused with 409.
   - This breaks the API before 2.0.0; the web UI is its only client.
3. **Try again.**
   - At startup, every chat run still `QUEUED` or `RUNNING` that was queued before this start becomes `INTERRUPTED`,
     and its session gets the notice
     "The agent could not finish this request: the backend stopped during this run."
   - Being a notice, it gets the existing Try again, which sends the question again as a new message.
4. **A checkpoint is a step.**
   - Each step's messages and the run's progress (its steps so far; each step makes one model call) commit in one transaction.
   - The ending (the answer or notice, the status and the outcome) commits in another.
   - A run that stops, fails or is interrupted keeps everything committed through its last step.
5. **The working state stays as today.** The interrupted notice ends it, as any notice does. Reading it from the run
   is left to `sse-resume`, which reworks how the chat loads.

## Trade-offs

- **Two places say a run ended:** the run row and the notice or answer in the session. The row is for the backend
  (the duplicate check, the restart), the messages are what the chat shows; both are written in the ending's
  transaction.
- **The question shows twice after a Try again,** as it already does after a stop.
- **The working state is still a guess** until the startup check has run. The check marks only runs queued before
  the backend started, so a message sent while it runs is never caught by it; the backend is single-instance.
- **A request id is required,** so an older client gets 400 until it sends one.
- **Work after the ending's save is outside it.** A step that ends the run with its tool results then writes the
  tool calls' log rows. If that write fails, the runner saves the unexpected-error notice after the answer, while the
  run row keeps the ending already saved; the chat then shows Try again after an answer. Such a failure is rare and
  logged.
