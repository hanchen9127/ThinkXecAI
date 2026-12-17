# ADR 068: Schema changes are Flyway migrations, applied at startup

- **Status:** Accepted, 2026-11-28; amended by [ADR 093](adr093_sql_tool_login.md) (`dataBaseTool` no longer connects as the superuser, so it cannot read the migration history)

## Context

Version 1 creates its schema only through `db/init`: three SQL scripts (the ThinkXecAI tables, the e-commerce sample schema, and its seed data) that the PostgreSQL image runs once, on an empty data volume. Version 1 never changed its schema after that, so this was enough.

The next version changes the schema many times: new fields on documents, chunks, and agents, new tables for a retrieval log and for evaluation runs, and new indexes. Under `db/init` alone, an existing database never receives these changes, and the only way to the new schema is to delete the volume. That would also delete stored evaluation results, which take hours of paid model calls to produce and which later results are compared against. Nothing in the database records which schema it holds.

## Options considered

- **Whether to migrate at all:** keep `db/init` and rebuild the database on every schema change, exporting evaluation reports to local files first; or versioned migrations. The owner first leaned to rebuilding, to keep the database simple, then chose migrations once the cost of losing evaluation results was clear; a migration tool adds one history table, not a different schema.
- **Method:** Flyway (plain SQL scripts, forward only, managed by Spring Boot); Liquibase (also managed, with rollbacks and preconditions in YAML or XML, more than this project needs); hand-written versioned scripts with an own runner and version table, which would rebuild Flyway's checksums, locking, and failure handling.
- **When they run:** at backend startup; or as a separate step (the Flyway CLI or a one-off Compose service) before the backend starts, which separates privileges but adds a step every run and every test must remember.
- **The v1 schema:** the first migrations, so the schema has one source; or `db/init` kept for v1 with migrations only for version 2, which splits the schema across two mechanisms.
- **An existing v1 database** (the tables, no migration history): marked automatically at startup as being at the last v1 migration; or refused at startup until a documented baseline is run once by hand.
- **What remains of `db/init`:** nothing; or only `CREATE EXTENSION`, so the migrations need no superuser, at the price of extensions living apart from the schema and never reaching an existing database.

## Decision

Flyway, in the version Spring Boot 3.5.16 manages (11.7.2, with its PostgreSQL module), runs at backend startup, before the application serves requests. A failed migration fails startup.

The three v1 scripts move unchanged into `backend/src/main/resources/db/migration/`, in their current order: `V1` the ThinkXecAI schema (including `CREATE EXTENSION vector`), `V2` the e-commerce schema, `V3` its seed data. Every later schema change is a new script, `V4` on. An applied script is never edited; Flyway's checksum check stops startup when one is.

A non-empty database without a history table is baselined automatically at version 3, then migrated on; an empty one runs from `V1`. Before baselining, a Flyway callback (`db/migration/beforeBaseline.sql`) checks that the last object each v1 script creates exists, and otherwise fails startup without writing any history, so a partly created or unrelated database is never recorded as a v1 one. A script whose name Flyway cannot read also fails startup instead of being skipped. `db/init` and its Compose mount are removed. CI still starts PostgreSQL with `docker compose up`; the tests' Spring context migrates the database the way startup does.

Owner, 2026-11-28. The baseline check and the name check were added after the first review of the pull request.

## Trade-offs

- The backend's database login needs DDL rights, and `CREATE EXTENSION` needs a superuser; version 1 already connects as the superuser, so nothing gets wider. A separate migration login is a candidate if the application login is ever narrowed.
- Automatic baselining recognises a v1 database by the last objects its scripts create, not by a full comparison of the schema. A v1 database that was changed by hand afterwards is still accepted; the database is the owner's own, reachable only on the loopback address (ADR 033), so this is accepted. A database that is refused must be emptied, or completed by hand, before the backend starts.
- Migrations are forward only: undoing a change is a new script, and a mistaken script that has run on the owner's database stays in its history.
- `flyway_schema_history` lives in the `public` schema, so `dataBaseTool`, which connects as the superuser, can read it, as it can the application's other tables (the known limit of ADR 028).
- Flyway 11.7.2 predates PostgreSQL 18: on 18.6 it logs at each start "Flyway upgrade recommended: PostgreSQL 18.6 is newer than this version of Flyway and support has not been tested. The latest supported version of PostgreSQL is 17." (checked 2026-11-28). It migrates, baselines, and validates correctly there, as the migration tests show, so the version stays as Spring Boot manages it; the warning goes away with a Spring Boot upgrade that brings a newer Flyway.
