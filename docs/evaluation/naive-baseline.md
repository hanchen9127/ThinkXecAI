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
- **Cases:** the test split, 240 cases; 239 measured. One case has no evidence aligned to a section, so it is
  retrieved but not scored.
- **Run:** retrieval only, with no model answer, so repeating it gives the same figures. Each case is
  retrieved once at k 10 and scored at k 3, 5, and 10. Each figure is the mean over the measured cases.
- **What counts as found:** a case's relevant sections are those its document evidence aligned to; another
  section of the same document is a miss.

## Overall

| k | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|
| 3 | 0.193 | 0.113 | 0.225 | 0.174 |
| 5 | 0.258 | 0.092 | 0.248 | 0.203 |
| 10 | 0.387 | 0.070 | 0.267 | 0.252 |

## By question type

### k = 3

| Question type | Measured | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|---|
| Simple retrieval | 55 | 0.327 | 0.109 | 0.203 | 0.235 |
| Multi-document | 40 | 0.300 | 0.192 | 0.429 | 0.309 |
| Multi-hop | 48 | 0.094 | 0.062 | 0.104 | 0.080 |
| Temporal / versioned | 20 | 0.152 | 0.150 | 0.300 | 0.172 |
| Tool-use diagnostic | 20 | 0.138 | 0.133 | 0.275 | 0.159 |
| Multi-source | 56 | 0.103 | 0.083 | 0.158 | 0.104 |

### k = 5

| Question type | Measured | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|---|
| Simple retrieval | 55 | 0.418 | 0.084 | 0.223 | 0.272 |
| Multi-document | 40 | 0.362 | 0.140 | 0.452 | 0.341 |
| Multi-hop | 48 | 0.167 | 0.062 | 0.130 | 0.114 |
| Temporal / versioned | 20 | 0.177 | 0.110 | 0.320 | 0.181 |
| Tool-use diagnostic | 20 | 0.212 | 0.120 | 0.300 | 0.191 |
| Multi-source | 56 | 0.151 | 0.075 | 0.182 | 0.127 |

### k = 10

| Question type | Measured | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|---|
| Simple retrieval | 55 | 0.600 | 0.060 | 0.249 | 0.332 |
| Multi-document | 40 | 0.512 | 0.100 | 0.475 | 0.400 |
| Multi-hop | 48 | 0.312 | 0.058 | 0.143 | 0.169 |
| Temporal / versioned | 20 | 0.280 | 0.095 | 0.345 | 0.235 |
| Tool-use diagnostic | 20 | 0.229 | 0.065 | 0.300 | 0.195 |
| Multi-source | 56 | 0.247 | 0.062 | 0.200 | 0.167 |

## Reading the figures

- At k 3, which is what a Naive agent receives, under a fifth of the evidence is found.
- Simple retrieval and multi-document questions do best. Multi-hop, multi-source, and tool-use diagnostic
  questions do worst: they need several pieces of evidence, or records that a document search cannot reach
  (ADR 083).
- The test figures are higher than the dev figures in ADR 082 (recall at 10: 0.387 against 0.299). The dev
  split has 60 cases, so the gap is mostly sampling; the test figures, over four times as many cases, are the
  estimate to compare against.
