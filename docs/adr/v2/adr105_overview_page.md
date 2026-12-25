# ADR 105: The app opens on an overview page, read from one summary request, with a flow chart of where to start

- **Status:** Accepted, 2026-12-25

## Context

The app opens on a new chat. To see what exists, a person opens each section in turn: the agents, the chats, the
knowledge bases, and the evaluation pages, where the newest run is found only by opening each dataset. Someone opening
the app for the first time has no sign of what to do first: a chat needs an agent, an agent searches knowledge bases,
and a knowledge base needs documents. An evaluation needs the benchmark imported and an agent to ask.

## Options considered

- **Where the page lives:** at `/`, so the app opens on it; or as one more section, with the app still opening on a
  chat.
- **Where its data comes from:** one summary request; or the lists the sections already read, which takes one
  request per dataset to find the newest run.
- **The flow chart:** steps that show what already exists and mark the next one; or a fixed diagram.
- **Its parts:** agents, chats, knowledge bases and the latest evaluation, each chosen from three looks.

## Decision

**`/` opens an overview page.** It is the first link of the rail, named Overview. The chat keeps its own routes:
`/chat` and `/chat/new` still open a new chat.

**One request reads everything the page shows.** `GET /api/overview` returns, in one transaction that reads one
snapshot (repeatable read), so its counts agree with its lists:

- the agents, with their mode, and a count by mode;
- the five chats changed last, with their agent; evaluation sessions are not chats and are left out;
- each knowledge base with its documents and sections;
- the number of datasets, the newest evaluation run of any dataset, and the newest scoring with its overall figures.

**A flow chart says where to start.** It has two lanes. Chat: knowledge base, documents, agent, chat. Evaluate:
import the benchmark, run, score; it starts at the agent step, since a run asks an agent. Each step shows what exists,
such as "3 made" or "None yet", and opens its section. The first step not yet done, in that order, is marked as next.
Once every step is done, none is marked, and the chart stays as it is. Its state is worked out from the summary's
counts, so the chart needs nothing else.

**The looks** (owner, 2026-12-25): the flow chart in a column beside the summaries, its two lanes running downwards;
every agent as a name tag in its mode's colour, after one bar by mode; the newest chat as a large link to carry on,
with four more below; a table of knowledge bases whose Documents or Sections header shows that column as bars; and
the latest run and scoring on one line each. Each part, when empty, says what is missing and links to where to make
it.

**Mode colours, amending ADR 058** (owner, 2026-12-25, from review). ADR 058 keeps the Think and Execute colours for
the trace's two step kinds. The overview may also use them for RAG modes, on its agent tags and its bar by mode:
Hybrid in Think blue, Agentic in Execute orange, other modes quiet, each tag also naming its mode. They come from one
file, the only exception the look test allows outside the trace. Everything else on the page, such as the next step's
outline and the hovers, uses ink and line colours.

**Amended 2026-12-25 (owner, on the running app).** The first layout sat in a narrow column with small type, and its
hover added an "Open …" label. The owner chose, from four layouts, one after a sample dashboard: an intro saying what
ThinkXecAI is for, with one button for the next step, beside the latest chats; a row of four number tiles (agents,
chats, knowledge bases, evaluation); then the steps as a numbered list with a line each, beside the agents, knowledge
bases and latest evaluation. The page fills the width with larger type, and hovering a step only darkens its border and tints the row, with no label.
The two-lane flow chart is replaced by the numbered list, which keeps its two groups and its next step.

## Trade-offs

- The summary is one more read to keep in step with the sections it summarises; a new section means a new part of it.
- Counting sections reads every knowledge base's chunks; it is a count, and the page is opened rarely.
- The chat is one click further away when the app opens.
- Owner, 2026-12-25.
