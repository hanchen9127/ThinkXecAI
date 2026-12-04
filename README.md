# ThinkXecAI

[![backend-tests](https://github.com/hanchen9127/ThinkXecAI/actions/workflows/backend-tests.yml/badge.svg)](https://github.com/hanchen9127/ThinkXecAI/actions/workflows/backend-tests.yml)
[![frontend-tests](https://github.com/hanchen9127/ThinkXecAI/actions/workflows/frontend-tests.yml/badge.svg)](https://github.com/hanchen9127/ThinkXecAI/actions/workflows/frontend-tests.yml)
[![build](https://github.com/hanchen9127/ThinkXecAI/actions/workflows/build.yml/badge.svg)](https://github.com/hanchen9127/ThinkXecAI/actions/workflows/build.yml)

A Java AI agent platform for reasoning, tool execution, RAG, and real-time SSE feedback.

ThinkXecAI is a configurable AI agent assistant: create agents backed by different chat
models, give them tools and knowledge bases, chat with them, and watch generated messages
stream in live. It's built with Spring Boot + Spring AI on the backend, React + Ant Design
on the frontend, and PostgreSQL + pgvector for storage and retrieval.

Version 2, in progress, turns it into a workbench for comparing ways of retrieving knowledge. Each
agent uses a RAG mode: Naive (search with the question, then answer) today, with Hybrid (keywords and
meaning, fused and re-ranked) and Agentic (the model searches with its own tools) to come, each a new
component behind one design. Retrieval and answers are then measured against a benchmark kept outside
the repository, so the modes can be compared on numbers. See [Project Status](#project-status).

## Features

- **Configurable agents** — name, description, system prompt, chat model, RAG mode, allowed tools,
  allowed knowledge bases, and chat options (memory window; temperature and top-p are stored but not
  yet used at run time).
- **Think-Execute agent loop** — restores recent chat memory, calls the selected model,
  detects and manually executes tool calls, persists generated messages, and stops on
  completion, `terminate`, a 20-step cap, or when the user stops the chat's runs (between steps).
- **Tool system** — fixed tools (terminate, city, date, weather) are always available; optional
  tools (read-only PostgreSQL query, email through Gmail) are selected per agent. SQL runs in a
  read-only transaction with a 5-second limit and a 200-row cap; email goes only to an
  allowlist of recipients. Every tool result records whether the call succeeded, and if not, why:
  an unknown tool, wrong arguments, refused by a rule, or a tool error.
- **Run clock** — each run reads the time once, when it starts: the model is told that date, time,
  and zone, and the date tool answers the same date, even if the run lasts past midnight.
- **Knowledge bases & RAG** — upload Markdown documents, parse them into sections, and embed
  section titles with a local Ollama `bge-m3` model. Each agent has a RAG mode, chosen at the top
  of the agent form's Knowledge section; the backend lists the modes it has (`GET /api/rag-modes`),
  and a changed mode applies from the agent's next answer. The one mode so far is Naive: before an
  agent's first step, its question is searched in all of the agent's knowledge bases at once
  (pgvector similarity, the 3 nearest sections as one ranking), and the sections are attached to
  the question with their titles and sources; the model has no search tool. If the search fails,
  the run ends with a notice instead of answering without it. The backend refuses to start while
  an agent stores a mode it does not have.
- **Retrieval log** — every retrieval a run makes is stored before the model is called: the
  question, the mode and strategy, the knowledge bases searched, and each section returned with its
  text and how it was ranked, so it stays as the model saw it after a document changes. If it cannot
  be stored, the run ends with a notice instead of answering without its record.
- **Chat history** — every user, assistant, and tool message is persisted in PostgreSQL.
- **Live updates over SSE** — one Server-Sent Events connection per chat session streams
  generated assistant and tool messages to the frontend as they're produced.
- **React frontend** — an icon rail with lists of agents, chats, and knowledge bases; agent
  profiles and dialogs to create, edit, and delete; Markdown upload; a chat view that shows each
  run as a trace of its steps and tool results, live over SSE, with a timer while the agent works,
  failed and refused calls marked, a Stop button, and Try again on a run that did not answer. A
  question shows what its retrieval returned ("With 3 sections from …"); Show opens a table of the
  sections, and a row opens that section's text in a side panel.
  Built for desktop browsers and usable from the keyboard; narrow windows show the list or the item.

Out of scope by design: authentication/authorization, multi-tenancy, WebSocket transport,
token-by-token streaming, document formats other than Markdown, and a layout designed for phones.

## Tech Stack

| Layer     | Technology                                                                 |
|-----------|-----------------------------------------------------------------------------|
| Backend   | Java 21, Spring Boot 3.5.16, Spring AI 1.1.8, MyBatis, PostgreSQL JDBC      |
| AI models | Spring AI `ChatClient` over DeepSeek (`deepseek-chat`), Qwen (`qwen3.8-flash`, through its OpenAI-compatible API), and Google Gemini (`gemini-3.8-flash`) |
| Database  | PostgreSQL 18 (`pgvector/pgvector:0.8.6-pg18`) with the `vector` extension; schema migrations with Flyway |
| Embeddings| Local Ollama, model `bge-m3`, 1024-dim vectors                              |
| Frontend  | React 19, TypeScript, Vite 8, React Router 8, Tailwind CSS 4, Ant Design 6 + `@ant-design/x-markdown` |
| Realtime  | Server-Sent Events (SSE), one connection per chat session                   |

## Run Everything in Docker

The database, backend, and frontend can all run in Docker. Ollama stays on your machine, so start it
first, and fill in `.env` (see Getting Started). Stop any backend or frontend running on the host: the
containers use the same ports.

On Linux, two more things are needed, which Docker Desktop handles elsewhere:

- Create the document folder for the backend's user, or Docker creates it for root and uploads fail:
  `mkdir -p backend/data && sudo chown 1000:1000 backend/data`.
- Ollama listens on `127.0.0.1`, which containers cannot reach. Set `OLLAMA_HOST` to the Docker bridge
  address (usually `172.17.0.1:11434`). `0.0.0.0` works too, but opens Ollama to your network.

```bash
docker compose --profile app up -d
```

Then open http://localhost:5173. Each run builds the backend and frontend images first, so the
containers always run the code you have; with nothing changed the build is cached and takes seconds.
After changing the code, run the same command again; for daily work, the host setup below has hot
reload. `docker compose --profile app down` stops it all and keeps the data. The app containers do not
come back by themselves after Docker or the machine restarts (PostgreSQL does): run the command again.
A plain `docker compose up` starts only PostgreSQL.

## Project Status

Version 1.0.0 was released on 2026-11-09. Version 2 is in progress on top of it, in the order
**measure first, then improve**: run the existing search as the Naive baseline behind an extensible
design, measure it, then add Hybrid and Agentic and measure each against it. See
[CHANGELOG.md](CHANGELOG.md) for what 1.0.0 contains and [docs/adr/](docs/adr/README.md) for the
decisions behind both versions (ADR 001–067 for version 1, from ADR 068 for version 2).

### Version 2 (in progress)

- [ ] Phase 15 — Foundation
  - [x] Schema changes as Flyway migrations, applied at startup; a version 1 database keeps its data (ADR 068)
  - [x] Retrieval strategies and RAG modes as registries, with Naive as the first of each; retrieved
    sections attached to the question instead of a search tool (ADR 069, 070)
  - [x] A RAG mode per agent, chosen in the agent form; `GET /rag-modes` (ADR 071)
  - [x] A run clock: one time per run, stated to the model and used by the date tool (ADR 073)
  - [x] A log of every retrieval, shown with its question in the chat;
    `GET /retrieval-log/session/{sessionId}` (ADR 074)
  - [x] Document front matter read as metadata, numbered sections with their heading paths, and a
    retrieval filter by front matter (ADR 075)
  - [ ] Token usage, and temperature and top-p applied
- [ ] Phase 16 — Benchmark import, retrieval evaluation, and the measured Naive baseline
- [ ] Phase 17 — Hybrid: keyword search (BM25), rank fusion, a re-ranker, metadata filters
- [ ] Phase 18 — Agentic: the model searches with its own tools, plus typed read-only data tools
- [ ] Phase 19 — Answer, trajectory, and multi-turn evaluation
- [ ] Phase 20 — Feedback from real chats, a comparison of the three modes, release 2.0.0

### Version 1.0.0 (released)

Every phase below is done, and the whole system was verified end to end against a real model.

- [x] Phase 1 — Repository baseline (`docker-compose.yml`, `backend/`, `ui/`)
- [x] Phase 2 — Database schema (core tables + sample e-commerce data; Flyway migrations since ADR 068)
- [x] Phase 3 — Backend project setup (Spring Boot app, config, secrets validation)
- [x] Phase 4 — Frontend setup (React/Vite app, typed API client)
- [x] Phase 5 — Common backend foundation (`ApiResponse`, DTOs, entities, converters)
- [x] Phase 6 — MyBatis persistence layer (six mappers, tested against PostgreSQL + pgvector)
- [x] Phase 7 — Facade services and REST APIs (CRUD for five resources, request validation, CI contract check)
- [x] Phase 8 — Markdown ingestion and RAG (all-or-nothing upload, heading-based sections, local `bge-m3` embeddings, filtered vector search)
- [x] Phase 9 — Tool system (fixed and optional tools, read-only SQL, Gmail with a recipient allowlist, `GET /tools`)
- [x] Phase 10 — Chat model registry
- [x] Phase 11 — Agent runtime (Think-Execute loop)
- [x] Phase 12 — SSE (one stream per chat, handed over between tabs)
- [x] Phase 13 — Frontend features (agents, knowledge bases with upload, live chat)
- [x] UI redesign — runs shown as traces, stopping a run, motion, Docker for the whole app
- [x] Phase 14 — End-to-end verification, and the fixes from the design reviews (failure marks, tool labels, keyboard and focus)

## Getting Started

### Prerequisites

- Java 21 (e.g. Eclipse Temurin) and Maven
- Node.js 22.22+ and npm
- Docker (for PostgreSQL)
- [Ollama](https://ollama.com/) running locally with the `bge-m3` model pulled:
  ```bash
  ollama pull bge-m3
  ```

### 1. Configure secrets

Copy the example env file and fill in real values (never commit `.env`):

```bash
cp .env.example .env
```

Required variables (the backend fails fast at startup if any is missing):

| Variable                      | Purpose                             |
|-------------------------------|-------------------------------------|
| `THINKXECAI_DB_PASSWORD`      | PostgreSQL password                 |
| `THINKXECAI_DEEPSEEK_API_KEY` | DeepSeek API key (`deepseek-chat`)  |
| `THINKXECAI_QWEN_API_KEY`     | Alibaba Cloud Model Studio API key (`qwen3.8-flash`), international site |

Optional: `THINKXECAI_GEMINI_API_KEY`, the Gemini API key (`gemini-3.8-flash`). Without it the backend
still starts, and an agent set to Gemini answers that its model is not available. Gemini is kept but no
longer tested against the real API: on the free tier it took 56–109 seconds per answer.

Messages, sections retrieved from knowledge bases, and tool results are sent to the chosen model's
provider. On Gemini's free tier Google may use submitted content to improve its products, so use a
paid key (or DeepSeek or Qwen) before working with private data.

The Qwen key must come from Model Studio's international site (Singapore): the backend calls
`https://dashscope-intl.aliyuncs.com/compatible-mode`, and such keys are refused by the mainland and
US endpoints.

Optional: `THINKXECAI_RUN_CLOCK_ZONE`, the zone each run's time is read in, as a zone id such as
`Australia/Sydney`. Empty means the backend machine's zone. Set it when running in Docker: the
backend container runs in UTC, so without it "today" can be a day off from yours. An invalid zone
stops the backend at startup.

Optional variables, only for the email tool. Startup never checks them; until all four Gmail
values are set, the tool answers that email is not configured and names what is missing.

| Variable                             | Purpose                                                   |
|--------------------------------------|-----------------------------------------------------------|
| `THINKXECAI_GMAIL_SENDER`            | The Gmail address that sends                              |
| `THINKXECAI_GMAIL_CLIENT_ID`         | OAuth client ID (see below)                               |
| `THINKXECAI_GMAIL_CLIENT_SECRET`     | OAuth client secret                                       |
| `THINKXECAI_GMAIL_REFRESH_TOKEN`     | Refresh token granted the `gmail.send` scope              |
| `THINKXECAI_MAIL_ALLOWED_RECIPIENTS` | Comma-separated addresses the tool may send to; empty means no email is sent |

#### Gmail setup (one time, only for the email tool)

The tool sends through the Gmail API with OAuth 2.0 and asks only for the send-only scope
`https://www.googleapis.com/auth/gmail.send`: it cannot read or delete mail, and no password or
App Password is used.

1. In the [Google Cloud console](https://console.cloud.google.com/), create a project and enable
   the **Gmail API**.
2. Configure the **OAuth consent screen** (user type *External*), add your Gmail address as a
   user, and add the scope `https://www.googleapis.com/auth/gmail.send`. Set the publishing
   status to **In production**: while it is *Testing*, Google expires refresh tokens after 7 days.
   An unverified app in production still works for its owner, after an "unverified app" warning
   during consent.
3. Create an **OAuth client ID** of type **Desktop app** and note its client ID and secret.
4. Get a refresh token once. Open this URL in a browser (fill in your client ID), sign in with
   the sending account, and allow access:

   ```
   https://accounts.google.com/o/oauth2/v2/auth?client_id=CLIENT_ID&redirect_uri=http://127.0.0.1:8765&response_type=code&scope=https://www.googleapis.com/auth/gmail.send&access_type=offline&prompt=consent
   ```

   The browser then fails to load `http://127.0.0.1:8765/?code=...` (nothing listens there). Copy
   the `code` value from the address bar and exchange it:

   ```bash
   curl -s https://oauth2.googleapis.com/token \
     -d client_id=CLIENT_ID -d client_secret=CLIENT_SECRET \
     --data-urlencode "code=CODE_FROM_THE_ADDRESS_BAR" \
     -d grant_type=authorization_code -d redirect_uri=http://127.0.0.1:8765
   ```

   The `refresh_token` in the answer is `THINKXECAI_GMAIL_REFRESH_TOKEN`.
5. Set the four Gmail variables and `THINKXECAI_MAIL_ALLOWED_RECIPIENTS` in `.env`. To check the
   setup, send one real email to the first allowed address:

   ```bash
   cd backend
   mvn test -Dtest=EmailToolExternalTest -DexcludedGroups= -Dgroups=external
   ```

The tool sends synchronously and tells the agent the real outcome (sent, refused, not configured,
rejected by Google, or timed out after 10 seconds). It sends to exactly one address per call, and
only when that address is on the allowlist.

### 2. Start PostgreSQL

```bash
docker compose up -d
```

This starts `pgvector/pgvector:0.8.6-pg18` on `localhost:5433` (published on `127.0.0.1` only), database
`thinkxecai`. The schema is created by the backend, not here (step 3).

**Database schema.** The backend applies its schema migrations with Flyway when it starts, before it serves requests
(ADR 068). They live in `backend/src/main/resources/db/migration/`: `V1` is the core schema with the
vector index, `V2` and `V3` the sample e-commerce data used by the database query tool, and every later
schema change is a new script. An applied script is never edited; a changed one stops startup.

- An empty database gets every migration on the first start.
- A database created by version 1 (from the former `db/init/` scripts) keeps its data: on the first
  start it is recorded as being at `V3`, and only later migrations run. A database that is not empty
  but is not a complete version 1 database is refused, and the log says what is missing.
- If a migration fails, or a script's name cannot be read, the backend does not start, and its log
  names the script.

To start over (this deletes all data):

```bash
docker compose down -v
docker compose up -d --wait
```

### 3. Run the backend

```bash
cd backend
mvn spring-boot:run
```

The API listens on `http://localhost:8080`, with all REST endpoints under `/api` and SSE
under `/sse`. It has no authentication, so it listens on `127.0.0.1` only and answers only requests
addressed to `localhost` or `127.0.0.1` (others get HTTP 403); open it as `http://localhost:8080`,
not by a LAN address. Env vars in `.env` need to be loaded into the process environment (e.g. via
your shell, an IDE run configuration, or a tool like `direnv`).
Uploaded files are stored under `data/documents/` relative to the working directory (gitignored).
The backend starts without Ollama; it is needed (and given 60 seconds per call) when a document is uploaded and whenever an agent
with knowledge bases answers, since its question is searched first.
Chat model calls get 120 seconds to answer (`thinkxecai.chat.read-timeout`), and a failing call is tried
at most 3 times, 2 and then 6 seconds apart (`spring.ai.retry.*`). DeepSeek and Qwen also get 10 seconds to connect
(`thinkxecai.chat.connect-timeout`) and the 120 seconds per attempt; for Gemini, whose client has no
separate connect timeout, the 120 seconds cover the whole call, and a call that hangs ends 8 seconds later
(the remaining waits between attempts).

### 4. Run the frontend

```bash
cd ui
npm install
npm run dev
```

Open `http://localhost:5173` (Vite's default port; the backend accepts any `localhost` port).
The frontend talks to the backend at `http://localhost:8080/api` and `/sse`.

Start things in this order: PostgreSQL, Ollama, the backend, then the frontend. The frontend
shows an error with Try again while the backend is not up, and uploads, and answers of agents with
knowledge bases, fail while Ollama is not running.

## Using the app

The icon rail on the left switches between three lists:

- **Agents** — New agent opens a dialog with sections (basics, model, tools, knowledge, chat
  options). Knowledge starts with the RAG mode, one card per mode the backend has, the default
  already chosen; the knowledge bases it searches follow. Clicking an agent opens its profile, which
  shows its mode after its model; Start chat begins a chat with it.
- **Knowledge bases** — create one, then drop Markdown files (`.md` / `.markdown`, up to 1 MB)
  onto its page. A file waits in the list while its sections are indexed. Deleting a knowledge base
  removes it from every agent that used it, and the dialog names those agents first.
- **Chats** — the newest first, with search by title or agent. A new chat asks what the chosen
  agent should look into; sending starts the agent. Its steps appear on a rail as they are
  produced: what it thought, and each tool it called with a one-line summary of the result (Show
  opens the arguments and the full result). A timer counts while it works. Once it answers, the
  steps fold into one line ("6 steps in 7.0 s" and the tools used) above the answer; Show steps
  opens them again.

While the agent works, a **Stop** button sits beside Send, and stays there while you type a
correction. Stopping takes effect between steps, so a model call or tool already running finishes
first; the button reads Stopping… until the run ends with "Stopped.". Stop also ends the messages
queued behind it. Send still queues a message while the agent works. "Stopped." and a run that could
not finish end with **Try again**, which sends the same question again. It shows only while that
notice is the last thing in the chat; to repeat an earlier question, send it again yourself.

A tool call that failed is marked on the rail with its reason: "Refused:" (a rule said no, such as a
query that is not a single SELECT) with a ring, and "Wrong arguments:", "Unknown tool:", or "Failed:"
with a red cross. A run that ends with a notice stays open, so its steps can be read.

Deleting a chat or a document waits 5 seconds for Undo before it is sent; leaving the page or
closing the tab sends it at once. Messages keep arriving if you close the tab mid-run: they are
stored, and the chat shows them all when it is opened again.

One chat can be live in one tab at a time. Opening it in a second tab moves the live stream there;
the first tab says the chat is open in another tab and offers Use it here, which takes it back. A
chat deleted in another tab is closed with a notice. A chat whose agent was deleted stays readable
but cannot continue.

## Project Structure

```
backend/             Spring Boot application (controllers, services, mappers, agent runtime, schema
                     migrations in src/main/resources/db/migration); Dockerfile
ui/                  React + TypeScript + Vite frontend; Dockerfile and Nginx config
docs/adr/            Architecture decision records: what was decided, and why
.impeccable/         Snapshots of the design reviews the UI went through
docker-compose.yml   PostgreSQL with pgvector; with the profile app, also the backend and frontend
```

## API

All JSON REST endpoints live under `/api` and return a consistent envelope:

```json
{ "code": 200, "message": "success", "data": { } }
```

The HTTP status is always 200; errors set `code` and `data: null`, with an English `message`:
`400` for invalid input (the message names the field), `404` for a missing resource, `409` for a
conflict (such as a user message to a session whose agent was deleted), `503` when a service the
request needs did not answer (such as Ollama while it loads its model), and a generic `500` for
anything else. The one exception is a request whose `Host` is not `localhost` / `127.0.0.1`: it
never reaches the API and gets HTTP 403 (with the same envelope, code `403`).

Timestamps (`createdAt`, `updatedAt`) are UTC, written without an offset (`2026-10-17T03:15:00`).

| Resource        | Endpoints                                                                 |
|-----------------|---------------------------------------------------------------------------|
| Agents          | `GET/POST /agents`, `PATCH/DELETE /agents/{agentId}` |
| Chat sessions   | `GET/POST /chat-sessions`, `GET/PATCH/DELETE /chat-sessions/{chatSessionId}`, `POST /chat-sessions/{chatSessionId}/stop`, `GET /chat-sessions/agent/{agentId}` |
| Chat messages   | `GET /chat-messages/session/{sessionId}`, `POST /chat-messages` (user messages only), `DELETE /chat-messages/{chatMessageId}` |
| Knowledge bases | `GET/POST /knowledge-bases`, `PATCH/DELETE /knowledge-bases/{knowledgeBaseId}` |
| Documents       | `GET/POST /documents`, `GET /documents/kb/{kbId}`, `POST /documents/upload`, `PATCH/DELETE /documents/{documentId}` |
| Tools           | `GET /tools` |
| RAG modes       | `GET /rag-modes` |
| Retrieval log   | `GET /retrieval-log/session/{sessionId}` |

`POST /documents/upload` takes a `multipart/form-data` form with `kbId` and one `file`: a UTF-8 Markdown
file (`.md` or `.markdown`, at most 1 MB, no NUL characters) with at least one and at most 500 headings
with text. Each heading starts a section; the section titles are embedded and the original Markdown
below each heading is stored as the chunk, with its section number and heading path (the titles of the
headings that enclose it). A file whose first line is `---` starts with YAML front matter, closed by a
line `---` or `...`: it is stored as the document's source metadata, never becomes a section or is
embedded, and does not appear in document responses. Known keys have fixed types (`doc_id` text of at
most 200 characters; `doc_type`, `authority`, `language` text; `product_areas`, `supersedes`,
`error_codes`, `rule_ids` lists of text; `api_versions` a list or `all_supported`; `effective_from`,
`effective_to` a `yyyy-MM-dd` date or null); other keys are kept as YAML reads them, a date as its text.
Front matter that does not parse, is not key: value pairs, is never closed, gives a known key the wrong
type, or holds a key that is not text, a NUL character, a number over 1,000 digits, or a value JSON
cannot hold is refused with `400` naming `file`, so a file cannot start with a thematic break. A
`doc_id` already used in the knowledge base is refused with `409`. The upload either fully succeeds or
leaves no document, chunk, or file behind.
`GET /tools` returns every tool a person sees, fixed ones first (not `terminate`), as
`{ name, callName, label, description, type }`: `name` is what an agent's `allowedTools` stores,
`callName` what the model calls, and `label` what the UI shows. Fixed tools are given to every agent;
`allowedTools` may only name optional tools (`dataBaseTool`, `emailTool`), and anything else is
rejected with `400`. A stored tool message's `metadata.toolResponse.failure` is `null` on success, or
`UNKNOWN_TOOL`, `INVALID_ARGUMENTS`, `REFUSED`, or `TOOL_ERROR`. `POST /chat-sessions/{id}/stop` answers
`true` when the chat had a run to stop. `GET /rag-modes` lists the RAG modes the backend has, in the
order to offer them, as `{ name, label, description, isDefault }`. An agent's `ragMode` must be one of
those names, spelled exactly (`NAIVE`), or the request is rejected with `400`; an agent created without
one gets the mode marked `isDefault`. `GET /retrieval-log/session/{sessionId}` lists a chat's
retrievals, oldest first: each names the user message it was made for (`triggerMessageId`), its
`kind` (`RETRIEVAL`), `mode`, `strategy`, `query`, `filters`, `kbIds`, `durationMs`, and `chunks`, the
sections as the model saw them (ids, `title`, `content`, `documentName`, `kbName`, `rank`, and a
`provenance` with `denseRank`, `keywordRank`, `fusedScore`, `rerankScore`, null where a stage did not
run); `toolMessageId`, `toolName`, and `recordIds` are for data tools, null for now. Outside `/api`,
`GET /health` and `GET /sse-test` return plain text `ok`.

Live agent output streams from `GET /sse/connect/{chatSessionId}` (`text/event-stream`):
an `init` event on connect, then `message` events carrying JSON of the form
`{ "type": ..., "payload": { "message", "statusText", "done" }, "metadata": { "chatMessageId" } }`.
Connecting to a chat that already has a stream sends the old one a `replaced` event and closes it;
an unknown or deleted chat gets a real HTTP 404, so the browser stops reconnecting.

### API contract

The backend describes its API with OpenAPI (`/v3/api-docs`), and the frontend's request and
response types are generated from it into `ui/src/api/schema.d.ts`. After changing the API, run
the backend tests (they export `backend/target/openapi.json`) and then `npm run gen:api` in `ui/`,
and commit the regenerated file. The `build / contract` CI job fails when the two sides differ.

## License

[MIT](LICENSE)
