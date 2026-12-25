# Configuration

How to configure and run the backend in more detail than the [README](../README.md). The API itself is
described in [API.md](API.md).

## Environment variables

Copy `.env.example` to `.env` in the repository root and fill in real values (never commit `.env`). When
the backend runs on the host, the variables in `.env` must be loaded into its process environment, for
example by your shell, an IDE run configuration, or `direnv`. Docker Compose reads `.env` itself.

### Required

The backend stops at startup if any of these is missing.

| Variable                      | Purpose                                                                    |
|-------------------------------|----------------------------------------------------------------------------|
| `THINKXECAI_DB_PASSWORD`      | PostgreSQL password                                                        |
| `THINKXECAI_DEEPSEEK_API_KEY` | DeepSeek API key (`deepseek-flash`)                                        |
| `THINKXECAI_QWEN_API_KEY`     | Alibaba Cloud Model Studio API key (`qwen3.8-flash`), international site   |

The Qwen key must come from Model Studio's international site (Singapore): the backend calls
`https://dashscope-intl.aliyuncs.com/compatible-mode`, and such keys are refused by the mainland and US
endpoints.

### Optional

| Variable                    | Purpose                                                                                       |
|-----------------------------|-----------------------------------------------------------------------------------------------|
| `THINKXECAI_GEMINI_API_KEY` | Gemini API key (`gemini-3.8-flash`). Without it the backend still starts, and an agent set to Gemini answers that its model is not available. |
| `THINKXECAI_RUN_CLOCK_ZONE` | The zone each run's time is read in, as a zone id such as `Australia/Sydney`. Empty means the backend machine's zone. An invalid zone stops the backend at startup. |
| `THINKXECAI_DATASET_PATH`   | The folder of a benchmark release, the one holding `data/` and `benchmark/` (ADR 077). Read only when a benchmark import starts; empty means an import is refused by name. The backend only reads it. |
| `THINKXECAI_DATA_TOOLS_RETENTION` | How long each plan of the stored benchmark records keeps its runtime logs, for the data tools (ADR 094): `plan=<days>d` pairs separated by commas, such as `basic=7d,pro=30d`, plan names in any case. `get_request`, `list_requests`, `get_delivery_timeline` and `get_usage` return only records within the period of the plan the account had at the tool's time, counted back from it, and within the period of its plan at the run's time, counted back from that, so an earlier time never shows a log the platform no longer keeps. Empty, or without an entry for one of those plans: those four tools fail, naming the plan and this setting. Any other value stops the backend at startup. Set it for the plans of the release you imported; it is not committed. |
| `THINKXECAI_SUPPORT_CORPUS` | The name of the benchmark corpus that holds support cases, as the release names its folder under `data/knowledge/`. A scoring then flags answers resting only on its sections (`onlySupportCases`); empty, it does not measure that. A name that is not a corpus of the scored run's dataset refuses the scoring. Set it for the release you imported; it is not committed. |
| `THINKXECAI_SIMULATED_USER` | The JSON file of the simulated user (ADR 100), as `{"categories": {"<category>": ["<keyword>"]}, "fallback": "<reply>"}`. In a case that holds facts back, when an Agentic agent asks the user, it gives each fact whose category has a keyword in the question, once, else the fallback reply, up to the case's clarification turns. Empty or unusable refuses an agent run that chooses such a case with `400` naming the setting; read when a run starts. In Docker, the file must be inside the container. |
| `THINKXECAI_EMBEDDING_INPUT` | What is embedded for each section (ADR 081): `title`, `title-content` (the title, a blank line, the section text), or `path-content` (the heading path joined by ` > `, a blank line, the section text; the default, ADR 082). Any other value stops the backend at startup. |
| `THINKXECAI_RERANK_BASE_URL` | The address of the [re-ranker](#the-re-ranker); `http://127.0.0.1:8081` by default. Anything but an `http` or `https` address, an empty value included, stops the backend at startup. For a backend run on the host: in Docker, Compose sets it to the `reranker` service. |
| `THINKXECAI_HYBRID_RERANK_CANDIDATES` | How many sections a [Hybrid search](#hybrid-retrieval) re-ranks: 20 by default, 20 to 100, or `0` to search without the re-ranker, for example without an NVIDIA GPU (ADR 090). Any other value stops the backend at startup. Leave it out for the default: set but empty, or not a number, it stops a backend run on the host with a conversion error that does not name it (Docker Compose treats an empty value as unset). |

Set `THINKXECAI_RUN_CLOCK_ZONE` when running in Docker: the backend container runs in UTC, so without it
"today" can be a day off from yours.

Each knowledge base records the input its sections were embedded with. After `THINKXECAI_EMBEDDING_INPUT`
changes, every knowledge base embedded with the earlier input fails its searches and refuses uploads until it
is re-embedded, or its documents are deleted and uploaded again. Leave the variable out, or comment it out, to
use the default: set but empty, it stops the backend at startup when run directly (Docker Compose treats an
empty value as unset).

Gemini is kept but no longer tested against the real API: on the free tier it took 56–109 seconds per
answer.

### Email tool (optional)

Startup never checks these. Until all four Gmail values are set, the tool answers that email is not
configured and names what is missing. See [Gmail setup](#gmail-setup) for how to get them.

| Variable                             | Purpose                                                                    |
|--------------------------------------|----------------------------------------------------------------------------|
| `THINKXECAI_GMAIL_SENDER`            | The Gmail address that sends                                               |
| `THINKXECAI_GMAIL_CLIENT_ID`         | OAuth client ID                                                            |
| `THINKXECAI_GMAIL_CLIENT_SECRET`     | OAuth client secret                                                        |
| `THINKXECAI_GMAIL_REFRESH_TOKEN`     | Refresh token granted the `gmail.send` scope                               |
| `THINKXECAI_MAIL_ALLOWED_RECIPIENTS` | Comma-separated addresses the tool may send to; empty means no email is sent |

## Data sent to model providers

Messages, sections retrieved from knowledge bases, and tool results are sent to the chosen model's
provider. An answer scoring sends nothing to a model: its waiting list gives each case's question, answer,
statements and tool results, or for a Naive or Hybrid case its retrieved sections, to whoever reads it to judge them. On Gemini's free tier Google may use submitted content
to improve its products, so use a paid key (or DeepSeek or Qwen) before working with private data.

## Gmail setup

One time, and only for the email tool. The tool sends through the Gmail API with OAuth 2.0 and asks only
for the send-only scope `https://www.googleapis.com/auth/gmail.send`: it cannot read or delete mail, and no
password or App Password is used.

1. In the [Google Cloud console](https://console.cloud.google.com/), create a project and enable the
   **Gmail API**.
2. Configure the **OAuth consent screen** (user type *External*), add your Gmail address as a user, and
   add the scope `https://www.googleapis.com/auth/gmail.send`. Set the publishing status to
   **In production**: while it is *Testing*, Google expires refresh tokens after 7 days. An unverified app
   in production still works for its owner, after an "unverified app" warning during consent.
3. Create an **OAuth client ID** of type **Desktop app** and note its client ID and secret.
4. Get a refresh token once. Open this URL in a browser (fill in your client ID), sign in with the sending
   account, and allow access:

   ```
   https://accounts.google.com/o/oauth2/v2/auth?client_id=CLIENT_ID&redirect_uri=http://127.0.0.1:8765&response_type=code&scope=https://www.googleapis.com/auth/gmail.send&access_type=offline&prompt=consent
   ```

   The browser then fails to load `http://127.0.0.1:8765/?code=...` (nothing listens there). Copy the
   `code` value from the address bar and exchange it:

   ```bash
   curl -s https://oauth2.googleapis.com/token \
     -d client_id=CLIENT_ID -d client_secret=CLIENT_SECRET \
     --data-urlencode "code=CODE_FROM_THE_ADDRESS_BAR" \
     -d grant_type=authorization_code -d redirect_uri=http://127.0.0.1:8765
   ```

   The `refresh_token` in the answer is `THINKXECAI_GMAIL_REFRESH_TOKEN`.
5. Set the four Gmail variables and `THINKXECAI_MAIL_ALLOWED_RECIPIENTS` in `.env`. To check the setup,
   send one real email to the first allowed address:

   ```bash
   cd backend
   mvn test -Dtest=EmailToolExternalTest -DexcludedGroups= -Dgroups=external
   ```

The tool sends synchronously and tells the agent the real outcome (sent, refused, not configured, rejected
by Google, or timed out after 10 seconds). It sends to exactly one address per call, and only when that
address is on the allowlist.

## Running in Docker

`docker compose --profile app up -d` builds and starts the database, the re-ranker, the backend, and the
frontend. Without an NVIDIA GPU, run `docker compose --profile app up -d frontend`, which starts all but the
re-ranker, and turn re-ranking off (see [The re-ranker](#the-re-ranker)). Ollama stays on your machine, so start it
first. Stop any backend or frontend running on the host: the containers use the same ports.

- Each run builds the backend and frontend images first, so the containers always run the code you have;
  with nothing changed the build is cached and takes seconds. After changing the code, run the same
  command again; for daily work, the host setup has hot reload.
- `docker compose --profile app down` stops it all and keeps the data.
- The app containers do not come back by themselves after Docker or the machine restarts (PostgreSQL
  and the re-ranker do): run the command again.
- A plain `docker compose up -d` starts only PostgreSQL and the re-ranker, and `docker compose up -d postgres`
  only PostgreSQL.

In Docker, the folder `THINKXECAI_DATASET_PATH` names on your machine is mounted read-only into the
backend container at `/dataset`, and the container's variable is set to `/dataset`. When it is not set,
an empty placeholder folder is mounted and the container's variable is empty, so an import is refused as
on the host. After changing it, run the start command again.

On Linux, two more things are needed, which Docker Desktop handles elsewhere:

- Create the document folder for the backend's user, or Docker creates it for root and uploads fail:
  `mkdir -p backend/data && sudo chown 1000:1000 backend/data`.
- Ollama listens on `127.0.0.1`, which containers cannot reach. Set `OLLAMA_HOST` to the Docker bridge
  address (usually `172.17.0.1:11434`). `0.0.0.0` works too, but opens Ollama to your network.

## The re-ranker

The `reranker` service scores how well each section answers a question, for Hybrid retrieval (ADR 086). Only
Hybrid agents and Hybrid evaluation runs use it, and Hybrid is the mode a new agent gets.

It runs `BAAI/bge-reranker-v2-m3` (Apache-2.0) on Hugging Face Text Embeddings Inference 1.9.4, and needs an
NVIDIA GPU that Docker can use: Docker Desktop with WSL 2 on Windows, or the NVIDIA Container Toolkit on Linux.
It keeps about 1.4 GB of GPU memory and 2 GB of Docker's memory while it runs; `docker compose stop reranker`
frees both.

- **Without such a GPU** set `THINKXECAI_HYBRID_RERANK_CANDIDATES=0` in `.env`: Hybrid then searches without the
  re-ranker (ADR 090). Otherwise every answer of a Hybrid agent with knowledge bases ends with the notice below.
  The service cannot start there, and `docker compose up` reports an error. Name
  what to start instead: `docker compose --profile app up -d frontend` starts the backend and PostgreSQL with
  it, and `docker compose up -d postgres` only PostgreSQL. `--scale reranker=0` also leaves the service out, but
  still downloads its image, and starts nothing when that fails.
  Without the re-ranker Hybrid finds a little less: recall at 10 is 0.502 instead of 0.532, against Naive's 0.387
  ([results](../docs/evaluation/hybrid-vs-naive.md)).
- **The first start** downloads the image (about 3 GB, 8 GB on disk) and the model (2.3 GB, kept in the volume
  `thinkxecai-reranker-data`). A download that drops is picked up again by itself. Follow it with
  `docker compose logs -f reranker`.
- **Later starts** need no network and take up to about 2.5 minutes while the model loads. `docker compose ps`
  shows the service as `healthy` once it can answer.

The backend does not wait for it and starts without it. A Hybrid search fails while it is not
ready: the agent's run ends with "knowledge search is not available", and an evaluation run ends `FAILED`.

**Limits.** One request scores at most 128 sections and holds at most 2 MB of text; the service refuses more,
and the search fails. Of a very long section it reads only the first 8,192 tokens. Uploads do not limit a
section's length, and long sections also take longer. On the card it was measured on, 30 Chinese sections
(a Hybrid search sends 20 by default) took about 0.5 seconds at 650 characters each, 2 at 4,000, and 5 at
8,000; 50 sections of 8,000 took about 9, close to the 10-second timeout. If searches fail for this, split the
long sections with more headings, or re-rank fewer (see [Hybrid retrieval](#hybrid-retrieval)).
Searches at the same time wait for each other, so their times add up: three at once, each with 30 sections of
8,000 characters, took up to 15 seconds, so the later ones would fail. With 650 characters, eight at once took at
most 3.4. `thinkxecai.rerank.read-timeout` in `application.yaml` raises the limit.

**One section at a time.** Compose starts the service with `--max-batch-requests=1`, so it scores each section
alone. Scored in groups, which the service forms differently each time, the same section's score varies slightly,
and repeated searches could rank differently (ADR 087). Without the setting the service is faster, but evaluation
runs no longer repeat exactly.

To check it from the backend, with the service healthy and `.env` loaded:

```bash
cd backend
mvn test -Dtest=RerankerExternalTest -DexcludedGroups= -Dgroups=external
```

## Hybrid retrieval

A Hybrid search takes sections from vector search and from keyword search, fuses the two lists by rank,
re-ranks the best of them, and orders those by both ranks (ADR 087, ADR 090). Its settings are in
`src/main/resources/application.yaml`; a value out of range stops the backend at startup, naming the setting. The
defaults are measured (ADR 090).

| Setting (`thinkxecai.rag.hybrid.`) | Default | Range | What it sets |
|---|---|---|---|
| `candidates` | 50 | 20–100 | Sections taken from each of the two searches |
| `rerank-candidates` | 20 | 20–100, or 0 | Sections of the fused list that are re-ranked; a search takes longer the more there are. 0 keeps the fused order and needs no re-ranker. `THINKXECAI_HYBRID_RERANK_CANDIDATES` sets it |
| `k` | 10 | 1–20 | Sections attached to an agent's question. Evaluation runs choose their own |

Naive has one such setting, `thinkxecai.rag.naive.k`: 10 by default, 1 to 20.

## Agentic runs

An Agentic agent searches and reads its knowledge bases itself (ADR 095). Its `knowledgeSearch` tool uses the
Hybrid settings above, `k` included, so it needs the re-ranker in the same way. Two settings in
`src/main/resources/application.yaml` limit a run, on top of the 20 steps every run has; a value out of range
stops the backend at startup, naming the setting. The defaults were kept after a check on the benchmark's
development split.

| Setting (`thinkxecai.rag.agentic.`) | Default | Range | What it sets |
|---|---|---|---|
| `max-model-calls` | 12 | 2–20 | Model calls in one run. The last is made without tools, so the run answers with what it has |
| `max-tool-calls` | 30 | 1 or more | Tool calls in one run, failed, repeated and unknown-tool ones included. Once they are used, every model call is made without tools |

## Database and migrations

`docker compose up -d` starts `paradedb/paradedb:0.27.2-pg18` on `localhost:5433` (published on
`127.0.0.1` only), database `thinkxecai`: PostgreSQL 18 with pgvector 0.8.6 for the vector search and
`pg_search` for BM25 keyword search (ADR 084). The schema is created by the backend, not by Compose.

Compose starts PostgreSQL with `shared_preload_libraries=pg_search,pg_cron,pg_stat_statements` on the
command line. `pg_search` can only be installed when it is preloaded, and the image writes that setting
into its configuration file only when it creates a new database directory, so a volume from an earlier
image would miss it. The other two are kept because the image's first-start script needs `pg_cron`; the
project uses neither. Compose also sets `PDB_TUNE=false`: otherwise the image sizes memory and parallel
workers to the machine, but only when it creates a new volume, so new and existing volumes would run with
different settings. Both now run with PostgreSQL's defaults.

`pg_search` is licensed AGPL-3.0. It runs unmodified, in its own container; the project's code is MIT.

The backend applies its schema migrations with Flyway when it starts, before it serves requests (ADR 068).
They live in `src/main/resources/db/migration/`: `V1` is the core schema, `V2` and
`V3` the sample e-commerce data used by the database query tool, and every later schema change is a new
script. An applied script is never edited; a changed one stops startup.

- An empty database gets every migration on the first start.
- A database created by version 1 (from the former `db/init/` scripts) keeps its data: on the first start
  it is recorded as being at `V3`, and only later migrations run. A database that is not empty but is not
  a complete version 1 database is refused, and the log says what is missing.
- If a migration fails, or a script's name cannot be read, the backend does not start, and its log names
  the script.

`V11` installs `pg_search` if it is missing and builds the BM25 keyword index over every section's title
and text, split by the ICU tokenizer (ADR 085). PostgreSQL keeps the index up to date on every upload,
re-embedding and deletion; nothing has to be run by hand. On an existing database it is built from the
sections already stored. A database where `pg_search` cannot be installed (another image, or a server that
does not preload it) stops startup in `V11`, and the log shows the extension's own error.

`V12` drops the vector index of `V1`, because it could miss sections (ADR 088). A vector search compares the
question with every section of the knowledge bases it searches: about 20 ms for 10,000 sections in memory, and
longer in proportion to their number. The stored sections and their embeddings are unchanged.

`V15` adds the schema `payment_platform`, whose tables hold the records of an imported benchmark release
(ADR 092). An existing database gains them empty; importing its release again fills them and adds nothing else.

At each start the backend also creates the login `thinkxecai_sample_reader` if it is missing, and sets its
password and rights again (ADR 093). The database query tool connects with it, and it can read only the
sample tables. Its password is derived from `THINKXECAI_DB_PASSWORD`, so there is nothing to configure. The
backend's own login must be a superuser, as the `postgres` user of the Compose setup is and as installing
`vector` already requires; otherwise the backend does not start. Nor does it start when the database URL
names a user or password (`?user=...`), which would replace the tool's login: set the Spring properties
`spring.datasource.username` and `spring.datasource.password` instead.

In the same step, logins that are not superusers lose two rights in this database that every login has by
default: using the schema `paradedb`, and ending or cancelling sessions. This matters only if you add logins
of your own.

### Importing another benchmark release

One release's records are held at a time, because two releases may use the same ids. Importing another release
is refused with `409` until the stored records are cleared. This deletes the records only; datasets,
knowledge bases, and runs stay, and importing the first release again brings its records back once the others
are cleared. Open `psql`:

```bash
docker exec -it thinkxecai-postgres psql -U postgres -d thinkxecai
```

and run:

```sql
SELECT format('TRUNCATE %s', string_agg(format('%I.%I', schemaname, tablename), ', '))
FROM pg_tables WHERE schemaname = 'payment_platform' \gexec
```

### Starting over

To start over (this deletes all data, and the re-ranker's model, which is then downloaded again):

```bash
docker compose down -v
docker compose up -d --wait postgres    # then `docker compose up -d` for the re-ranker
```

### Moving an existing volume to the ParadeDB image

Volumes created before ADR 084 (with `pgvector/pgvector:0.8.6-pg18`) are reused as they are: the
PostgreSQL major version is the same. The new image is built on a newer Debian, whose C library sorts text
by a newer collation version, so PostgreSQL logs `database "…" has a collation version mismatch` on every
connection until the indexes that sort text are rebuilt and each database's collation version is refreshed.
Do it once, after the first start on the new image:

1. Take a backup if you want a way back; the step cannot be undone, and afterwards the volume cannot go
   back to the earlier image. The dump is written inside the container and then copied out, which works in
   any shell (redirecting `pg_dump`'s output in Windows PowerShell would corrupt the file):

   ```bash
   docker compose exec -T postgres sh -c 'pg_dump -U postgres -Fc -f /tmp/thinkxecai.dump thinkxecai'
   docker compose cp postgres:/tmp/thinkxecai.dump thinkxecai.dump
   ```

2. Stop the backend, so nothing waits on the rebuilt indexes: `docker compose stop backend` (if it runs in
   Docker), or stop it where it runs.
3. Rebuild the indexes on text in each database and refresh its collation version:

   ```bash
   docker compose up -d --wait postgres
   for db in thinkxecai postgres template1; do
     docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U postgres -d "$db" <<'SQL'
   SELECT format('REINDEX INDEX %s', i.indexrelid::regclass)
   FROM pg_index i
   WHERE i.indpred IS NOT NULL
      OR EXISTS (SELECT 1 FROM unnest(i.indcollation::oid[]) AS c(oid)
                 JOIN pg_collation coll ON coll.oid = c.oid
                 WHERE coll.oid = 100 OR (coll.collprovider = 'c' AND coll.collname NOT IN ('C', 'POSIX')))
   \gexec
   SELECT format('ALTER DATABASE %I REFRESH COLLATION VERSION', current_database())
   \gexec
   SQL
   done
   ```

4. Start the backend again.

Each database answers `NOTICE: changing version from 2.36 to 2.41` (`version has not changed` if the step
is run again, which is harmless). If a rebuild fails, `psql` stops before the collation version is refreshed,
so the warning stays until the step succeeds. Only indexes on text columns that sort by the operating
system's rules are rebuilt, and every partial index, since its condition may compare text; this takes
seconds. Vector search uses none of them, so your data and what a search returns are unchanged. Collations from
ICU are not covered: the project defines none.

## Network access

The API has no authentication, so it listens on `127.0.0.1` only and answers only requests addressed to
`localhost` or `127.0.0.1`; others get HTTP 403. Open it as `http://localhost:8080`, not by a LAN address.
The frontend may run on any `localhost` port.

## Files

Uploaded files are stored under `data/documents/` relative to the backend's working directory
(gitignored).

## Timeouts and retries

- **Ollama.** The backend starts without it. It is needed, and given 60 seconds per call, when a document
  is uploaded or a knowledge base re-embedded, and whenever an agent with knowledge bases answers, since its
  question is searched first. One call embeds up to 500 sections; with the section text in the input (the
  default), a slow machine (Ollama on the CPU) with long sections may need longer than 60 seconds for one
  call, and the upload or re-embed then fails: raise `thinkxecai.ollama.read-timeout`.
- **The re-ranker.** It gets 5 seconds to connect and 10 seconds to answer (`thinkxecai.rerank.read-timeout`,
  which must be positive). A call is not retried: when it fails, or does not score every section, the search
  fails, and the sections are never returned in their earlier order instead.
- **Chat models.** A call gets 120 seconds to answer (`thinkxecai.chat.read-timeout`), and a failing call
  is tried at most 3 times, 2 and then 6 seconds apart (`spring.ai.retry.*`). DeepSeek and Qwen also get
  10 seconds to connect (`thinkxecai.chat.connect-timeout`) and the 120 seconds per attempt. For Gemini,
  whose client has no separate connect timeout, the 120 seconds cover the whole call, and a call that hangs
  ends 8 seconds later (the remaining waits between attempts). DeepSeek is asked with thinking disabled
  (`"thinking": {"type": "disabled"}`, ADR 100), as `deepseek-chat` answered; with thinking off it ignores
  top-p, so only the temperature reaches it.
  A streamed call (ADR 103) fails when no piece arrives for the same 120 seconds, before its first piece or
  between two, and is tried again as above only while none of its pieces has arrived. DeepSeek and Qwen are
  asked for the usage of a stream (`"stream_options": {"include_usage": true}`), and DeepSeek again for no
  thinking. Gemini streams through a client of its own that does not retry by itself; its whole stream is cut
  after 15 minutes (`thinkxecai.chat.gemini-stream-timeout`, which must be positive), far above any answer, as
  its client reads a stream on a thread that only that limit frees if Gemini stops sending.
- **Tool calls written as text.** A model sometimes writes its tool calls into its reply as text instead of making
  them (ADR 106). `thinkxecai.chat.tool-call-markers` lists the text that marks them, DeepSeek's today in both
  widths of its bars: a chat reply with no tool calls that holds one is not saved but asked once more, and a second
  such reply ends the run with the "model did not respond" notice. The second call counts against an Agentic run's
  `max-model-calls`: it is not made once they are used up, and as the last call it is made without tools. While a
  reply streams, its text is shown only up to a marker, never part of one. An
  evaluation run keeps what the model wrote. Another model's markup is one more entry in the list; an empty list
  checks nothing.
