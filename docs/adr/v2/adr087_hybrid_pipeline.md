# ADR 087: Hybrid fuses dense and keyword search by rank, then re-ranks the best 30

- **Status:** Accepted, 2026-12-15. Amended by ADR 090: the counts are measured (50, 20, and k 10), the re-ranked order
  is combined with the fused one instead of replacing it, re-ranking can be turned off, and Hybrid is the default mode.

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
- **Scores that vary:** the re-ranker service groups a request's texts into GPU batches differently each time, and a
  score depends on its batch. The same request gave scores up to 0.4% apart, and 2 of 60 questions got another
  ranking when an evaluation run was repeated, which ADR 079 rules out. Over 60 calls with the same 30 texts:

  | Service setting | Texts whose score varied | Time per call |
  |---|---|---|
  | One text per batch | 0 | 272 ms |
  | One tokenizer worker | 3 | 92 ms |
  | Full precision (`float32`) | 11 | 262 ms |

  As it was, about 60 ms. Or keep it so and let rankings differ where scores are nearly equal.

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
6. **The re-ranker scores one text per batch** (`--max-batch-requests=1` in `docker-compose.yml`), so the same
   question and candidates always get the same scores. Afterwards four identical evaluation runs gave the same
   rankings for all 60 questions. Keyword ranks can still change when other data does (ADR 085).

Owner, 2026-12-15.

## Trade-offs

- A relevant section fused below place 30 is lost, however well the re-ranker would have scored it.
- A Hybrid agent with knowledge bases needs the re-ranker, and so an NVIDIA GPU (ADR 086). Without it, its runs end
  with the knowledge-search notice.
- Scoring texts one by one makes a hybrid search about 0.15 s slower (evaluation runs: 0.34 s a question instead of
  0.19 s), grows with the number re-ranked, and makes searches at the same time wait for each other. It replaces
  the GPU times of ADR 086.
- The two searches run one after the other. Keyword search adds little next to embedding the question, and running
  them together would add threads for a small gain.
- The counts are starting points, not results. They are measured on the development split next.
