# ADR 107: Backend boundaries before version 3

- **Status:** Accepted, 2026-12-29

## Context

Version 3 adds PDF upload, Timely RAG and answer feedback. A code-smell review of 2.0.0 found no layer violations.
The upload, the agent runtime and the scoring facade, where that work lands, had grown long:

- `uploadDocument` had 89 lines.
- `AgentRuntimeFactory.create` had about 75.
- `AgentRuntime` took 17 constructor arguments.
- `EvalScoringFacadeServiceImpl` had 526 lines and two jobs.

Seven classes also wrote their own JSON helper beside `StoredJson` and `EvalJson`. The owner chose to clean these
up first, as one change with no change in behavior, and left the shared "still running" check out (2026-12-29).

## Amendment, 2026-12-29

`StoredJson` and `EvalJson` stay, as one-line wrappers over `JsonText`; decision 1 now
says so. Between them they have 31 callers, all with the plain mapper and one message each:
folding them in would repeat the mapper and the message at every call (owner).

A second count, made while building, found more private copies than the first (seven): fifteen in all, ten writes
and five reads, which move onto `JsonText` (owner). Eight others stay, because they throw `BizException` with
Jackson's own message and the converters among them read a blank value as empty: `AgentConverter`,
`ChatMessageConverter`, `DocumentConverter` and `DocumentFacadeServiceImpl.toJson`. Moving them as they are would
change the exception and the log line (owner, 2026-12-29). Four that do more than write or read keep their code:
`RunBudget` (canonical JSON), `ConditionExtractor` (pretty-printed), `ToolJson` and `PlatformDatabase`.

The plain mapper is private to `JsonText`, reached only through its plain-mapper methods (`writePlain`,
`readPlain`, `readPlainOrNull`, `readPlainTree`), so no caller can change its settings and with them the text of
every column written with it. `ScoringPlans` also writes and reads the scoring's stored JSON, so the facade and the
verdict service share one copy of each (review, owner, 2026-12-29).

The verdict service and the scoring facade both find a scoring and build what its judges are shown, so that code
moves to a small `ScoringPlans` class that the facade builds and hands to the verdict service. The report moves with
the other reads (owner, 2026-12-29).

## Options considered

1. **Refactor while building v3.** Each v3 change cleans the code it touches. The v3 diffs would mix new behavior
   with moved code, which is harder to review.
2. **One behavior-preserving change first (chosen).** Each step is one refactoring, and `mvn test` passes after it.
3. **A wider redesign** (interfaces for the runtime, a domain layer). It goes beyond what v3 needs, and its risk is
   not justified by any smell found.

## Decision

1. **Stored JSON.** One class, `common/JsonText`, writes and reads stored JSON. The caller passes the mapper:
   Spring's injected `ObjectMapper` where it is used today, `JsonText.PLAIN` where a plain mapper is built today.
   The two do not write the same text, so they are never swapped. Null and failure handling stay per caller:
   - `write` stores JSON `null`.
   - `writeOrNull` leaves the column empty.
   - `readOrNull` reads a null column as null.
   - Every failure keeps its current message.

   `StoredJson` and `EvalJson` stay as thin wrappers over it (see the amendment).
2. **Upload.** `uploadDocument` is split into three steps:
   - `parseUpload` checks the file and parses it into sections, returning a `ParsedUpload`;
   - `embed`;
   - `store`.

   `parseUpload` is where another file type will plug in. Every check, message and its order is unchanged, and
   nothing is embedded before every check passes.
3. **Verdicts.** Reading, exporting and settling verdicts move to `EvalVerdictService`, which the facade builds and
   delegates to. The facade's interface, its constructor and its one transaction (on `settle`) stay where they are.
4. **Agent runtime.**
   - `create` is split into model, tools, run options and memory.
   - `AgentRuntime` takes a `RuntimeServices` record for the four services every run shares.
   - It takes a `RunSetup` record for the five values a run may lack: fixed retrieval, budget, ask_user, run
     message id and streaming.

## Trade-offs

- **The PR is large.** It moves a lot of code without adding anything a user sees. Each step is its own commit, so
  it can be reviewed one step at a time.
- **Callers still choose the mapper.** `JsonText` keeps the choice of mapper with the caller. Making every caller
  use one mapper would be simpler, but it would change stored text.
- **`AgentRuntime` still takes ten arguments.**
- Owner, 2026-12-29.
