# ADR 080: A run's report lists each case's result, and hand-written cases wait for answer feedback

- **Status:** Accepted, 2026-12-09.

## Context

A retrieval run stores, per case and strategy, the ranked chunk ids, the case's relevant chunk ids, and each
metric at every k, and its report gives the means (ADR 079). Reading the means does not show which cases a
strategy misses, and comparing two embeddings or two strategies starts from those cases.

ADR 077 gave cases one shape for both sources (`BENCHMARK` and `MANUAL`) and left the API for hand-written cases
to the evaluation screens. A hand-written case is for measuring retrieval on one's own knowledge bases, which
the benchmark cannot do. Their main source is planned later: marking a chat answer as wrong turns it into a
draft case from the question and what was retrieved.

## Options considered

- **Per-case results:** the means only; a per-case list for one strategy and k (each case's metrics, its
  relevant sections, and its ranked sections with the hits marked); that list, which can also be narrowed to
  the cases that found nothing relevant.
- **Hand-written cases:** now, in datasets of their own that list the knowledge bases their runs search; now,
  inside a benchmark dataset; later, with answer feedback.

## Decision

**A report lists each case's result.** For one strategy and k: each case with its metrics, its relevant
sections, and its ranked sections with the hits marked; the list can be narrowed to the cases with recall 0 at
that k. It is read from the stored results, like the means.

**Hand-written cases come with answer feedback, not with the evaluation screens** (amends ADR 077). Nothing in
the benchmark measurements needs them, and building them now means deciding, before any case exists, where
such a case lives, which knowledge bases its runs search, how its evidence is given, and what happens to a case
a run has used. Answer feedback is where such cases come from, so it decides their shape.

## Trade-offs

- The per-case list adds one read to the API, which the screens depend on.
- Until answer feedback is built, retrieval is measured only on the benchmark's cases and knowledge bases.
- Owner, 2026-12-09.
