# ADR 073: Each run has one clock, read when it starts

- **Status:** Accepted, 2026-12-03

## Context

A run has no time of its own. The fixed tool `getDate` reads the backend machine's clock, in the machine's zone, whenever the model calls it, and the runtime instructions (ADR 041) say nothing about time. A model that needs "today" must call the tool or guess, and nothing ties the date in its text to the date a tool used.

Version 2 needs one time per run that the text and the tools share. In a chat it is the real time. In an evaluation run (Phase 16) it is the time a case is set at, so a question about "today" or "last week" has one right answer however late the benchmark runs; the data tools (Phase 18) will read records as they were at that time. This decision puts the clock in place before anything else reads time.

Four things need deciding: when a chat run reads the time, which zone it is in, what the model is told, and how the clock reaches tools.

## Options considered

- **When the time is read:** once, when the run starts, for the instructions and every tool call; or the run's start for the instructions while tools read the live time on each call.
- **The zone:** the backend machine's zone, as before; one zone set in configuration, defaulting to the machine's; or always UTC.
- **What the instructions state:** the date only; the date and the time to the minute with the zone's name; or an ISO-8601 instant with its offset.
- **How tools get the clock:** a `RunClock` type wrapping `java.time.Clock`, created per run and passed in Spring AI's tool context; or a plain `java.time.Clock` under a key in the tool context.

## Decision

Each run has a run clock, created once when the run starts (when it leaves its session's queue, not when its message was saved), holding that one instant. The runtime instructions and every tool that answers the time or date use it, so neither reports a later time. A run that lasts past midnight keeps its start date.

The clock's zone is `thinkxecai.run-clock.zone`. When it is not set, or is blank, it is the backend machine's zone, so nothing changes out of the box; a value that is not a valid zone id stops startup with an error that names the setting. The Docker stack passes `THINKXECAI_RUN_CLOCK_ZONE` to the backend, whose container otherwise runs in UTC.

The runtime instructions state the run's time on one line, after the decision guidance and before the agent's knowledge bases: `The current time is 2026-12-03 14:05 (Australia/Sydney).` The system message is built once per run, so every model call of the run states the same time.

The clock is a `RunClock`, a small type around a fixed `java.time.Clock`, passed to tools in the tool context under one key and read through one method that fails, rather than falling back to the live time, when it is missing. `getDate` answers the run clock's date as `yyyy-MM-dd`; its name, label, and place as a fixed tool stay. An evaluation run will create its `RunClock` at a case's time instead of now.

Owner, 2026-12-03.

## Trade-offs

- A long run answers with its start time, even if minutes have passed; a question about the exact current second, late in a long run, is slightly off. One time per run is what makes the text, the tools, and later the evaluation agree.
- The model is told the time on every run, whether it needs it or not: one short line of the system message.
- A misconfigured zone stops the backend instead of falling back, so a typo is found at startup rather than as wrong dates.
- The Docker backend's default zone is the container's, usually UTC, so its "today" can differ from the user's until the zone is set.
- The optional database tool runs SQL in PostgreSQL, so `now()` or `CURRENT_DATE` in a query gives the database's live time, not the run's. Making SQL see the run's time is not part of this decision; the data tools planned for the Agentic mode take the run's time explicitly.
- A tool that needs the clock depends on the runtime passing it; a tool called without it fails and the model is told, instead of answering from the machine's clock.
