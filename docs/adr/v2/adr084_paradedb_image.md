# ADR 084: The database runs on ParadeDB 0.27.2 for PostgreSQL 18

- **Status:** Accepted, 2026-12-12.

## Context

Hybrid retrieval needs BM25 keyword search next to the dense search, inside the same database, so both can be
filtered by knowledge base and metadata in SQL. The database image, `pgvector/pgvector:0.8.6-pg18`
(PostgreSQL 18.6 on Debian 12), has pgvector but no keyword index. ParadeDB publishes images of PostgreSQL with
its `pg_search` extension (BM25 indexes) and pgvector, so only the image has to change.

Two ParadeDB versions for PostgreSQL 18 were current on 2026-12-12. Both are built on Debian 13, and both load
`pg_search`, `pg_cron`, and `pg_stat_statements` through their default configuration file:

| Tag | Released | PostgreSQL | pgvector | `pg_search` |
|---|---|---|---|---|
| `0.27.2-pg18` | 2026-12-10, a patch on the 0.27 line (out since 2026-11-19) | 18.7 | 0.8.6 | 0.27.2 |
| `0.28.0-pg18` | 2026-12-08, a new minor version | 18.7 | 0.8.7 | 0.28.0 |

Version 0.28.0 removes two older aggregate functions, renames parts of the extension's index terms, and adds its
own vector type. Its untagged `latest` images moved to PostgreSQL 19.

`pg_search` is licensed AGPL-3.0. The project is MIT.

Measured on the 0.27.2 image before choosing (throwaway containers, 2026-12-12):

- A new database already holds `pg_search`, `vector`, and `pg_stat_statements`, two views of the last in
  `public`, and the schemas `paradedb` and `pdb`; the first start also creates a database `paradedb`. The
  migrations still treat it as empty: they apply every version from the first and record no baseline. The full
  backend suite passes on it.
- On a new volume only, the first-start script also sizes memory and parallel workers to the machine (for
  example `shared_buffers` at a quarter of its memory). A volume created by the previous image keeps
  PostgreSQL's defaults. The script skips this when `PDB_TUNE` is `false`.
- A vector-search test failed once on the new image and passed when repeated. The cause is not the image: rows
  that tests insert are rolled back but stay in the vector index until it is vacuumed, and enough of them near a
  test's query end its filtered scan early. The same failure was reproduced on the previous image, and the test
  now uses a query that no other test's rows come near.
- The default configuration file is written only when a database directory is created. On a volume created by
  the previous image, `pg_search` is not preloaded, and `CREATE EXTENSION pg_search` fails.
- Preloading `pg_search` alone breaks the first start of a new volume: the image's first-start script creates
  `pg_cron`, which loads only when preloaded.
- Moving from Debian 12 to 13 changes the C library's collation version from 2.36 to 2.41. A database created by
  the previous image then logs a collation version mismatch on every connection until its text indexes are
  rebuilt and its recorded version refreshed.

## Options considered

- **Image:** `paradedb/paradedb:0.27.2-pg18`, or `paradedb/paradedb:0.28.0-pg18`.
- **Existing databases:** keep the data volume and rebuild its indexes once; dump the old database and restore it
  into a new volume; or start from an empty volume.

## Decision

1. **The database image is `paradedb/paradedb:0.27.2-pg18`**, pinned by its full version tag. It keeps the
   pgvector version in use (0.8.6), so `pg_search` and the operating system are the only new parts, and its line
   has had three weeks and two patches. Moving to 0.28 later is a tag change and a run of the tests.
2. **The licence is accepted.** `pg_search` runs unmodified, as a separate database container; the project
   distributes no ParadeDB code and links none into its own.
3. **The Compose file starts PostgreSQL with the image's own preload list on the command line**,
   `shared_preload_libraries=pg_search,pg_cron,pg_stat_statements`, so every volume, new or created by the
   previous image, loads `pg_search`, and the image's first-start script still works. The project uses neither
   `pg_cron` nor `pg_stat_statements`.
4. **Automatic tuning is off** (`PDB_TUNE: "false"`), so a new volume runs with the same PostgreSQL defaults as a
   moved one, and the tests run with the settings existing installs have.
5. **An existing volume is kept and moved over once.** The PostgreSQL major version is the same, so the data
   directory is reused. After the first start on the new image, with the backend stopped, each database (the
   project's, `postgres`, and `template1`) has its indexes on text rebuilt and its collation version refreshed
   (`ALTER DATABASE … REFRESH COLLATION VERSION`). Only indexes whose keys sort by the operating system's rules
   are rebuilt, and every partial index, since its condition may compare text: the vector index does not depend
   on them, and rebuilding it would give a new random graph and could change what an approximate search
   returns. The step stops at the first failed rebuild, before the version is refreshed, so the warning stays
   until it succeeds. It is documented with the database settings and in the upgrade notes.
6. **No migration creates `pg_search` in this change.** The migration that first needs it, for the keyword
   index, creates it with `IF NOT EXISTS`, so new and moved volumes end the same.

## Trade-offs

- The image is about 1.6 GB on disk, against about 0.6 GB before.
- Moving a volume back to the previous image after the step is not supported: its collation version is then
  newer than that image's library.
- A volume moved without the step keeps working, but logs a warning on every connection, and its text indexes
  may order differently from the new library until rebuilt.
- Two preloaded libraries are unused, and the first start creates an unused `paradedb` database; both are kept
  so the image's own setup is not changed.
- Owner, 2026-12-12.
