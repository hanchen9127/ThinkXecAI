# ADR 070: Retrieval strategies and RAG modes, with Naive as the first of each

- **Status:** Accepted, 2026-11-30; amended by ADR 088 (the dense search is exact, without an index scan) and ADR 090 (k is 10)

## Context

Version 2 compares three ways an agent gets knowledge: a fixed dense search before the model is called (Naive), a fixed search that also uses keywords, fusion, and re-ranking (Hybrid), and an agent that searches with its own tools (Agentic). Two things vary independently: how a query becomes ranked sections, and what the runtime does with retrieval in a run (search before the first Think, or give the model tools). Both must be replaceable without touching the agent loop, so a new way of retrieving is one new component.

Version 1 has one search (`RagService.search`: one knowledge base, the 3 sections whose titles are nearest to the query, ADR 024) and one way to use it: `KnowledgeTool`, called by the model.

## Options considered

- **Structure:** two levels, a retrieval strategy (query to ranked sections) and a RAG mode (what the runtime does in a run), each a registry of named Spring beans checked at startup like the chat model registry; one level, a mode that also retrieves; or a mode switch inside the runtime.
- **Several knowledge bases:** one ranking over all of the agent's knowledge bases, keeping the nearest k; or the nearest k of each knowledge base.
- **k for Naive:** 3, as in version 1; or 5.
- **Mode names:** a fixed enum of the three names, which a new mode must also edit; or the names the registered modes give.
- **The knowledge tool:** kept for Naive as well; or no longer offered in any mode, with Agentic getting its own retrieval tools later.

## Decision

Two levels, each a registry built from the application's beans at startup. A duplicate name, or a mode that uses a strategy no registered strategy provides, stops startup:

- A **retrieval strategy** has a name and turns a request (query, knowledge-base ids, an optional metadata filter, k) into ranked sections. Each section carries its ids, section title, document and knowledge-base names, content, rank, and provenance (the rank or score of each stage that found it; for now only the dense rank).
- A **RAG mode** has a name and says, for a run, whether a fixed retrieval runs before the first Think and with which strategy, which retrieval tools the model gets, and its part of the runtime instructions.

The first strategy is **Naive**: version 1's dense search (L2 on unit vectors, strict-order iterative scan, ADR 024), now over all requested knowledge bases in one query, ranked as one list, keeping the nearest k. k is 3, as in version 1, and is a setting, so the measured baseline can change it. The metadata filter is part of the request but not yet applied; front matter brings the fields it filters on.

The first mode is **Naive**: one fixed retrieval with the text of the user message the run answers, over the agent's existing knowledge bases, before the first Think; its results reach the model as ADR 069 describes; no retrieval tool. Until agents have a mode setting, every agent runs as Naive. A mode's name is a string the mode itself gives, not a fixed list in the code: the registered modes are the valid names, so a new mode is one new bean, and Hybrid and Agentic can be chosen only once they exist. Names are upper case (`NAIVE`).

`KnowledgeTool` is no longer offered in any mode, and the tool list (`GET /tools`) no longer names it. Stored calls to it in older chats stay readable.

A retrieval that fails (the embedding service fails or times out, ADR 036) is never replaced by another strategy's results: the run ends before any model call with the notice "The agent could not finish this request: knowledge search is not available." (ADR 043's form).

A test registers a strategy of its own and runs it through the same runtime, so a new strategy is shown to need no change to the runtime.

Owner, 2026-11-30 (the two levels, the knowledge tool, and the failure rule were set on 2026-11-11 with the plan for version 2; the ranking, k, and registry names on 2026-11-30).

## Trade-offs

- Every agent now searches its knowledge bases before every answer, also for "thanks" or a question its tools answer, which adds one embedding call and one query per run. The model can no longer choose not to search, or search again with a better query; that is what Agentic mode is for.
- One ranking over several knowledge bases can fill all 3 places from one knowledge base. That is intended (the nearest sections win), but a knowledge base whose titles are worded differently can be crowded out.
- Ranking still uses section titles only, as in version 1. What a section's embedding is made from is measured before the baseline is fixed.
- A stored mode name is not checked by the compiler: once agents store a mode, startup checks that every stored name is registered, so a removed mode cannot leave an agent that fails at run time.
- An agent of version 1 that relied on the model choosing one knowledge base for a question now gets sections from all of them.
