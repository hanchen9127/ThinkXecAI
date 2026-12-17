# ADR 092: The benchmark's records are typed tables in a schema of their own

- **Status:** Accepted, 2026-12-17 (amends 077: the import also reads records, and holds one release's records at a time)

## Context

More than half of the benchmark's questions need more than documents. They ask about one account's payments, subscriptions, webhook deliveries or API requests, and the planned Agentic mode answers them with typed, read-only data tools (ADR 083). ThinkXecAI imports the benchmark's documents and questions only (ADR 077), so those tools have nothing to read.

A release holds its records in one SQLite file (accounts, payments, webhooks and the like) and four JSON Lines files (API requests, usage, delivery attempts, incidents), about 184,000 rows. It also holds an audit journal that tells what really happened in every case. The release forbids showing it to an agent, and the SQLite file contains a copy of it.

The records hold the last state only, while each question is set at an earlier time. A tool that shows the last state would tell the model the future.

## Options considered

- **Storage:** typed tables in a PostgreSQL schema of their own; one generic table with each record as JSON; or no copy, the tools reading the release's files.
- **The state at an earlier time:** worked out from each record's own timestamps; a status history built from the audit journal during the import; or the last state as it is.
- **Another release:** refused while one release's records are stored; its records replace them; or every release is kept, each row naming its own.
- **The name** in code and schema: one that says what the data is, or the benchmark's own.

## Decision

**Typed tables.** The schema `payment_platform` has one table for each kind of record, with typed columns. Both kinds of source file are loaded into it, so every tool queries the same way. The SQLite file is read during the import only.

**An allow-list says what is imported.** It names each table and column. The audit journal is never read, neither its own file nor its copy in the SQLite file. The simulator's own tables, and the scenario ids on runtime rows, which would link a record to its question, are left out. A table or column that the list does not name is not imported.

**The existing import loads them.** `POST /api/benchmark/import` checks the record files against the release manifest's hashes, as it checks every file it reads. A release imported before this change gets its records when it is imported again.

**One release at a time.** While one release's records are stored, importing another release is refused with `409`, before anything of it is created. Two releases can hold the same account ids, and a tool in a chat could not tell which one to read.

**The state at an earlier time comes from the record's own timestamps.** A record created after that time does not exist yet. A change that has its own timestamp, such as an invoice's payment or a subscription's cancellation, is undone when it came later, and a delivery's state comes from the attempts made until then. Where the timestamps do not give the earlier state, the tool says that it is not known; it never shows the later one in its place. The data tools apply these rules when they read; the tables keep the records as the release has them.

**The name** is `payment_platform`, for the schema and for the tool pack that will read it.

Owner, 2026-12-17.

## Trade-offs

- Typed tables need a long migration, and other data would need its own tables. The data tools are written for this data in any case. With JSON, a misspelled field reads as null: an invoice paid later, or one whose field name is wrong, would both look open. A typed column makes that an error, and a wrong value fails the import instead of a later query.
- Some earlier states stay unknown, such as an endpoint's status before it was restricted. The audit journal might give more of them, but an answer would then rest on data that the benchmark hides from agents. In the records that the benchmark's questions rest on, no such case was found.
- Every data tool must apply the time rules, so each kind of record needs tests for them.
- Importing another release means clearing the stored records by hand first. Keeping several would need a release column on every table and a way for an agent to choose one.
- The tables have no foreign keys between them: a release may hold a record that points at one it does not have, and the tables keep it as it is.
- The SQLite driver becomes a dependency of the backend, for the import alone.
- The records are copied, so the database grows, but the release's folder is needed only during an import.
