# ADR 089: An evaluation run records its strategies' settings and rebuilds the keyword index first

- **Status:** Accepted, 2026-12-16. Amends ADR 079 (what a run records, and how it repeats) and ADR 085 (a vacuum
  does not always restore the keyword order).

## Context

Hybrid's counts are about to be measured (ADR 087), which needs runs that can be told apart and compared. Two things
stand in the way.

**A run does not say which counts it used.** They are application settings, and a run stores only the strategy's
name.

**The keyword order shifts with sections that are gone.** BM25 scores use statistics of the whole index, which
still counts deleted, replaced and rolled-back sections for a while. A repeated Hybrid run gave one question of 60
another ranking, most likely for this reason. On a copy of the 813 sections, the first 50 keyword results of the 60
development questions were compared with those of a clean index:

| Before | Questions that differ | After `VACUUM` | After `REINDEX` |
|---|---|---|---|
| 1 section rolled back | 12 | 0 | not tried |
| 100 sections rolled back | 60 | not tried | 0 |
| 300 sections added, then deleted | 60 | 0 | 0 |
| Every section updated, as a re-embed does | 60 | 60 | 0 |
| 200 sections deleted, an older transaction still open | 60 | 60; still 60 once it closed | 60; 0 once it closed |

After a vacuum, a part of the index that still holds live sections can keep counting its deleted ones. A rebuild
reads the stored sections only. Both took about 0.1 s.

## Options considered

- **The counts:** store them with the run, and change them in the application's settings; or let each run choose them,
  which needs request fields, checks and a form for something measured about once.
- **The keyword order:** rebuild the index before each run; vacuum before each run, which is not always enough,
  for example after a re-embed; or describe a manual step, which is easy to forget and leaves no trace.

## Decision

1. **A retrieval strategy reports its settings** as names with whole numbers, none by default. Hybrid reports
   `candidates` and `rerankCandidates`. A run stores those of each of its strategies when it is accepted, and the API
   and the run's page show them. Runs from before have none recorded.
2. **Every run rebuilds the keyword index before its first case** (`REINDEX INDEX chunk_bge_m3_bm25`). When that fails,
   the run fails with the reason. It waits at most 5 seconds for each lock it needs, then fails too.
3. **The counts stay application settings.** Trying others means a restart.

Owner, 2026-12-16.

## Trade-offs

- Uploads, re-embeds and every search, vector searches included, wait while the index is rebuilt. That is about 0.1 s
  for 813 sections and grows with their number. They also wait while the rebuild waits for operations in progress,
  hence the limit of 5 seconds.
- A rebuild that starts in the milliseconds in which a re-embed stores its vectors can deadlock with it. PostgreSQL
  then ends one of the two, which can be repeated.
- A transaction that was open before sections were deleted, such as a database backup, keeps them in the rebuilt
  index, so a run started then can still differ. So does one that writes in another database of the same server.
- Sections changed during a run still shift its later cases.
- Chats search the index as it is: after a re-embed the keyword order can differ from a clean index's until the index
  is merged or rebuilt.
- A setting that is not a whole number would need another shape.
