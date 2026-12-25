# ThinkXecAI

[![backend-tests](https://github.com/hanchen9127/ThinkXecAI/actions/workflows/backend-tests.yml/badge.svg)](https://github.com/hanchen9127/ThinkXecAI/actions/workflows/backend-tests.yml)
[![frontend-tests](https://github.com/hanchen9127/ThinkXecAI/actions/workflows/frontend-tests.yml/badge.svg)](https://github.com/hanchen9127/ThinkXecAI/actions/workflows/frontend-tests.yml)
[![build](https://github.com/hanchen9127/ThinkXecAI/actions/workflows/build.yml/badge.svg)](https://github.com/hanchen9127/ThinkXecAI/actions/workflows/build.yml)

ThinkXecAI is a Java AI agent platform and RAG workbench. Agents backed by DeepSeek, Qwen, or Gemini reason
in a Think-Execute loop, call tools, and answer from Markdown knowledge bases, while every step streams to
the browser over SSE. Each agent uses a RAG mode: Naive (search with the question, then answer), Hybrid
(keyword and vector search, fused and re-ranked; the default), or Agentic (the model searches, reads and looks up
records with its own tools). Every retrieval is stored with what it returned, and every saved model reply with the
tokens its provider reported, so the modes can be measured against a benchmark and compared on quality
and cost. Version 2.0.0, which adds the RAG modes and their evaluation, was released on 2026-12-25
([results](#results), [status](#project-status)).

## Features

- **Think-Execute agent loop.** The backend runs the loop itself: it restores recent chat memory, calls
  the model, executes the tools it asks for, stores every message, and stops on an answer, `terminate`,
  a 20-step cap, or the user's Stop between steps.
- **Configurable agents.** Each agent has its own system prompt, chat model, RAG mode, tools, knowledge
  bases, memory window, and sampling: its temperature (at least 0, below 2) and top P (above 0, at most
  1) are sent with every model call of a run. Existing agents keep their stored values (0.7 and 1.0 by
  default), which were not sent before this change, so they now sample differently on every model
  (ADR 076).
- **RAG modes behind one design.** Retrieval strategies and RAG modes are registries, so a mode is a new
  component, not a rewrite. Naive and Hybrid (vector and BM25 search, joined by reciprocal rank fusion
  and a re-ranker, ADR 087, 090) search once with the question. In Agentic the model searches, reads neighbouring
  sections or whole documents, and uses the data tools as it needs, within 12 model calls and 30 tool calls a run;
  a repeated call is refused unless the first one broke, and the last call answers with what was found (ADR 095).
  Each model call sends the whole run again, so a section is sent once a run and later referred to, and record tools
  are offered once the account they need is known (ADR 098). An Agentic chat keeps the
  case conditions the user gives, such as the account, environment and ids, read from each message and corrected
  by rule, and a run asks the user for what is missing instead of guessing (ADR 096). Markdown uploads
  are split into sections by heading, embedded with a local `bge-m3` model in pgvector, and their YAML front
  matter becomes metadata that retrieval can filter on. A setting chooses
  what is embedded for each section: its title, its title and text, or its heading path and text, the
  default, ahead or level on recall in the measurement (ADR 082). Each knowledge base records which embedding made its vectors,
  a search refuses to compare vectors of two (ADR 078), and a knowledge base can be re-embedded in place,
  keeping its sections' ids (ADR 081).
- **Evaluation.** A benchmark kept outside the repository is imported from a local path:
  its documents become knowledge bases and its questions evaluation cases, each pointing at the chunks
  that answer it, and its business and runtime records fill typed tables that the data tools read (ADR 092, 094). A retrieval-only run scores each strategy's ranking against those chunks (recall,
  precision, MRR, and nDCG at several k), overall and by question type, in a report computed only from its stored results.
  An agent run asks each case of a Naive, Hybrid or Agentic agent instead, playing a case that holds facts back with a
  simulated user, and reports how the cases ended, their turns, model and tool calls and tokens, and the sections and
  records the agent found (ADR 097, 100).
  The Evaluation section of the UI imports a release and shows its alignment report, lists each dataset's
  cases with their evidence, starts and stops runs, and shows a run's report with each case's ranking and
  only the misses on request (ADR 080), and for an agent run the read-only trace of each case. A scoring checks an
  agent run's stored answers, and an Agentic agent's tool use, by rule, and lists each answer for a judge outside the
  application, with a second judge for what the first decided against word overlap (ADR 099); a run's page starts its
  scorings, and a scoring's page shows its report and each case's verdicts and claims. Two or three scorings of a
  dataset are compared side by side on their shared cases, and a script outside the application cross-checks the
  judges with DeepEval on a local model (`eval-crosscheck/`, ADR 101).
- **Observability.** Every retrieval is stored with the sections the model saw and how each was ranked,
  and every model reply stores the prompt, completion, and total tokens its provider reported. The chat shows
  how each section reached its place (its rank in each search, its fused and re-rank scores) and its
  document's type, effective dates, API versions, and error codes (ADR 091).
- **Guarded tools.** The database tool runs one SELECT in a read-only transaction with a 5-second limit
  and a 200-row cap, under a login that can read only the sample tables (ADR 093); the email tool sends through Gmail only to an allowlist.
  Data tool packs give an agent typed, read-only lookups instead of SQL: the `payment_platform` pack has 20, all
  but the service status scoped to one account, showing the records as they were at a time no later than the run's (ADR 094); Agentic
  agents use them. Each tool result records why a call failed: an unknown tool, wrong arguments,
  refused by a rule, or a tool error, and a result cut at its cap is marked truncated.
- **Live trace UI.** A React chat view shows each run as a trace of its steps and tool results as they
  arrive over SSE, with a timer, a Stop button, Try again, and the sections each answer was based on; an
  Agentic search or read opens the sections it returned, an Agentic question shows the case conditions its run
  started with, and a question to the user shows as the run's reply.
- **Engineered to last.** Schema changes are Flyway migrations, the frontend's API types are generated
  from OpenAPI and checked in CI, over 1,500 automated tests run on every pull request, and each decision is
  recorded as an [ADR](docs/adr/README.md).

Out of scope by design: authentication, multi-tenancy, WebSocket transport, token-by-token streaming,
document formats other than Markdown, and a phone layout.

## Results

Measured on a benchmark's 240 test cases, kept outside the repository, with every agent answering on
`deepseek-flash`. Only scores are published. The full reports, with their setups and 95% intervals, are in
[docs/evaluation/](docs/evaluation/three-modes.md).

| | Naive | Hybrid | Agentic |
|---|---|---|---|
| Answers that pass, all 240 cases | 0.53 | 0.60 | 0.59 |
| Single-turn cases (96) | 0.82 | 0.89 | 0.66 |
| Multi-turn cases (144), with a simulated user | 0.33 | 0.42 | 0.54 |
| Faithfulness / relevancy | 0.89 / 0.79 | 0.92 / 0.85 | 0.94 / 0.88 |
| Tokens a case | 3,650 | 3,697 | 147,375 |

- **Hybrid against Naive:** its first 10 sections hold 0.532 of a question's evidence against 0.387, and its
  answers pass 0.08 more often (0.03 to 0.13). Temporal questions gain most: 0.60 against 0.20.
- **Agentic against Hybrid:** no difference over all cases, but 0.12 more on multi-turn cases (0.03 to 0.22),
  and 0.23 less on single-turn ones, where it sometimes asks the user instead of answering. It passes most often
  on multi-hop and multi-source questions, at about 40 times the tokens.
- **The judges:** word overlap agreed with the final verdict on 0.77 to 0.82 of the required statements, and a
  second judge decided where they disagreed. A cross-check with DeepEval on a local model agrees poorly, for
  reasons found on DeepEval's side ([details](docs/evaluation/three-modes.md#the-cross-check)).

## Tech Stack

| Layer     | Technology                                                                 |
|-----------|-----------------------------------------------------------------------------|
| Backend   | Java 21, Spring Boot 3.5.16, Spring AI 1.1.8, MyBatis, PostgreSQL JDBC      |
| AI models | Spring AI `ChatClient` over DeepSeek (`deepseek-flash`), Qwen (`qwen3.8-flash`, through its OpenAI-compatible API), and Google Gemini (`gemini-3.8-flash`) |
| Database  | PostgreSQL 18 on ParadeDB (`paradedb/paradedb:0.27.2-pg18`) with the `vector` and `pg_search` (BM25) extensions; schema migrations with Flyway |
| Embeddings| Local Ollama, model `bge-m3`, 1024-dim vectors                              |
| Re-ranker | `bge-reranker-v2-m3` on Text Embeddings Inference 1.9.4, on an NVIDIA GPU (for Hybrid) |
| Frontend  | React 19, TypeScript, Vite 8, React Router 8, Tailwind CSS 4, Ant Design 6 + `@ant-design/x-markdown` |
| Realtime  | Server-Sent Events (SSE), one connection per chat session                   |

## Quick Start (Docker)

Needs Docker and [Ollama](https://ollama.com/) running on your machine. The re-ranker also needs an NVIDIA GPU
that Docker can use; without one, start everything else with `docker compose --profile app up -d frontend` as the last
command below, and set `THINKXECAI_HYBRID_RERANK_CANDIDATES=0` in `.env`, so Hybrid, the default RAG mode, searches
without it.

```bash
ollama pull bge-m3
cp .env.example .env    # set THINKXECAI_DB_PASSWORD, THINKXECAI_DEEPSEEK_API_KEY, THINKXECAI_QWEN_API_KEY
docker compose --profile app up -d
```

The first start downloads the re-ranker's image (about 3 GB) and model (2.3 GB); see
[The re-ranker](backend/CONFIGURATION.md#the-re-ranker).

Open http://localhost:5173. `docker compose --profile app down` stops everything and keeps the data.

On Linux, see [Running in Docker](backend/CONFIGURATION.md#running-in-docker); for the optional variables
(Gemini, the email tool, the run clock's zone), see
[Environment variables](backend/CONFIGURATION.md#environment-variables).

## Local Development

Needs Java 21, Maven, Node.js 22.22+, Docker, and Ollama with `bge-m3`. Start the parts in this order,
each in its own terminal, with the variables from `.env` loaded into the backend's environment.

```bash
docker compose up -d                    # PostgreSQL on localhost:5433, the re-ranker on 127.0.0.1:8081
                                        # without an NVIDIA GPU: docker compose up -d postgres,
                                        # and THINKXECAI_HYBRID_RERANK_CANDIDATES=0 in .env
ollama serve                            # if not already running; needed for uploads and knowledge-base answers

cd backend && mvn spring-boot:run       # API on http://localhost:8080; applies migrations at startup

cd ui && npm install && npm run dev     # UI on http://localhost:5173
```

Tests:

```bash
cd backend && mvn test                  # needs PostgreSQL running and .env loaded
cd ui && npm test
```

Configuration, [timeouts](backend/CONFIGURATION.md#timeouts-and-retries), and the
[database migrations](backend/CONFIGURATION.md#database-and-migrations) are described in
[backend/CONFIGURATION.md](backend/CONFIGURATION.md); the frontend's scripts and how to use the app in
[ui/README.md](ui/README.md).

## API

REST endpoints live under `/api` and return `{ "code", "message", "data" }`, with `code` `400`, `404`,
`409`, `503`, or `500` on errors, and `403` for a request not addressed to `localhost`. The rules for each
endpoint, and the SSE events, are in [backend/API.md](backend/API.md).

| Resource        | Endpoints |
|-----------------|-----------|
| Agents          | `GET /agents`<br>`POST /agents`<br>`PATCH /agents/{agentId}`<br>`DELETE /agents/{agentId}` |
| Chat sessions   | `GET /chat-sessions`<br>`POST /chat-sessions`<br>`GET /chat-sessions/{chatSessionId}`<br>`PATCH /chat-sessions/{chatSessionId}`<br>`DELETE /chat-sessions/{chatSessionId}`<br>`POST /chat-sessions/{chatSessionId}/stop`<br>`GET /chat-sessions/agent/{agentId}` |
| Chat messages   | `GET /chat-messages/session/{sessionId}`<br>`POST /chat-messages`<br>`DELETE /chat-messages/{chatMessageId}` |
| Knowledge bases | `GET /knowledge-bases`<br>`POST /knowledge-bases`<br>`PATCH /knowledge-bases/{knowledgeBaseId}`<br>`DELETE /knowledge-bases/{knowledgeBaseId}` |
| Documents       | `GET /documents`<br>`POST /documents`<br>`GET /documents/kb/{kbId}`<br>`POST /documents/upload`<br>`PATCH /documents/{documentId}`<br>`DELETE /documents/{documentId}` |
| Tools           | `GET /tools` |
| Tool packs      | `GET /tool-packs` |
| RAG modes       | `GET /rag-modes` |
| Retrieval log   | `GET /retrieval-log/session/{sessionId}` |
| Benchmark import | `GET /benchmark/import`<br>`POST /benchmark/import`<br>`GET /benchmark/import/{importId}` |
| Evaluation datasets | `GET /eval/datasets`<br>`GET /eval/datasets/{datasetId}`<br>`GET /eval/datasets/{datasetId}/cases`<br>`GET /eval/cases/{caseId}`<br>`GET /eval/strategies` |
| Evaluation runs | `GET /eval/runs?datasetId=`<br>`POST /eval/runs`<br>`GET /eval/runs/{runId}`<br>`POST /eval/runs/{runId}/stop`<br>`GET /eval/runs/{runId}/report`<br>`GET /eval/runs/{runId}/results` |
| Answer scorings | `GET /eval/runs/{runId}/scorings`<br>`POST /eval/runs/{runId}/scorings`<br>`GET /eval/scorings/{scoringId}`<br>`POST /eval/scorings/{scoringId}/stop`<br>`POST /eval/scorings/{scoringId}/resume`<br>`GET /eval/scorings/{scoringId}/report`<br>`GET /eval/scorings/{scoringId}/results`<br>`GET /eval/scorings/{scoringId}/waiting`<br>`POST /eval/scorings/{scoringId}/waiting/{itemId}`<br>`GET /eval/scorings/{scoringId}/export`<br>`GET /eval/comparisons?scorings=` |
| Live updates    | `GET /sse/connect/{chatSessionId}` (outside `/api`) |

## Project Status

Version 1.0.0 was released on 2026-11-09 and version 2.0.0 on 2026-12-25 ([CHANGELOG](CHANGELOG.md)).
Version 2 follows **measure first, then improve**: run the existing search as the Naive baseline behind an
extensible design, measure it, then add Hybrid and Agentic and measure each against it. ADR 001–067 cover
version 1, and ADR 068 onward version 2.

- [x] Phase 15 — Foundation: Flyway migrations, RAG mode and retrieval strategy registries, a RAG mode per
  agent, a run clock, the retrieval log, front matter metadata, token usage and sampling options
  (ADR 068–076)
- [x] Phase 16 — Benchmark import, retrieval evaluation, and the measured Naive baseline
  ([results](docs/evaluation/naive-baseline.md); ADR 077–083)
- [x] Phase 17 — Hybrid: keyword search (BM25), rank fusion, a re-ranker, metadata filters, and the trace of how
  each section was found. On the test split its first 10 sections hold, on average, 0.532 of a question's
  evidence, against Naive's 0.387 ([results](docs/evaluation/hybrid-vs-naive.md); ADR 084–091)
- [x] Phase 18 — Agentic: the model searches with its own tools, plus typed read-only data tools. On the test split
  its first 10 sections hold, on average, 0.403 of a question's evidence, against Hybrid's 0.530; everything it
  retrieved, 53 sections on average, holds 0.812, which is not comparable with Hybrid's 0.530 over 10
  sections. Its answers are measured in Phase 19 ([results](docs/evaluation/agentic-vs-hybrid.md); ADR 092–098)
- [x] Phase 19 — Answer, trajectory, and multi-turn evaluation, with a comparison of scorings and a cross-check by
  DeepEval. On the test split answers pass 0.53 of the time for Naive, 0.60 for Hybrid and 0.59 for Agentic. Agentic
  passes more often than the other modes on multi-turn cases (0.54 against Hybrid's 0.42) and less often on
  single-turn ones (0.66 against 0.89), where it sometimes asks the user instead of answering
  ([results](docs/evaluation/three-modes.md); ADR 099–101)
- [x] Phase 20 — Sending that is safe to repeat, runs saved step by step, a chat that resumes and shows answers
  as they are written, an overview page, and release 2.0.0. Feedback on chat answers moved to a later version
  (ADR 102–106)

<details>
<summary>Version 1.0.0 phases (all done, verified end to end against a real model)</summary>

- [x] Phase 1 — Repository baseline (`docker-compose.yml`, `backend/`, `ui/`)
- [x] Phase 2 — Database schema (core tables + sample e-commerce data)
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
- [x] Phase 14 — End-to-end verification, and the fixes from the design reviews

</details>

## Project Structure

```
ThinkXecAI/
├── backend/                     Spring Boot application
│   ├── API.md                   Endpoint rules and SSE events
│   ├── CONFIGURATION.md         Environment variables, Docker, migrations, timeouts
│   └── src/main/
│       ├── java/com/thinkxecai/
│       │   ├── agent/           Think-Execute runtime: runner, scheduler, run clock
│       │   │   ├── memory/      Chat memory window sent to the model
│       │   │   ├── model/       Chat client registry (DeepSeek, Qwen, Gemini)
│       │   │   └── tool/        Fixed and optional tools (database, email, date, ...)
│       │   ├── conditions/      Case conditions: the fields, the reading of each message, the merge rules
│       │   ├── rag/
│       │   │   ├── mode/        RAG modes and their registry (Naive, Hybrid, Agentic)
│       │   │   ├── retrieval/   Retrieval strategies and their stages: search, fusion, re-ranker
│       │   │   └── tool/        Agentic's knowledge tools: search, neighbouring sections, documents
│       │   ├── controller/      REST endpoints
│       │   ├── service/         Facade services, Markdown parsing, embeddings, SSE
│       │   ├── mapper/          MyBatis mappers
│       │   ├── model/           Entities, DTOs, stored metadata types
│       │   ├── converter/       Entity ↔ DTO mapping
│       │   ├── config/          Model clients, Ollama, OpenAPI, host check, CORS
│       │   └── exception/       Error handling into the API envelope
│       └── resources/
│           ├── db/migration/    Flyway migrations (V1, V2, ...)
│           └── mapper/          MyBatis SQL
├── ui/                          React + TypeScript + Vite frontend (Nginx in Docker)
│   └── src/
│       ├── api/                 Typed API client, types generated from OpenAPI
│       ├── components/          Chat trace, agent forms, views, dialogs
│       ├── contexts/            Shared agents, chats, knowledge bases, tools, RAG modes, datasets
│       ├── hooks/               Data loading, polling, chat stream, undoable delete
│       └── layout/              Icon rail, sidebar, content area
├── docs/adr/                    Architecture decision records (v1, v2)
├── .github/workflows/           Backend tests, frontend tests, build and API contract check
├── .impeccable/                 Snapshots of the UI design reviews
└── docker-compose.yml           PostgreSQL and the re-ranker; profile app adds backend and frontend
```

## License

[MIT](LICENSE)
