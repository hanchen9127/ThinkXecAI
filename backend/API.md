# API

The backend's REST and SSE API. The [README](../README.md) lists the endpoints; this file gives their rules.
How to run and configure the backend is in [CONFIGURATION.md](CONFIGURATION.md).

## Conventions

All JSON endpoints live under `/api` (for example `http://localhost:8080/api/agents`) and return one
envelope:

```json
{ "code": 200, "message": "success", "data": { } }
```

The HTTP status is always 200. An error sets `code`, an English `message`, and `data: null`:

| `code` | When                                                                                         |
|--------|----------------------------------------------------------------------------------------------|
| `400`  | Invalid input; the message names the field                                                   |
| `404`  | A missing resource                                                                           |
| `409`  | A conflict, such as a user message to a session whose agent was deleted                      |
| `503`  | A service the request needs did not answer, such as Ollama while it loads its model         |
| `500`  | Anything else (a generic message)                                                            |

The one exception is a request whose `Host` is not `localhost` or `127.0.0.1`: it never reaches the API
and gets a real HTTP 403, with the same envelope and code `403`.

Timestamps (`createdAt`, `updatedAt`) are UTC, written without an offset (`2026-10-17T03:15:00`).

## Agents

```
GET    /agents
POST   /agents
PATCH  /agents/{agentId}
DELETE /agents/{agentId}
```

- `chatOptions.temperature` must be at least 0 and below 2, and `chatOptions.topP` above 0 and at most 1:
  the values every chat model accepts. Anything else is rejected with `400`. Both are sent with every model
  call of a run, as they were when the run started.
- `ragMode` must be one of the names `GET /rag-modes` lists, spelled exactly (`NAIVE`), or the request is
  rejected with `400`. An agent created without one gets the mode marked `isDefault`. A changed mode
  applies from the agent's next answer.
- `allowedTools` may only name optional tools (`dataBaseTool`, `emailTool`); anything else is rejected with
  `400`. Fixed tools are given to every agent.

## Chat sessions

```
GET    /chat-sessions
POST   /chat-sessions
GET    /chat-sessions/{chatSessionId}
PATCH  /chat-sessions/{chatSessionId}
DELETE /chat-sessions/{chatSessionId}
POST   /chat-sessions/{chatSessionId}/stop
GET    /chat-sessions/agent/{agentId}
```

- `POST /chat-sessions/{chatSessionId}/stop` answers `true` when the chat had a run to stop. Stopping takes
  effect between steps, and also ends the messages queued behind the run.

## Chat messages

```
GET    /chat-messages/session/{sessionId}
POST   /chat-messages
DELETE /chat-messages/{chatMessageId}
```

- `POST /chat-messages` accepts user messages only; sending one starts the agent.
- A tool message's `metadata.toolResponse.failure` is `null` on success, or `UNKNOWN_TOOL`,
  `INVALID_ARGUMENTS`, `REFUSED`, or `TOOL_ERROR`.
- An assistant message from a model call carries `metadata.usage`
  `{ promptTokens, completionTokens, totalTokens }` when the provider reported it; a usage of all zeros
  counts as not reported. The numbers are the provider's own: Qwen counts its thinking inside
  `completionTokens`, while Gemini, by its API documentation, counts it only in `totalTokens`.

## Knowledge bases

```
GET    /knowledge-bases
POST   /knowledge-bases
PATCH  /knowledge-bases/{knowledgeBaseId}
DELETE /knowledge-bases/{knowledgeBaseId}
```

- Deleting a knowledge base removes it from every agent that used it.
- **Embedding identity** (ADR 078). A knowledge base records what made its vectors: the provider (`ollama`),
  the model (`bge-m3`), the model's digest as Ollama lists it, the dimensions (1024), and what is embedded
  (`title`). Its first upload records it; a knowledge base without chunks, new or emptied by deleting its
  documents, takes the current one at its next upload. The current identity is read from Ollama before
  every embedding, so a model pulled again is seen at once. Responses do not show it.
- A search fails, returning no sections, when any knowledge base it covers holds chunks of another
  identity, or of none (chunks stored before identities were recorded). A run then ends with its usual
  notice, "The agent could not finish this request: knowledge search is not available."; the server log
  names each such knowledge base and every differing value. An upload into one is refused (below).

## Documents

```
GET    /documents
POST   /documents
GET    /documents/kb/{kbId}
POST   /documents/upload
PATCH  /documents/{documentId}
DELETE /documents/{documentId}
```

`POST /documents/upload` takes a `multipart/form-data` form with `kbId` and one `file`. The upload either
fully succeeds or leaves no document, chunk, or file behind.

**The file.** A UTF-8 Markdown file (`.md` or `.markdown`, at most 1 MB, no NUL characters) with at least
one and at most 500 headings with text.

**Sections.** Each heading starts a section. The section titles are embedded, and the original Markdown
below each heading is stored as the chunk, with its section number and heading path (the titles of the
headings that enclose it).

**Front matter.** A file whose first line is `---` starts with YAML front matter, closed by a line `---`
or `...`. It is stored as the document's source metadata; it never becomes a section, is never embedded,
and does not appear in document responses.

| Key                                                         | Type                                  |
|-------------------------------------------------------------|---------------------------------------|
| `doc_id`                                                    | Text, at most 200 characters          |
| `doc_type`, `authority`, `language`                         | Text                                  |
| `product_areas`, `supersedes`, `error_codes`, `rule_ids`    | List of text                          |
| `api_versions`                                              | List of text, or `all_supported`      |
| `effective_from`, `effective_to`                            | `yyyy-MM-dd` date, or null            |
| Any other key                                               | Kept as YAML reads it; a date as text |

**Refused uploads.**

- With `400` naming `file`: front matter that does not parse, is not key: value pairs, or is never closed;
  a known key with the wrong type; or a key that is not text, a NUL character, a number over 1,000 digits,
  or a value JSON cannot hold. So a file cannot start with a thematic break.
- With `409`: a `doc_id` already used in the knowledge base.
- With `409` naming `kbId`: the knowledge base holds sections embedded with another, or no recorded,
  embedding identity (see Knowledge bases). The message says to delete its documents and upload them again,
  or use a new knowledge base; the server log gives the values. It is refused before anything is embedded,
  and again when saving, so two uploads at once never leave two identities.

## Tools

```
GET    /tools
```

Returns every tool a person sees, fixed ones first (not `terminate`), as
`{ name, callName, label, description, type }`: `name` is what an agent's `allowedTools` stores, `callName`
what the model calls, and `label` what the UI shows.

## RAG modes

```
GET    /rag-modes
```

Lists the RAG modes the backend has, in the order to offer them, as `{ name, label, description, isDefault }`.

## Retrieval log

```
GET    /retrieval-log/session/{sessionId}
```

Lists a chat's retrievals, oldest first. Each entry has:

- `triggerMessageId`: the user message it was made for;
- `kind` (`RETRIEVAL`), `mode`, `strategy`, `query`, `filters`, `kbIds`, `durationMs`;
- `chunks`: the sections as the model saw them, each with its ids, `title`, `content`, `documentName`,
  `kbName`, `rank`, and a `provenance` of `denseRank`, `keywordRank`, `fusedScore`, `rerankScore` (null
  where a stage did not run);
- `toolMessageId`, `toolName`, `recordIds`: for data tools, null for now.

## Benchmark import

```
POST   /benchmark/import
GET    /benchmark/import/{importId}
```

Imports the benchmark release in the folder `THINKXECAI_DATASET_PATH` names ([CONFIGURATION.md](CONFIGURATION.md),
ADR 077). `POST` takes no body. It checks the release, records an import, and answers at once with the
import and `status` `RUNNING`; the import runs in the background, and `GET` reads it until `status` is
`COMPLETED` or `FAILED`. An import has `id`, `releaseId`, `datasetId` (null until its dataset exists),
`status`, `reason` (why it failed, else null), `report` (when completed, else null), `startedAt`, and
`finishedAt` (null while it runs).

- **The release check.** The release's `release_manifest.json` must match the SHA-256 in its
  `release_manifest.sha256`, and each file the import reads (the documents, the chunk index, and the case
  file) must match the hash the manifest lists for it; a file under the corpora that the manifest does not
  list, a document the chunk index does not know, a document whose front matter has no `doc_id` or another
  than the chunk index gives it, two documents of a corpus with the same `doc_id`, and a case the
  evaluation cannot store are refused too. A refusal is `400` with the message
  `The benchmark release cannot be imported: <what and where>.`, and nothing is recorded.
- **What it creates.** One dataset per release id, and one knowledge base per corpus, named
  `<release id> · <corpus>`, which shows in the knowledge-base list like any other. Each document goes
  through the normal upload path (so its sections are embedded) unless a document with its `doc_id` is
  already in that knowledge base. Each case is stored once per dataset.
- **Alignment.** Each piece of a case's document evidence is matched to the one chunk of its document whose
  heading is the evidence's section. A piece that does not match stays with a reason:
  `NOT_IN_CHUNK_INDEX`, `DOCUMENT_NOT_IMPORTED`, `NO_CHUNK_WITH_HEADING`, or `SEVERAL_CHUNKS_WITH_HEADING`.
  A case with every piece matched is `ALIGNED`, otherwise `PARTIAL`. Every import aligns every case of
  the release again, against the chunks stored then.
- **The report.** `knowledgeBases`, `documents`, and `cases` in the release, `alignedCases`,
  `partialCases`, and `unaligned`: each piece that did not match, as `{ caseId, evidenceId, reason }`.
- **Failure and resuming.** When a step fails, the import is `FAILED` with a `reason` naming the step,
  and what it finished stays. Importing the same release again continues from there; importing a
  completed release again adds nothing. An import still `RUNNING` when the backend stopped is marked
  `FAILED` by the next `POST`. So only one backend may run imports against a database: a `POST` to a
  second one would mark the first one's import `FAILED`.

| `code` | When                                                                                         |
|--------|----------------------------------------------------------------------------------------------|
| `400`  | `THINKXECAI_DATASET_PATH` is not set or is not a readable folder, or the release check fails  |
| `404`  | `GET` of an unknown import id                                                                |
| `409`  | An import is already running, or the release id is already imported from a different manifest |

## Outside `/api`

- `GET /health` and `GET /sse-test` return plain text `ok`.

## Live updates (SSE)

```
GET    /sse/connect/{chatSessionId}        text/event-stream
```

- An `init` event on connect, then `message` events carrying JSON of the form
  `{ "type": ..., "payload": { "message", "statusText", "done" }, "metadata": { "chatMessageId" } }`.
- Connecting to a chat that already has a stream sends the old one a `replaced` event and closes it.
- An unknown or deleted chat gets a real HTTP 404, so the browser stops reconnecting.

## API contract

The backend describes its API with OpenAPI (`/v3/api-docs`), and the frontend's request and response types
are generated from it into `ui/src/api/schema.d.ts`. After changing the API, run the backend tests (they
export `backend/target/openapi.json`), then `npm run gen:api` in `ui/`, and commit the regenerated file.
The `build / contract` CI job fails when the two sides differ.
