# ADR 095: An Agentic run has separate limits on model calls and tool calls, and answers when they run out

- **Status:** Accepted, 2026-12-19; amended 2026-12-21 (the limits are kept after the dev check; a call
  that broke may be repeated; see the end)

## Context

In Agentic mode the model decides when to search, read and look up records. A run already stops after 20
Think-Execute steps (ADR 041), but one step can ask for many tool calls, and a model that loops spends all 20 steps
before it answers. The approach was set on 2026-11-24: separate limits on model calls and tool calls per run, a
repeated call refused without running, and the tools withdrawn near the limit so the model answers from what it
has. This ADR fixes the numbers, how a refused or withdrawn call reads, and whether tokens or time are limited too.

The benchmark's questions need at most about 6 documents and 5 record lookups each, in at most 3 hops. A search
finds a document's section; reading its neighbours or the whole document may follow.

## Options considered

- **Limits:** 12 model calls and 30 tool calls; 20 and 40 (model calls as many as the step cap); 8 and 16.
- **Also limited:** nothing more; tokens of context; time.
- **A repeated call:** stored as `REFUSED`; or as a new failure kind `REPEATED`.
- **Where the numbers live:** settings checked at startup; constants in code.

## Decision

1. **12 model calls and 30 tool calls per Agentic run**, as the settings `thinkxecai.rag.agentic.max-model-calls`
   and `thinkxecai.rag.agentic.max-tool-calls`. Startup refuses a model-call limit below 2 or above the 20-step cap,
   and a tool-call limit below 1. The values are provisional: the measurement change checks them on the 60 dev
   questions before the test report, and a change of value amends this ADR. Naive and Hybrid have no budget beyond
   the step cap.
2. **Every tool call counts**, whatever its outcome: one that ran, failed, was refused or repeated, or named
   a tool the run does not offer.
3. **A repeated call is refused without running.** Two calls repeat when they name the same tool and their
   arguments are equal after normalising: object keys in order, null fields dropped, text trimmed. The result is
   stored as `REFUSED` and reads: "This call repeats an earlier call in this run. Use that call's result."
4. **Calls past the tool limit are refused** with `REFUSED`: "This run has used its <n> tool calls. Answer from what
   you have." They are not counted.
5. **The tools are withdrawn near the limit.** The last allowed model call, and every model call after the tool
   limit is reached, is made with no tools, and the system message ends with: "You can make no more tool calls in
   this run. Answer now from what you have found, and say what is still unconfirmed." So an Agentic run that is not
   stopped or failed ends with an answer. If such a call still returns tool calls, none run. At the model-call limit
   the run then ends with the notice "The agent used its <n> model calls without finishing the request."; after
   the tool limit, with model calls left, the model is asked again without tools, remembering only the reply's text.
6. **No token or time limit.** The measurement change reports the context each run saw; a limit can be added from
   those numbers.

## Trade-offs

- A run that needs more than 11 steps of tools ends with a partial answer instead of a complete one. The answer says
  what is unconfirmed, and the dev check shows how often this happens.
- `REFUSED` covers both a safety rule and the budget, so the trace cannot count repeats by kind; the result's text
  and the trajectory scoring (Phase 19) can.
- Normalising does not fill in defaults, so a call that leaves out an optional argument and one that gives its
  default value both run.
- Without a token limit, a run that reads many long documents can fill much of the model's context; the 30-section
  cap on a document and the 50-row cap on a list bound each call.

## Amendment, 2026-12-21: the dev check

The 60 dev cases were asked once each of an Agentic agent on `deepseek-chat` with these limits (ADR 097). None ended at
a limit and none failed, so 12 and 30 are kept.

| Per case          | Mean   | Median | Largest | Limit |
|-------------------|--------|--------|---------|-------|
| Model calls       | 5.7    | 5      | 11      | 12    |
| Tool calls        | 9.8    | 9      | 20      | 30    |
| Largest prompt    | 23,171 | 21,600 | 44,171  | none  |
| Total tokens      | 93,134 | 72,396 | 280,081 | none  |

The check covers a run on a case's first message only: 46 of the 60 runs ended by asking the user, among them all 36 of
the cases with several turns. A run given the facts it asks for will probably make more calls, so the limits are checked
again when a simulated user answers (Phase 19).

## Amendment, 2026-12-21: a call that broke may be repeated

Point 3 refused every repeat, also when the earlier call broke and returned nothing. A service that did not answer once
then stayed out of reach for that call, and an evaluation case could be marked failed for a short outage (ADR 097).

- **A call that ended in `TOOL_ERROR` may be made again** with the same arguments. Each try counts towards the 30 tool
  calls. This holds for chats and evaluation runs.
- **Except when its action may have happened.** A tool can mark a failure as one whose outcome it does not know. Today
  only the email tool does, when Gmail does not answer a send in time (ADR 027): the same email is then not sent again
  in that run.
- **A send whose connection dropped, that was interrupted, or that Gmail answered with a server error (5xx) may be
  repeated.** The tool reports all three as not sent. In rare cases Gmail has already taken the email, and a repeat then
  sends it twice; this is accepted.
- A call with wrong arguments, or one a rule refused, is still not repeated: it would fail in the same way.

The alternatives were to keep refusing every repeat, to never repeat an email, and to allow every repeat. A tool that
stays broken can now use up the run's tool calls, which the limit bounds. Owner, 2026-12-21.
