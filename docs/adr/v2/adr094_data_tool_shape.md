# ADR 094: The payment platform's data tools are typed, one per operation, at a time the model may move back

- **Status:** Accepted, 2026-12-18; amended by ADR 098 (a tool is offered once the scope fields it requires are known)

## Context

The benchmark's records are in the schema `payment_platform` (ADR 092). The Agentic mode will read them through a data
tool pack (ADR 083): typed, read-only tools, never SQL. The benchmark names four groups of data tools (accounts,
payments, webhooks, runtime state) and 20 operations under them, such as looking up one payment, listing an
account's API requests, or reading a delivery's attempts. Each question names the operations it needs, and the
answer evaluation will score the tools an agent chose against them.

Four questions shape the tools: how they are cut, which point in time they see, whether old runtime logs stay
visible, and how much one call returns.

Shape. A tool per group takes an `operation` argument and every argument its operations could need, all optional,
so its schema cannot say that looking up a payment needs the payment's id. A tool per kind of record (payments,
refunds, customers) is a lookup when an id is given and a list when it is not; it has fewer tools, but a call that
forgets the id is valid and returns a list, and the operations that are neither a lookup nor a list (a plan's or an
invoice's history, usage over a window, the service status) still need tools of their own. A tool per operation
has exact arguments; it costs a few hundred tokens of tool descriptions more per model call than a tool per kind
of record.

Time. A run has a clock: the real time in a chat, the question's time in an evaluation (ADR 073). A chat question
about an earlier day would see today's state if the clock were the only time a tool could use.

Retention. On the platform, an account's runtime logs (API requests, usage, delivery attempts) can be read back
only for a period that depends on its plan. The records keep older logs; an agent that sees them answers questions
about that limit wrongly. The periods are a rule of the platform; the records do not hold them.

Size. One account can make over a thousand API requests on a bad day. One request is about 150 tokens as JSON.

## Options considered

- **Shape:** one tool per operation (20); one per kind of record (about 13); one per group with an `operation`
  argument (4).
- **Time:** the run clock only; or an optional earlier time given by the model, never later than the run clock.
- **Retention:** applied; or not applied. If applied, the periods from a setting that fails visibly when a plan has
  no entry; from a setting that applies none when empty; or written in code.
- **Row cap:** 20, 50 or 100 rows; newest or oldest first.

## Decision

1. **One typed tool per operation.** Each of the 20 operations is a tool with its own arguments, the ids it needs
   required by its schema, fixed sets of values (environment, status) as enums, and no other fields allowed. A
   wrong argument is told to the model, which corrects it; it never ends the run. Each tool names its group, so
   the trace and the evaluation can count by group or by operation.
2. **`accountId` and `environment` are required** by every tool that reads an account's records. No tool accepts
   SQL text.
3. **An optional `asOf`, never later than the run clock.** A tool sees the state at `asOf`, or at the run clock
   when it is not given, by the rules of ADR 092. A later time is refused.
4. **Runtime retention is applied.** A runtime operation sees only logs within its account's retention period
   before that time, by the plan the account had at that time. It also sees none that the platform no longer
   kept at the run's own time, by the plan the account has then: the later of the two starts applies, so an
   earlier time never brings back a log already gone (added 2026-12-19, in review). The periods come from the setting
   `THINKXECAI_DATA_TOOLS_RETENTION` (plan name and period), with nothing committed. A runtime operation for an
   account whose plan has no entry fails as a tool error naming the setting, instead of showing every log.
5. **At most 50 rows, newest first.** A list returns the 50 newest records before its time. When more exist, the
   result says `"truncated": true` and the call is stored with the failure kind `TRUNCATED`, so the model narrows
   the window or adds a filter. An empty result is a success: "no records" is evidence.

## Trade-offs

- 20 tool descriptions cost about 2.8k tokens on every model call of an Agentic run that has the pack.
- The model can choose a wrong earlier time; the trace shows the time each call used.
- Runtime lookups do not work until the setting is filled in; the failure says which setting is missing.
- A list larger than 50 rows is seen in parts, through narrower calls; there is no paging.
- Owner, 2026-12-18; the later of the two retention starts, owner, 2026-12-19.
