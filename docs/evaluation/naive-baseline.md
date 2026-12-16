# Naive baseline on the test split

The reference figures that later retrieval strategies are compared against. Measured on 2026-12-12, after
the decisions on the embedding input ([ADR 082](../adr/v2/adr082_path_content_embedding_default.md)) and on
the tools of the fixed-pipeline modes ([ADR 083](../adr/v2/adr083_fixed_pipeline_tools.md)). The choices
before it were made on the dev split only, so the test split was not seen by any of them.

## Setup

- **Strategy:** Naive: dense retrieval only, bge-m3 embeddings, nearest first, over all five knowledge bases as
  one list, with no metadata filter.
- **Embedding input:** `path-content` (a section's heading path, a blank line, and its text).
- **Corpus:** the benchmark's five knowledge bases, 813 sections.
- **Cases:** the test split, 240 cases; 239 measured. One simple-retrieval case has no evidence aligned to a
  section, so it is retrieved but not scored; the tables count measured cases only.
- **Run:** retrieval only, with no model answer, so repeating it on the same embeddings gives the same
  figures. Each case is retrieved once at k 10 and scored at k 3, 5, and 10. Each figure is the mean over
  the measured cases, as the report stores it (4 decimals).
- **What counts as found:** a case's relevant sections are those its document evidence aligned to; another
  section of the same document is a miss. Only document evidence is scored: evidence that points at
  records is not part of a retrieval-only run.

## Overall

| k | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|
| 3 | 0.1927 | 0.1130 | 0.2245 | 0.1739 |
| 5 | 0.2583 | 0.0921 | 0.2476 | 0.2031 |
| 10 | 0.3870 | 0.0703 | 0.2666 | 0.2524 |

## By question type

### k = 3

| Question type | Measured | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|---|
| Simple retrieval | 55 | 0.3273 | 0.1091 | 0.2030 | 0.2348 |
| Multi-document | 40 | 0.3000 | 0.1917 | 0.4292 | 0.3089 |
| Multi-hop | 48 | 0.0938 | 0.0625 | 0.1042 | 0.0800 |
| Temporal / versioned | 20 | 0.1517 | 0.1500 | 0.3000 | 0.1724 |
| Tool-use diagnostic | 20 | 0.1375 | 0.1333 | 0.2750 | 0.1592 |
| Multi-source | 56 | 0.1033 | 0.0833 | 0.1577 | 0.1039 |

### k = 5

| Question type | Measured | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|---|
| Simple retrieval | 55 | 0.4182 | 0.0836 | 0.2230 | 0.2716 |
| Multi-document | 40 | 0.3625 | 0.1400 | 0.4517 | 0.3406 |
| Multi-hop | 48 | 0.1667 | 0.0625 | 0.1302 | 0.1137 |
| Temporal / versioned | 20 | 0.1767 | 0.1100 | 0.3200 | 0.1810 |
| Tool-use diagnostic | 20 | 0.2125 | 0.1200 | 0.3000 | 0.1905 |
| Multi-source | 56 | 0.1509 | 0.0750 | 0.1818 | 0.1266 |

### k = 10

| Question type | Measured | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|---|
| Simple retrieval | 55 | 0.6000 | 0.0600 | 0.2491 | 0.3322 |
| Multi-document | 40 | 0.5125 | 0.1000 | 0.4755 | 0.3999 |
| Multi-hop | 48 | 0.3125 | 0.0583 | 0.1435 | 0.1688 |
| Temporal / versioned | 20 | 0.2800 | 0.0950 | 0.3450 | 0.2352 |
| Tool-use diagnostic | 20 | 0.2292 | 0.0650 | 0.3000 | 0.1954 |
| Multi-source | 56 | 0.2467 | 0.0625 | 0.2002 | 0.1669 |

## Reading the figures

- At k 3, which is what a Naive agent received when this was measured (10 since ADR 090), under a fifth of the
  evidence is found (recall 0.1927).
- By recall at k 10, simple retrieval (0.6000) and multi-document (0.5125) questions are highest, and tool-use
  diagnostic (0.2292) and multi-source (0.2467) lowest. The order depends on the metric: by MRR,
  multi-document, temporal, and tool-use diagnostic questions put their first relevant section higher than
  simple retrieval does, at every k.
- These figures describe document search only. Record evidence is not scored here, so they say nothing about
  record access; it is measured once Agentic mode and answer evaluation exist (ADR 083).
- The test figures are higher than the dev figures in ADR 082 (recall at 10: 0.3870 against 0.299). The test
  split has about four times as many measured cases (239 against 60). The gap is not explained here: the two
  splits can differ by chance and in their mix of question types.
