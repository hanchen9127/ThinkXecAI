# ADR 097: An Agentic evaluation asks each case once of a real Agentic agent in a hidden chat session, and scores what its tools returned

- **Status:** Accepted, 2026-12-20; points 1, 5 and 9 extended 2026-12-21, in review

## Context

A retrieval run (ADR 079) calls each strategy directly, with no model, and scores one ranking per case. Agentic mode
(ADR 095) has no fixed retrieval: the model chooses its searches and reads, and queries records through the data
tools (ADR 094). Every knowledge or data tool call that returns writes a `retrieval_log` row in its chat session,
with the sections or record ids it returned, and every model reply carries the usage the provider reported
(ADR 076). So Agentic can be measured only by running the agent, and its evidence is what those rows hold.

Of the benchmark's 240 test cases, 144 have several turns: the question is the user's first message, and the facts
the agent needs come in later messages from a simulated user, which comes with answer evaluation. ADR 095's limits
(12 model calls, 30 tool calls) were chosen to be checked on the dev split before a test run.

## Options considered

- **Cases with several turns:** the first message only; a stand-in user that answers any question with every fact;
  single-turn cases only; no run until the simulated user exists.
- **Where a case runs:** a chat session per case, hidden from the chat list; the runtime with no session.
- **Document evidence:** every section the knowledge tools returned; the first 10 in the order first seen; both.
- **A failed case:** stored as failed and the run goes on; the run fails, as a retrieval run does.
- **Repeats:** once per case; three times.
- **Context size:** tokens from the provider's usage; characters of tool results; both.
- **Storage:** a new table only; `eval_result` widened with Agentic-only columns; an ordinary `eval_result` row for
  the sections plus a table for the rest.
- **Which agents:** an Agentic agent whose knowledge bases are exactly the dataset's; any Agentic agent.

## Decision

1. **A second kind of run.** An evaluation run is either a retrieval run (ADR 079, unchanged) or an Agentic run,
   started with a dataset, one agent and the same filters. Start refuses an agent not in Agentic mode, or whose
   knowledge bases are not exactly the dataset's, so its search space is the one the Naive and Hybrid reports
   searched. It also refuses an agent with optional tools, which the run does not record and which can act outside the
   chat: the email tool would send real mail. The run records the agent's model, packs and limits as it started. Runs
   of both kinds share the one background slot.
2. **One case, one hidden session, one message.** Each chosen case is asked once, as its question, in a new chat
   session of that agent, tied to the run. The case's `as_of` is the run clock, and the run goes through the normal
   Agentic path: the extraction call (ADR 096), the budget (ADR 095), the tools and the retrieval log. A case with
   several turns is asked its first message only, which is the case's question and the input the Naive and Hybrid
   reports searched; nothing answers its `ask_user`. The sessions are left out of the chat list, can be opened by id
   to read their trace, and are deleted with the run.
3. **What a case is scored on.** From its session's `retrieval_log` rows and model replies once its run ended:
   - **Sections:** the sections the knowledge tools returned, in the order first seen, each once. They are stored as
     an ordinary `eval_result` row with the strategy `agentic`, scored at k 3, 5 and 10 like a retrieval ranking, so
     the existing report and per-case results read it unchanged. Recall and precision over all of them are stored
     with the rest.
   - **Records:** the record ids the data tools returned, each once, against the case's expected records: recall
     and precision, none when the case expects no records.
   - **The run:** its outcome as the runtime gives it (answered, terminated, asked the user, or ended at the step
     cap or the model-call limit), its model calls and tool calls.
   - **Context size:** the largest prompt of one model call and the total tokens, from the usage the provider
     reports, null when it reports none; and the characters of all tool results, which do not depend on the
     provider.
4. **Storage.** A table `eval_agent_case`, one row per case and run, holds what `eval_result` cannot: the session,
   the outcome, the reason of a failure, the counts, the tokens and characters, the records and their metrics, and
   the all-sections metrics. `eval_result` and the retrieval reads do not change.
5. **A failed case.** When the case's run ends with an error (a model service error, or the unexpected-error notice),
   its `eval_agent_case` row records the outcome `FAILED` and the reason, it has no `eval_result` row, and the run
   goes on to the next case. The means leave it out and the report counts the failures, so a failed case is never read
   as one with no evidence. A case in which a tool broke (`TOOL_ERROR`) and did not work again is `FAILED` too,
   although its agent went on and answered: a service that was down would otherwise read as evidence not found, where
   it fails a retrieval run. A failure outside one case (the rebuild of the keyword index, reading the run's inputs,
   storing a result) still fails the run.
6. **Stop.** A stop is passed to the running case's agent run, as the chat's Stop is; that case is not stored, its
   session is deleted, and the run ends `STOPPED`.
7. **Once per case.** Each case is asked once; the report gives 95% intervals over the cases, as the Hybrid report
   does. Repeats come with answer evaluation.
8. **The limits on dev first.** Before the test run, the 60 dev cases run with ADR 095's limits. If more than 3 of
   them end at the step cap or the model-call limit, the counts and a proposed raise go to the owner before the test
   run. ADR 095 is amended with the dev figures either way.
9. **The agent stays as it was.** While a run asks its cases of an agent, changing or deleting that agent, or changing
   or deleting a knowledge base it lists, is refused with `409`; every case reads the agent and the names of its
   knowledge bases again, so a change would make later cases measure another agent than the run records. Uploads,
   document deletions and re-embeds are not refused, as in a retrieval run: they change what later cases find. The
   agent is free again once the run ends. A run left `RUNNING` by a backend that stopped refuses nothing.

## Trade-offs

- **A model in the loop:** an Agentic run calls the agent's model several times per case (5.7 on average on the
  development cases, and once more to read the case conditions, a call left out of the counts and tokens), so it costs
  money and time, and the same run repeated does not give identical results, unlike a retrieval run. The report states
  the model and the date.
- **Multi-turn cases are measured on their first message:** an agent that rightly asks for the account finds no
  records in such a case, so its record evidence is read apart from the single-turn cases'. The report counts how
  often it asked.
- **The first 10 in the order first seen are not a ranking the agent chose:** they compare Agentic with Hybrid at
  k 10 on equal terms, while the all-sections figures show what it found in the whole run.
- **Hidden sessions hold chat data for evaluation:** they are deleted with their run, and the chat list never shows
  them.
