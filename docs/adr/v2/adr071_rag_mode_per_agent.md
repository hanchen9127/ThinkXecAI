# ADR 071: Each agent stores its RAG mode

- **Status:** Accepted, 2026-12-02; amended by ADR 090 (a new agent gets Hybrid)

## Context

ADR 070 made RAG modes a registry of named beans and gave every run the mode of one backend setting, `thinkxecai.rag.mode`, set to `NAIVE`. Version 2 compares modes per agent: each agent uses one mode, chosen in its configuration, so the same knowledge bases can be asked through Naive, Hybrid, and Agentic side by side. Only Naive exists now; Hybrid and Agentic come later as new beans.

Four things follow from storing the mode: where the default for a new agent lives, how a person learns which modes exist and what each does, what happens to a stored name whose mode is later removed, and how the agent form offers the choice. ADR 070 already settled that the registered names are the valid modes and that startup checks the stored names once agents store one.

## Options considered

- **The global setting:** remove it, so the agent's stored mode is the only source; keep it as the default for new agents, beside the column default; or keep it as an override of every run, for benchmark runs, at the cost of the form not showing what runs.
- **`ragMode` in requests:** optional, with the column default for a new agent (ADR 009), and only a registered name matched exactly; required on create; or optional and matched in any case, stored upper case.
- **The listing (`GET /api/rag-modes`):** each mode's name, a label, and a one-line description, given by the mode itself, as tools give their labels (ADR 065); name and description only; or names only, with the texts kept in the frontend.
- **A new agent's mode in the form:** the listing marks the default, read from the column default; the form takes the first mode listed; or the form chooses none and leaves the field out of the request.
- **The order of the listing:** each mode gives a number; or by name, which puts Agentic before Naive.
- **The form** (chosen per element against drawn options): the field in its own section, at the top of the Knowledge section, or under the model; radio cards, a dropdown, or a segmented control; only the registered modes, the later modes shown disabled, or plain text until a second mode exists; the mode in a profile row, in the profile and the agent list, or as a badge.

## Decision

Each agent stores one mode in `agent.rag_mode` (`TEXT NOT NULL DEFAULT 'NAIVE'`), added by a migration that gives every existing agent `NAIVE`. A run uses the mode its agent stores, read when the run starts; a change applies from the agent's next run, in existing chats too. The setting `thinkxecai.rag.mode` is removed.

`ragMode` is in the agent returned by the API and optional in the create and update requests. A create without it takes the column default; an update without it keeps the stored mode. A sent name must equal a registered mode's name exactly; anything else is code `400` with "ragMode: unknown RAG mode: <name>". The column has no check constraint: the valid names are the registered beans, not a list in SQL.

Each mode gives, besides its name, a `label`, a one-line English `description` of how it gets knowledge, and an `order` (Naive 10; Hybrid and Agentic are expected at 20 and 30). A blank label or description stops startup. `GET /api/rag-modes` lists the registered modes by order, then name, each with `name`, `label`, `description`, and `isDefault`, which is true for the mode the column gives a new agent. The column default is read at startup, so the migration that changes the default (Phase 17) changes the listing with it.

At startup, after the migrations, the column default and every mode stored by an agent must be registered; an unregistered name stops startup, naming it and how many agents store it.

The agent form offers the mode at the top of its Knowledge section, above the knowledge bases it searches, as radio cards with each mode's label and description; it offers only the listed modes, so while Naive is alone it shows one chosen card. A new agent starts with the mode marked default. The knowledge-base field loses its hint, which described Naive; the chosen card says how they are searched. The agent's profile shows the mode in a row after its model, with the description; the agent list does not show it.

Owner, 2026-12-02.

## Trade-offs

- With the setting gone, a benchmark run that compares modes must store each mode on its agents rather than flip one switch; the evaluation (Phase 16) creates or updates agents for that.
- Changing an agent's mode mid-conversation changes how its later answers are found, and the chat does not mark the change; earlier answers in that chat came from the other mode. The retrieval log, a later change, is where a run's mode can be recorded.
- Startup refuses to run while any agent stores a mode that is not registered, so removing a mode needs a migration that moves its agents first. That is intended: an agent never fails at run time over its mode.
- Reading the default from the column couples the listing to the schema: the column's text form (`'NAIVE'::text`) is parsed at startup, and a default that is not a registered mode stops startup like a stored one.
- A mode that wants its own settings (Hybrid's k for each stage, for example) still sets them for the whole backend; per-agent mode settings are not part of this decision.
