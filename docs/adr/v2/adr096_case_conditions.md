# ADR 096: Case conditions are read from each message by an extraction call and kept in a change log; ask_user ends a run waiting for the user

- **Status:** Accepted, 2026-12-19

## Context

An Agentic run (ADR 095) starts from the chat history alone. The account, environment and object ids a user gave
in an earlier message have to be found again in that history, and nothing stops the model from using an id the user
gave for the old environment after they switched. The approach was set on 2026-11-24: the values are kept per chat
session as typed conditions, merged turn by turn and stated at the start of each run; a new value is a correction;
when the account or environment changes, ids the user did not repeat in that message are dropped and the model
queries again; and asking the user is a structured tool call after which the run ends waiting for the reply. This
ADR decides who reads the values from a message, where they are kept, which fields there are, and how a waiting run
is recorded.

180 of the benchmark's 300 cases need the user to supply facts over 2 to 4 turns. A run has no table of its own: its
outcome reaches the chat as an assistant message (ADR 043), and `terminate` ends a run after the reply's other tool
calls have run (ADR 045).

## Options considered

- **Who reads the values:** a separate extraction call before each run, merged by code; the agent's model calling a
  `set_conditions` tool; the arguments of the data tool calls that succeeded.
- **Where they are kept:** a change-log table, one row per value set or cleared; a JSON column on the session with
  the current values; each user message's metadata, folded in order on every run.
- **Fields:** account, environment and object ids; those plus the time the question is about and the API version.
- **Where the fields come from:** declared by each data tool pack; fixed in core code.
- **A waiting run:** a new run outcome with the question saved as the assistant message; also a waiting state on
  the session.
- **When extraction fails:** go on with the conditions so far; end the run with a notice.

## Decision

1. **Fields.** A data tool pack declares its condition fields: scope fields (for the payment platform pack, the
   account and the environment, with the environment's allowed values) and id kinds (its object ids). An Agentic
   agent's fields are those of its packs, plus two that every Agentic agent has: the time the question is about and
   the API version. Symptoms, goals and other facts stay in the chat text. Naive and Hybrid have no conditions.
2. **An extraction call before each Agentic run.** It is made with the agent's model and no tools, on the new user
   message, the current conditions and the field list, and returns JSON: the values the message gives, by field. It
   is not one of the run's model calls (ADR 095). Code checks each value (a known field, non-blank, at most 200
   characters with no control character, an allowed value where the pack lists them, at most 20 ids of a kind) and
   drops the rest.
3. **Merging is code.** A value for a field that had another is a correction. A changed scope field clears every id
   the same message did not repeat. Ids add up per kind; the time and the API version have one value each.
4. **A change log.** `condition_extraction` holds one row per user message read: the session, the message, when,
   and whether the reading succeeded. `session_condition` holds that reading's changes in order, one row per value
   set or cleared: the field, its kind, the value, set or cleared, and the value a correction replaced. The current
   conditions are the rows replayed in order. Deleting the session deletes them; deleting a user message deletes its
   reading, so what that message gave is undone and an id it cleared comes back. A value a later message only
   repeated goes too, since a repeat stores nothing, and a later correction still names the value it replaced.
5. **Stated at the start of each run.** The system message lists the current conditions and marks what this message
   corrected or cleared. After a scope change it tells the model to query again under the new conditions and not to
   use the cleared ids.
6. **When extraction fails** (the model fails, or its JSON does not parse), the reading is stored as failed with no
   changes, the run starts with the conditions so far, and the failure is logged and shown on the question's band.
7. **`ask_user`.** An Agentic tool with the missing fields (names, typed fields or not) and the question. Like
   `terminate`, it ends the run after the reply's other calls have run, so the model can make the queries it can and
   ask in the same step. The run ends with the outcome `ASKED_USER`; the question is saved as the assistant's reply,
   with the missing fields in the message's metadata. It counts as one tool call. The user's reply is an ordinary
   message that starts a new run with the merged conditions; no waiting state is kept anywhere else.
8. **Shown in the chat.** The question's band shows the conditions the run started with, with corrected and cleared
   values marked; the `ask_user` question shows as the reply.

## Trade-offs

- Each Agentic run costs one model call more. The call is short (one message and the field list), and it is outside
  the run's limit, so the budget's numbers do not change.
- The extraction model can miss a value or read one wrongly. The chat history still holds the message, the trace
  shows what was read, and the change log shows which message set each value.
- The scope rule clears an id the user meant to keep under the new account or environment unless they repeat it.
  The model is told which ids were cleared, so it can ask.
- Ids add up and are never cleared by being left out, only by a scope change. A long session can collect ids the
  user no longer cares about; they are stated, not used by any rule.
- A run waiting for the user has no state of its own: the last assistant message is the question. An evaluation run
  that ends asking has the question as its reply; the simulated user that answers it is Phase 19.
