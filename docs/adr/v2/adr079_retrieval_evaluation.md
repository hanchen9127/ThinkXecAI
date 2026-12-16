# ADR 079: Retrieval runs score the aligned sections over every knowledge base of the dataset, and repeat exactly

- **Status:** Accepted, 2026-12-08. Amended by ADR 088 (the ids, not an index walk, decide which tied
  sections fall inside k) and ADR 089 (a run also records its strategies' settings, and rebuilds the keyword index
  first).

## Context

The benchmark's cases are stored with their document evidence aligned to ThinkXecAI's chunks (ADR 077). To
make retrieval quality a number, a run asks a retrieval strategy each chosen case's question and compares the
ranked sections it returns with the case's evidence: evidence recall and precision, MRR, and nDCG@k. Retrieval
alone needs no model answer, so a run should give the same numbers every time on an unchanged index; that is
what comparing two kinds of chunk embedding, or two strategies, relies on.

Some evidence did not align (the import lists it), and some cases have record evidence but no document
evidence. The decisions: what counts as a hit, which evidence a case is measured on, what precision divides
by, which knowledge bases a case searches, how k is chosen, what a failing case does to its run, how runs
execute, and whether the report comes now and how it stays repeatable.

## Options considered

- **A hit:** only the chunk a piece of evidence aligned to; any chunk of an evidence document; both, reported
  side by side.
- **The evidence a case is measured on:** its aligned document evidence, a case with none left out and
  counted; all its document evidence, unaligned pieces counting as never found; only fully aligned cases.
- **Precision's denominator:** the sections returned; k.
- **What a case searches:** every knowledge base of its dataset; only the knowledge bases its evidence comes
  from.
- **k:** one per run; a list per run, each case retrieved once at the largest and scored at every k.
- **A failing case:** the run fails with the reason and has no report; the case is recorded as failed, left
  out, and the run continues.
- **Execution:** an executor of their own, one run at a time, runs and imports excluding each other; the chat
  runs' executor, several runs at once.
- **The report:** now, built to repeat; now, without recording what the run measured; later, with the
  evaluation screens.

## Decision

**A hit is the aligned chunk.** A piece of evidence names a section, and the import aligned it to one chunk;
another section of the same document is a miss. Section-level ranking is what a change to the embedding or the
strategy moves.

**A case is measured on its aligned evidence.** Its relevant set is the chunks its document evidence aligned
to. A case whose relevant set is empty, because it has no document evidence or none of it aligned, is left out
of the metrics and counted in the report as not measured. An alignment gap is the import's, not the
strategy's, and the report says how many cases it removed.

**Precision divides by the sections returned.** A search that returns fewer than k sections is not penalised
for the missing ones; with nothing returned, precision is 0.

**A case searches every knowledge base of its dataset.** As an agent would: no case is told where its answer
is, so the score is never helped by the evidence it is scored against.

**A run takes a list of k values.** Each case is retrieved once, at the largest k, and every metric is given at
each k from the top of that ranking. Several values of k cost one run.

**One failing case fails the run.** The run ends failed with the case and the reason, and a failed run has no
report. A finished run therefore always covers every chosen case, and a mismatched embedding identity (ADR 078)
fails it at its first case instead of quietly emptying every result.

**Runs execute on an executor of their own, one at a time.** A run is refused while another runs or an import
runs, and an import is refused while a run runs, so no import changes the knowledge bases under a run. A run
can be stopped; a stopped run keeps the results it finished.

**The report comes now, and it repeats.**
- It is computed only from the stored per-case results (each case's ranked chunk ids and its metric values at
  every k), never by retrieving again, so reading it twice gives the same report.
- The dense search returns sections of equal distance in chunk-id order. Which of several tied sections fall
  inside k is decided by the index walk, which is the same for the same query on the same index.
- Each run records what it measured: the dataset's release id and manifest hash, the strategies, the k values,
  the filters, the embedding identity, and each knowledge base's number of chunks. Two runs that differ can
  then be told apart from two runs over changed knowledge bases or another model.

## Trade-offs

- Section-level hits are strict: a strategy that finds the right document but the neighbouring section scores
  nothing for it.
- Cases whose evidence did not align are not measured, so a report covers fewer cases than the dataset holds;
  the count is in the report.
- A brief failure of the embedding service fails the whole run, which then has to be started again.
- A run waits for an import to finish, and the other way round.
- A run cannot freeze the index; it can only record enough to show that the knowledge bases or the model
  changed since. Repeating a run gives the same numbers only over unchanged knowledge bases and the same model
  digest.
- Owner, 2026-12-08.
