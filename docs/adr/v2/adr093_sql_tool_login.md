# ADR 093: The SQL tool has a login that reads only the sample tables

- **Status:** Accepted, 2026-12-17 (amends 028, 030: the tool no longer connects as superuser)

## Context

The optional SQL tool runs a `SELECT` that the model writes. It runs read-only, one statement at a time, on a connection of its own (ADR 028, 030), but that connection uses the application's superuser login. ADR 028 accepted what that leaves open, reading server files, ending other connections and reading the application's own tables, and named a limited account as the next step.

Two things make that step due. The database holds the benchmark's questions with their expected answers (ADR 077), so an agent with this tool could look an answer up. And the benchmark's records are about to be stored there (ADR 092), to be read only through typed tools that limit each query to an account and a time.

## Options considered

- **The tool's reach:** a login of its own that reads only the sample shop tables; or no change, relying on never giving the tool to an agent that is measured.
- **`SET ROLE` on the superuser connection:** no second login, but the query itself can switch back.
- **The login's password:** a new setting in `.env`; a random one set at each startup; or one derived from the database password.
- **Where the login is created:** in a migration, or by the backend at each startup.

## Decision

**A login of its own.** The tool connects as `thinkxecai_sample_reader`, which may read the sample shop tables (`t_*`) and nothing else: no other table, no write, no superuser function. PostgreSQL enforces this, whatever the query says. Everything in ADR 028 and 030 stays: one statement, a read-only transaction, its own connection, the time and size limits.

**The password is derived** from the database password with HMAC-SHA-256, so there is no new setting. Every backend on the same database derives the same one. A random password would lock out the tool of a backend that is already running whenever a second one starts.

**The backend creates the login at startup**, after the migrations: it creates it if missing, and sets its password and its rights on the sample tables each time. A PostgreSQL login belongs to the server, not to one database, so a migration that has already run would not bring it back when a database is restored on another server.

Owner, 2026-12-17, for limiting the tool's login. The password and the creation at startup follow from it.

## Trade-offs

- An agent can no longer query the application's own tables with this tool, which worked before. The tool is described as being for the sample data, and the application's tables are readable through its API.
- The names of other tables and their columns stay visible in PostgreSQL's catalog, which every login can read. Their content is not. This was checked on the project's database image, together with the refusals: other tables, server files, ending the application's connections, other logins' queries, and switching to the superuser.
- A new sample table must be added to the list of tables the login may read.
- Whoever knows the database password can work out this one. They could already read everything.
- The application itself still connects as superuser.
