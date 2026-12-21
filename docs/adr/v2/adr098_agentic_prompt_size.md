# ADR 098: An Agentic run's tools send only what the model can use

- **Status:** Accepted, 2026-12-21; measured the same day (see the end)

## Context

A model keeps nothing between calls, so every call of an Agentic run sends the whole run again: the instructions, the
definitions of the tools it offers, and every tool result so far. Over 120 evaluation cases (`deepseek-chat`, ADR 097)
a case used 104,766 tokens on average, 99% of them prompt, in 6.0 model calls.

About 41% of the prompt tokens were the 7,029 a call starts with, before anything is found. The definitions of the data
tool pack's 20 tools are the largest part of that, estimated from their length at 2,800 to 4,900 tokens a call. All but
one of these tools need an account and its environment (ADR 094), which most of the cases had not given.

The other 59% were tool results. Of a search result, 42% was section text; the rest was ids, names and paths, with the
document's repeated for each of its sections. 28% of the sections a search returned had been returned earlier in the
same run. A list of documents carried each one's whole front matter, about 13,600 characters a list.

## Options considered

- **A section's fields:** each document once and no field said twice; the same with short ids in place of UUIDs;
  unchanged.
- **A listed document's metadata:** the fields the tools can filter by, with the title; the whole front matter.
- **A section returned before in the run:** a reference to it; its whole text again.
- **A pack's tools:** offered once the conditions they require are known; always offered with shorter definitions;
  unchanged.

## Decision

1. **Each document once per result.** A search, a neighbours read and a document read name each document once, under a
   number, and each section refers to it. A section carries its id, that number, its heading path and its text. The
   title is the last heading of the path and the rank is the order, so neither is sent apart.
2. **A list says what can be filtered.** `listDocuments` gives each document's title, type, effective dates, API
   versions and error codes. `readDocument` still gives the whole front matter.
3. **A repeat is a reference.** A section whose text an earlier call of the same run returned comes back in its place
   with its id, document and heading path, marked as already returned, without its text. The run's memory drops nothing
   while it runs, so the model still has the text. Only the current run counts: what an earlier run of the chat
   returned may no longer be in memory.
4. **A pack tool waits for the scope it requires.** A tool whose required arguments include scope fields of the case
   conditions (ADR 096) is offered only when the run starts with a value for each. A tool that requires none is always
   offered. The system message says that record tools are waiting and which fields they wait for. When the message
   could not be read for conditions, every tool is offered.
5. **What is found does not change.** The sections, their order, the retrieval log and the evaluation's scores are as
   before; only the text the model gets is shorter.

This amends ADR 094: its tools are no longer all offered on every call.

## Trade-offs

- The model must look a section's document up by number, and look back for a section already returned.
- To learn a listed document's other metadata, such as what it supersedes, the model must read the document.
- Waiting saves nothing once the account is known, so its gain is large in a first message without one and none in most
  later runs.
- Only stored conditions count, not the chat's text. When the extraction misses an account the message gives, the run
  cannot query records and asks for the account again. So does the next run after an extraction that failed, or after
  the agent was switched to Agentic, for an account an earlier message gave; and a run whose account is written only in
  the agent's system prompt asks for it once a chat. Offering every tool while an earlier message is unread, or reading
  it again, was left out because failed extractions are rare (none in the 60 dev cases); the system message tells the
  model to ask even if an earlier message gave the value. Owner, 2026-12-21.
- Short ids would save about 6% more. They need a map kept per run, and an id from an earlier run could then name
  another section.
- Shorter definitions would save in every chat; they remain possible later.
- Owner, 2026-12-21.

## Measured, 2026-12-21

The 60 dev cases were asked once each before and after the change, of the same agent on `deepseek-chat`. Differences are
per case, with 95% bootstrap intervals.

| Mean per case                     | Before | After  | Difference               |
|-----------------------------------|--------|--------|--------------------------|
| Total tokens                      | 93,134 | 57,731 | -38% (-47% to -27%)      |
| First prompt, tokens              | 7,027  | 2,717  | -4,310                   |
| Tool results, characters          | 37,014 | 26,284 | -29% (-40% to -18%)      |
| Model calls                       | 5.7    | 5.9    | +0.2 (-0.3 to +0.7)      |
| Tool calls                        | 9.8    | 9.7    | -0.1 (-1.2 to +0.9)      |
| Recall over all sections returned | 0.872  | 0.867  | -0.006 (-0.053 to 0.036) |
| Recall at 10                      | 0.443  | 0.399  | -0.044 (-0.111 to 0.017) |

- **The saving:** 5.59 million tokens became 3.46 million. About 1.5 of the 2.1 million came from pack tools that waited:
  none of these cases began with both the account and the environment. The shorter results gave the rest. A chat whose
  account is known saves only the second part.
- **Evidence:** no loss is shown, but one run of 60 cases cannot rule out a small one, up to about 5 points over all
  sections and 11 at 10.
- **References:** 2 of 500 searches and reads returned nothing but references, so the model seldom fetched only what it
  already had.
- **Behaviour:** the agent asked the user in 34 cases, 46 before, and answered in 26, 14 before. One case used all 12
  model calls and still answered; none failed.
