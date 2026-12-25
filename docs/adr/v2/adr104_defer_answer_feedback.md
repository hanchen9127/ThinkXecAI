# ADR 104: Hand-written cases and answer feedback move to a later version

- **Status:** Accepted, 2026-12-25

## Context

ADR 077 gave cases one shape for both sources, `BENCHMARK` and `MANUAL`, and left the API for hand-written cases
for later. ADR 080 tied that API to answer feedback: marking a chat answer as wrong would turn it into a draft case,
and that need would decide where a hand-written case lives, which knowledge bases its runs search, how its
evidence is given, and what happens to a case a run has used.

Every measurement in this version runs on the benchmark's cases and knowledge bases: the comparison of the three
modes, the judges' cross-check, and the release's figures. Reliable sending, catching up after a reconnect and
streamed answers do not touch cases. A hand-written case is only useful once someone reviews marked answers on
their own knowledge bases, and marks enough of them to measure.

## Options considered

- **Build it now:** "Mark as wrong" in the chat, a draft case from the question and what was retrieved, a case
  editor, and the hand-written case API, with the four decisions above.
- **Move it to a later version:** release without hand-written cases; the schema keeps the `MANUAL` source.

## Decision

**Hand-written cases and answer feedback move to a later version** (amends ADR 080). This version has no
"Mark as wrong" and no API for hand-written cases. The schema is unchanged: `eval_dataset.source` and
`eval_case.source` still allow `MANUAL`, so the feature can be added later without reworking stored cases. The four
questions ADR 080 listed stay open for that version.

## Trade-offs

- Retrieval and answers are measured only on the benchmark's cases and knowledge bases, as ADR 080 already noted
  until answer feedback was built.
- A wrong answer in a normal chat leaves no trace in the evaluation; it can only be seen in its trace.
- The release is not held up by a feature with no one to use it yet.
- Owner, 2026-12-25.
