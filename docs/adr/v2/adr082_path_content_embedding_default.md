# ADR 082: A chunk is embedded from its heading path and section text by default

- **Status:** Accepted, 2026-12-10.

## Context

ADR 081 made the embedding input a setting and set three inputs to measure before the Naive baseline is fixed:
`title`, `title-content`, and `path-content`. Each was measured with everything else unchanged: the benchmark's
five knowledge bases (813 chunks) re-embedded in place with the input, then one retrieval-only run of Naive on
the dev split (60 cases, all measured) at k 3, 5, and 10. The test split was not used, so it stays unseen for
the baseline.

| Input | k | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|---|
| `title` | 3 | 0.032 | 0.028 | 0.072 | 0.039 |
| | 5 | 0.074 | 0.033 | 0.089 | 0.059 |
| | 10 | 0.136 | 0.028 | 0.097 | 0.084 |
| `title-content` | 3 | 0.153 | 0.100 | 0.214 | 0.160 |
| | 5 | 0.208 | 0.077 | 0.229 | 0.183 |
| | 10 | 0.264 | 0.052 | 0.240 | 0.206 |
| `path-content` | 3 | 0.153 | 0.094 | 0.214 | 0.153 |
| | 5 | 0.231 | 0.083 | 0.236 | 0.188 |
| | 10 | 0.299 | 0.058 | 0.251 | 0.217 |

The section text is the large step: recall at 10 roughly doubles and MRR more than doubles over the title alone.
The heading path adds less: equal recall and MRR at k 3, higher at k 5 and 10. By question type at k 10 it helps
multi-hop and tool-use diagnostic questions most, and is slightly behind `title-content` on multi-document and
temporal ones.

## Options considered

- `path-content` as the default.
- `title-content` as the default.
- `title` kept as the default, as in version 1.

## Decision

**`path-content` is the default** of `thinkxecai.embedding.input` (`THINKXECAI_EMBEDDING_INPUT`). It is ahead or
level on recall and MRR at every k measured, and its text carries the headings a section's own text often leaves
out. The setting and the other two inputs stay, as ADR 081 decided, so the comparison can be repeated later.

## Trade-offs

- The lead over `title-content` is a few cases out of 60 and could be noise; it is chosen as the input that is
  never behind on recall, not as a proven improvement.
- **A behaviour change on upgrade:** every knowledge base embedded with `title`, which is all of them before
  this change, fails its searches and refuses uploads until it is re-embedded
  (`POST /knowledge-bases/{kbId}/re-embed`), or until the setting is put back to `title`.
- A section's text makes each embedded text longer than its title: the benchmark's longest is a few hundred
  characters, far inside bge-m3's context, but a very long section would be cut off by Ollama.
- Owner, 2026-12-10.
