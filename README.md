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

- **Think-Execute agent loop:** the backend calls the model, runs the tools it asks for and stores every step until
  it answers.
- **Configurable agents:** each agent has its own prompt, model, RAG mode, tools, knowledge bases and sampling.
- **Three RAG modes:** Naive searches by vector, Hybrid adds keyword search and a re-ranker, and Agentic lets the
  model search and look records up itself.
- **Markdown knowledge bases:** uploads are split by heading and embedded locally, and their front matter becomes
  filterable metadata.
- **Evaluation:** import a benchmark, run any agent against its cases, judge the answers and compare the modes side
  by side.
- **Observability:** every retrieval is stored and shown in the chat with how each section was ranked, and every
  model reply's tokens are stored.
- **Guarded tools:** database and record lookups are read-only and limited, and email goes only to an allowlist.
- **Reliable live chat:** messages are safe to resend, a run cut off by a restart is marked interrupted, and
  answers stream as they are written.
- **Overview page:** the home page says what the app is for and where to start.
- **Engineered to last:** database migrations, API types checked in CI and over 2,400 automated tests on every pull
  request.

Out of scope by design: authentication, multi-tenancy, WebSocket transport, document formats other than Markdown,
and a phone layout.

## Results

Measured on a benchmark's 240 test cases, kept outside the repository, with every agent answering on
`deepseek-flash`. Only scores are published. The full reports, with their setups and 95% intervals, are in
[docs/evaluation/](docs/evaluation/three-modes.md).

| | Naive | Hybrid | Agentic |
|---|---|---|---|
| Answers that pass, all 240 cases | 0.53 | 0.60 | 0.59 |
| Single-turn cases (96) | 0.82 | 0.89 | 0.66 |
| Multi-turn cases (144), with a simulated user | 0.33 | 0.42 | 0.54 |
| Faithfulness / relevancy, an indication only* | 0.89 / 0.79 | 0.92 / 0.85 | 0.94 / 0.88 |
| Tokens a case | 3,650 | 3,697 | 147,375 |

\* Each mode is judged against the sources it retrieved, so the modes are not judged against the same sources.

- **Hybrid against Naive:** its first 10 sections hold 0.532 of a question's evidence against 0.387, and its
  answers pass 0.08 more often (0.03 to 0.13). Temporal questions gain most: 0.60 against 0.20.
- **Agentic against Hybrid:** no clear difference over all cases (−0.02), but 0.12 more on multi-turn cases
  (0.03 to 0.22), and 0.23 less on single-turn ones, where it sometimes asks the user instead of answering. It
  passes more often than the other modes on multi-hop and multi-source questions, at about 40 times the tokens.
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

| Resource | Paths |
|---|---|
| Agents, chats and messages | `/agents`, `/chat-sessions`, `/chat-messages`, `/case-conditions` |
| Knowledge | `/knowledge-bases`, `/documents`, `/retrieval-log` |
| Tools and modes | `/tools`, `/tool-packs`, `/rag-modes` |
| Evaluation | `/benchmark/import`, `/eval/datasets`, `/eval/cases`, `/eval/strategies`, `/eval/runs`, `/eval/scorings`, `/eval/comparisons` |
| Overview | `/overview` |
| Live updates | `/sse/connect/{chatSessionId}` (outside `/api`) |

## Project Status

Version 1.0.0 was released on 2026-11-09 and version 2.0.0 on 2026-12-25 ([CHANGELOG](CHANGELOG.md)).
Version 2 follows **measure first, then improve**: run the existing search as the Naive baseline behind an
extensible design, measure it, then add Hybrid and Agentic and measure each against it. ADR 001–067 cover
version 1, and ADR 068 onward version 2.

- [x] Phase 15 — Foundation: migrations, mode and strategy registries, the run clock, the retrieval log, metadata,
  token usage and sampling (ADR 068–076)
- [x] Phase 16 — Benchmark import, retrieval evaluation and the Naive baseline
  ([results](docs/evaluation/naive-baseline.md); ADR 077–083)
- [x] Phase 17 — Hybrid: BM25, rank fusion, a re-ranker and metadata filters
  ([results](docs/evaluation/hybrid-vs-naive.md); ADR 084–091)
- [x] Phase 18 — Agentic, with typed read-only data tools ([results](docs/evaluation/agentic-vs-hybrid.md);
  ADR 092–098)
- [x] Phase 19 — Answer, tool-use and multi-turn evaluation, compared across the modes
  ([results](docs/evaluation/three-modes.md); ADR 099–101)
- [x] Phase 20 — Reliable sending, resuming and streaming, an overview page, and release 2.0.0 (ADR 102–106)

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
├── backend/             Spring Boot application; API.md and CONFIGURATION.md describe its API and settings
├── ui/                  React + TypeScript + Vite frontend; ui/README.md describes the app's pages
├── eval-crosscheck/     Script that cross-checks the judges with DeepEval on a local model
├── docs/adr/            Architecture decision records (v1, v2)
├── docs/evaluation/     Measured results of the RAG modes
├── .github/workflows/   Backend tests, frontend tests, build and API contract check
├── .impeccable/         Snapshots of the UI design reviews
└── docker-compose.yml   PostgreSQL and the re-ranker; profile app adds backend and frontend
```

## License

[MIT](LICENSE)
