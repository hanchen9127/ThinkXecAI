# ADR 090: Hybrid combines the fused and the re-ranked order, returns 10 sections, and is the default mode

- **Status:** Accepted, 2026-12-16. Amends ADR 087 (the counts, and the final order), ADR 086 (the text the re-ranker
  reads), ADR 070 (Naive's k) and ADR 071 (the default mode).

## Context

ADR 087 left Hybrid's counts and k to be measured. They were measured on the 60 questions of the development split,
over the 813 sections of the evaluation knowledge bases; every run was made twice and gave the same rankings.

**The counts.** Ten combinations of sections from each search and sections re-ranked; five of them, at k 10:

| From each search / re-ranked | Recall | nDCG | MRR | Time per question |
|---|---|---|---|---|
| Naive | 0.299 | 0.217 | 0.251 | 27 ms |
| Hybrid 20 / 20 | 0.388 | 0.243 | 0.246 | 195 ms |
| Hybrid 50 / 20 | 0.401 | 0.243 | 0.241 | 200 ms |
| Hybrid 50 / 30 (ADR 087) | 0.375 | 0.228 | 0.231 | 280 ms |
| Hybrid 50 / 50 | 0.346 | 0.215 | 0.226 | 432 ms |
| Hybrid 100 / 100 | 0.332 | 0.204 | 0.214 | 845 ms |

**The re-ranker made the result worse.** The more sections it ordered, the lower the recall, and the fused list
without it was better than any of these: 0.469 with 20 sections from each search. The service itself was right: it
gives the model's published scores for a reference pair. Two things were wrong around it:

- **It could not tell what a section is about.** It read the title and the text, and 501 of the 813 sections share
  their title with another one. What tells them apart is the headings above, which the embedding already has (ADR 082)
  and the re-ranker did not.
- **Its order replaced the fused one.** It is often unsure here: half of the sections that answer a question
  scored below 0.08 out of 1. Its order then threw away what two searches had agreed on.

## Options considered

- **The re-ranker:** turn it off; give it the heading path; let its order be combined with the fused one; or both
  changes.
- **The counts:** 20, 50 or 100 sections from each search, 20 to 100 re-ranked.
- **k:** 3, 5, 10 or 20. Recall nearly doubles from 3 to 10. Ten sections are about 1,300 to 1,500 characters in
  all, three about 400.
- **The default mode:** Naive, or Hybrid, which needs an NVIDIA GPU while it re-ranks (ADR 086).

Measured with both changes, at k 10:

| Hybrid | Recall | nDCG | MRR | Time per question |
|---|---|---|---|---|
| 50 / 20, both changes | 0.478 | 0.337 | 0.363 | 198 ms |
| 20 / 20, both changes | 0.486 | 0.332 | 0.345 | 200 ms |
| 20, no re-ranking | 0.469 | 0.319 | 0.322 | 31 ms |
| 50, no re-ranking | 0.432 | 0.308 | 0.314 | 32 ms |

More text for the re-ranker did not help. With the neighbouring sections, in full or their first sentence, nDCG at 10
changed by −0.014 and −0.016; with the document's type, API versions, effective date and error codes by +0.003; with
both by −0.001. Every 95% interval includes 0.

## Decision

1. **The re-ranker reads the heading path and the text,** written as they are embedded by default: the path joined by
   ` > `, a blank line, the text.
2. **The fused and the re-ranked order are fused again** by reciprocal rank with the constant 60, so each counts the
   same. A tie keeps the fused order. A section keeps its fused score and its re-rank score in the log.
3. **50 sections from each search, the best 20 re-ranked.**
4. **Re-ranking can be turned off:** `rerank-candidates` 0 returns the fused order and needs no re-ranker, so Hybrid
   works without an NVIDIA GPU. `THINKXECAI_HYBRID_RERANK_CANDIDATES` sets it. It is never turned off by a failure.
5. **k is 10 for both modes,** so a chat in Hybrid still reads as many sections as one in Naive.
6. **A new agent gets Hybrid** (`V14`). Stored agents keep their mode.

Owner, 2026-12-16.

## Trade-offs

- **Where there is no NVIDIA GPU, re-ranking has to be turned off by hand.** Otherwise a new agent with knowledge bases
  ends every run with the knowledge-search notice.
- **The re-ranker's own gain is not proven.** Over Naive, recall at 10 rises by 0.18 (95% interval 0.09 to 0.27), and
  over the earlier Hybrid by 0.10 (0.03 to 0.18). Over fusion alone with 20 sections it is 0.01 (−0.06 to 0.08), and
  nDCG 0.02 (−0.02 to 0.06), which can be chance, for about 0.17 s a question.
  *Measured on the test split on 2026-12-17: a gain is shown there, 0.058 of recall at 10 (0.027 to 0.090) over fusion
  alone with 20 sections, and 0.030 (0.006 to 0.054) with 50 ([results](../../evaluation/hybrid-vs-naive.md)).*
- The setup was chosen among many on 60 questions, so its figures are likely a little too good. The test split, not
  looked at here, confirms or corrects them. *Measured on 2026-12-17: the lead over Naive is 0.145 of recall at 10
  (0.104 to 0.188), against 0.18 here.*
- For 13 of the 60 questions the best section that only keyword search found is not among the 20 re-ranked, and so is
  never returned. For one of them it was part of the answer.
- A model reads about three times as much section text per question as with k 3, in Naive too.
- The sum that gives the final order is not logged, and cannot be worked out from the log: it uses ranks among all 20
  re-ranked sections, and the log holds the 10 returned.
