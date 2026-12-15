# ADR 088: Vector search is exact, without an HNSW index

- **Status:** Accepted, 2026-12-16. Supersedes ADR 003 and ADR 024. Amends ADR 070, ADR 075 and ADR 079, which
  describe the search with the index.

## Context

Vector search has an HNSW index on the sections' embeddings (ADR 003). It is approximate: a search follows links
between neighbouring vectors and reads only part of them, so it can miss a section, even the nearest. PostgreSQL
decides for each search whether to use it or to compare the question with every section of the searched knowledge
bases, from its estimates of the table. Nothing shows which one ran.

The weakness showed as tests that failed at random in CI, with sections missing from a result. Over three runs of
the full suite on a new database, PostgreSQL chose the index for 175 of 354 searches without being told to, and
two of the runs failed. One of them missed the nearest section as CI had.

Outside the tests:

- **Today's data is searched exactly.** With the 813 sections of the evaluation knowledge bases, the exact plan was
  chosen in all 18 combinations of knowledge bases and limits tried.
- **The same index misses sections when it is used.** With the 60 development questions and the index forced, a
  search with limit 3 in the knowledge base of 73 sections differed from the exact result for 4 questions, for
  one of them without the nearest section. With limit 50, between 2 and 17 questions differed, depending on the
  knowledge base.
- **PostgreSQL can switch by itself.** On copies of the data grown to 2,000 and 5,000 sections, half of them in one
  knowledge base, it chose the index for limit 3. Nothing was missed there, in 30 searches on a newly built index.

ADR 024's strict-order scan does not prevent this. It makes a filtered search go on until it has enough sections,
but it cannot find one that no link leads to, and it drops one that is found too late to be returned in order.
Evaluation runs must repeat exactly (ADR 079), and a comparison of strategies must not depend on which plan ran.

An exact search of one knowledge base, limit 50, with the data in memory:

| Sections searched | Median | Slowest of 30 |
|---|---|---|
| 1,000 | 1.5 ms | 3.2 ms |
| 2,500 | 4.4 ms | 7.4 ms |
| 10,000 | 19.3 ms | 25.7 ms |

## Options considered

- **Always exact, without the index:** never misses; the time grows with the sections searched.
- **Keep the index and search it harder** (`hnsw.ef_search` above 40): fast on very large data; fewer misses, but
  not none, and still no say in which plan runs.
- **Make only the tests exact:** the smallest change; real searches could start missing sections as data grows.

## Decision

1. **A migration drops the HNSW index,** so every vector search compares the question with each section of the
   searched knowledge bases that meets the filter. The column stays a `vector`, and the distance stays the same.
2. **The strict-order setting goes too.** It only affects HNSW scans, and the search no longer needs a transaction
   for it.
3. **Sections at the same distance are ordered by id before the limit is applied.** Until now the scan decided
   which of several tied sections were returned, because a second sort key would have kept the index from being
   used.

Owner, 2026-12-16.

## Trade-offs

- The time grows with the number of sections searched, and reading vectors that are not in memory takes longer than
  the times above. By extrapolation, 100,000 sections would take about 0.2 s. If knowledge bases get that large, a later
  migration can add an index again, with a way to see and limit what it misses.
- Results can change where the index was used before, or where sections are tied at the limit.
- Uploads and re-embedding no longer update the HNSW index. It took 23 MB for the 813 sections; a newly built one
  takes about 6.5 MB, so the rest was probably left by earlier updates and deletions.
- An existing database drops its index on the first start with the migration; nothing has to be embedded again.
