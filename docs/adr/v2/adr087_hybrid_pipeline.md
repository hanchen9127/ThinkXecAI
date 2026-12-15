# ADR 087: Hybrid fuses dense and keyword search by rank, then re-ranks the best 30

- **Status:** Accepted, 2026-12-15. The three counts are provisional until they are measured.

## Context

Keyword search (ADR 085) and the re-ranker (ADR 086) exist beside dense search, and Hybrid joins them. Dense
distances and BM25 scores have no common scale, so the two lists cannot be merged by score. The re-ranker judges
best but costs time for every section it reads, so something has to choose what it is given.

How many candidates each stage should pass on can only be measured once the pipeline runs, so it needs values to
start with.

## Options considered

- **Fusion:** reciprocal rank fusion, which uses ranks only; or a weighted sum of normalised scores, which needs
  weights and a normalisation to be measured.
- **What the re-ranker gets:**
  - 50 sections from each search, the best 30 of the fused list re-ranked;
  - 50 from each search, all of them re-ranked, up to 100. Fusion then only breaks ties;
  - 20 from each search, 20 re-ranked: the fastest, and the most likely to miss evidence early.
- **Sections an agent gets (k):** 3, as Naive; 10 for Hybrid only; or 10 for both modes.
- **When a stage fails:** fail the search, or go on without that stage.

## Decision

1. **Reciprocal rank fusion with the constant 60,** the value used when the tokenizers were compared (ADR 085). A
   section scores the sum of `1 / (60 + rank)` over the lists it is in. Equal scores keep the dense list's
   sections before the keyword list's, so the order is always the same.
2. **50 sections from each search, the best 30 of the fused list re-ranked,** as settings
   (`thinkxecai.rag.hybrid.candidates` and `rerank-candidates`, 20 to 100 each). At least 20, so an evaluation run
   at its largest k, 20, can still be filled.
3. **k is 3** (`thinkxecai.rag.hybrid.k`, 1 to 20), so a chat in Hybrid reads as many sections as one in Naive, and
   a difference comes from the method. Evaluation runs choose their own k.
4. **Any stage that fails fails the search,** as ADR 070 has it. A search that finds nothing is not a failure: the
   other one's sections go on. When neither finds any, the result is empty and the re-ranker is not called.
5. **Hybrid can be chosen as soon as it exists,** by an agent and by an evaluation run. Naive stays the default for
   new agents until Hybrid has been measured.

Owner, 2026-12-15.

## Trade-offs

- A relevant section fused below place 30 is lost, however well the re-ranker would have scored it.
- A Hybrid agent with knowledge bases needs the re-ranker, and so an NVIDIA GPU (ADR 086). Without it, its runs end
  with the knowledge-search notice.
- The two searches run one after the other. Keyword search adds little next to embedding the question, and running
  them together would add threads for a small gain.
- The counts are starting points, not results. They are measured on the development split next.
