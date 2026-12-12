# ADR 083: Data tool packs are offered in Agentic mode only

- **Status:** Accepted, 2026-12-12.

## Context

An agent's RAG mode decides how it gets knowledge (ADR 070). Naive and Hybrid run one fixed retrieval with the
user's message before the model thinks, and offer no retrieval tool. Agentic offers retrieval tools and lets the
model plan its own searches. The design planned data tool packs for a later phase: named groups of typed,
read-only tools over structured records, chosen per agent by `allowedToolPacks`. It left open whether the fixed
pipelines get them too.

The choice decides what each mode measures. Agentic differs from the fixed pipelines in two ways: how it
retrieves (planned searches instead of one fixed search) and what it can reach (records as well as documents).
If the fixed pipelines get the packs, the gap between them and Agentic shows only the first. The benchmark's own
baselines retrieve documents only, so a fixed pipeline with record access would no longer be comparable with
them.

## Options considered

- **No packs in the fixed pipelines:** Naive and Hybrid get their fixed retrieval and the agent's version 1
  tools; packs are offered in Agentic only.
- **Packs in every mode:** Naive and Hybrid also get the agent's packs.
- **Per agent, any mode:** packs follow the agent's list whatever its mode, and each evaluation states its packs.

For the first option, two ways to treat packs listed on an agent in a fixed-pipeline mode:

- kept on the agent but not offered;
- refused by validation when the agent is saved.

## Decision

1. **Data tool packs are offered only in Agentic mode.** Naive and Hybrid stay document-retrieval baselines:
   their fixed retrieval and the agent's version 1 tools (`allowedTools`), as now. Their results stay comparable
   with the benchmark's standard baselines, and the gap to Agentic measures what planning and record access add
   together.
2. **Listed packs are kept but not offered.** An agent in Naive or Hybrid mode keeps its `allowedToolPacks`;
   the runtime registers none of their tools. Switching the agent back to Agentic offers them again, with no
   change to the list. The agent form shows the packs as unused in a fixed-pipeline mode. Refusing them
   instead would clear the list at every switch to a fixed-pipeline mode, and it would have to be typed again
   at every switch back.

## Trade-offs

- Once answers are evaluated, Naive and Hybrid are expected to answer few of the questions that need records
  (most tool-use diagnostic and many multi-source cases). That gap is what the baselines are meant to show.
- The value of planned retrieval alone (Agentic against a fixed pipeline with the same tools) is not measured by
  the modes themselves. It can be measured later by running Agentic without packs.
- A fixed-pipeline agent in chat cannot look up records even when its list names packs; the form must make that
  visible so the saved list is not mistaken for active tools.
- Version 1 tools stay in every mode. They do not reach the benchmark's data, and evaluation runs call the
  strategies directly, with no agent and no agent tools.
- Owner, 2026-12-12.
