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
| `409`  | A conflict, such as a user message to a session whose agent was deleted, or a change to an agent while it is being evaluated |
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
- `ragMode` must be one of the names `GET /rag-modes` lists, spelled exactly (`NAIVE`, `HYBRID`, `AGENTIC`), or the request is
  rejected with `400`. An agent created without one gets the mode marked `isDefault` (`HYBRID`). A changed mode
  applies from the agent's next answer.
- `allowedTools` may only name optional tools (`dataBaseTool`, `emailTool`); anything else is rejected with
  `400`. Fixed tools are given to every agent.
- `allowedToolPacks` may only name data tool packs that `GET /tool-packs` lists (`payment_platform`), at most 50;
  anything else, or a null entry, is rejected with `400`, and a name given twice is kept once. A pack's tools are
  offered only in a mode that offers packs, which today is Agentic; Naive and Hybrid keep the list and offer
  none (ADR 083).
- While an Agentic evaluation run asks its cases of an agent (see Evaluation runs), changing or deleting that
  agent is refused with `409`: "This agent is being evaluated; stop the run or wait until it finishes."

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
- `evalRunId` is null for a chat. A session an Agentic evaluation run made (ADR 097) carries the run's id: no list
  gives it, `GET /chat-sessions/{chatSessionId}`, its messages, its retrieval log and its conditions read it, and
  renaming or deleting it, sending it a message, or deleting one of its messages is refused with `409`: "This
  session belongs to an evaluation run and cannot be changed."

## Chat messages

```
GET    /chat-messages/session/{sessionId}
POST   /chat-messages
DELETE /chat-messages/{chatMessageId}
```

- Each message has `seq`, its number in its session: 1 for the first saved, then one more for each message saved,
  never given again after a deletion (ADR 103). `GET /chat-messages/session/{sessionId}` returns the messages in
  that order and takes `after`, a number: with it, only the messages numbered above it come back, so a client that
  has seen up to `seq` 12 reads `?after=12` for the rest. A negative `after` gets `400`.
- `POST /chat-messages` accepts user messages only; sending one starts the agent. It takes `sessionId`,
  `requestId` and `content`, all required. `requestId` is a UUID the client makes for each message, unique within
  the session (ADR 102): posted again with the same content, it returns the message saved the first time and starts
  no run; with other content it gets `409` "This request id was already used for another message.". A client whose
  request failed sends the same id again, so a message the backend saved before the failure is kept once.
- A tool message's `metadata.toolResponse.failure` is `null` on success, or `UNKNOWN_TOOL`,
  `INVALID_ARGUMENTS`, `REFUSED`, `TOOL_ERROR`, or `TRUNCATED`. `TRUNCATED` marks a call whose result was cut:
  a data tool list at 50 records (the 50 newest), a document read at 30 sections, or a document list at 50
  documents. The call worked. In Agentic, a repeated call and a call past the run's tool limit are `REFUSED`;
  a call that ended in `TOOL_ERROR` may be repeated (ADR 095).
- An Agentic run that asked the user (ADR 096) ends with an assistant message whose `content` is the question and
  whose `metadata.askUser` is `{ missingFields, question }`. The user's answer is an ordinary `POST /chat-messages`.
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
POST   /knowledge-bases/{knowledgeBaseId}/re-embed
```

- Deleting a knowledge base removes it from every agent that used it. Changing or deleting one is refused with `409`
  while an Agentic evaluation run evaluates an agent that uses it.
- **Embedding identity** (ADR 078). A knowledge base records what made its vectors: the provider (`ollama`),
  the model (`bge-m3`), the model's digest as Ollama lists it, the dimensions (1024), and what is embedded
  for each section (the configured input, ADR 081: `title`, `title-content`, or `path-content`). Its first upload records it; a knowledge base without chunks, new or emptied by deleting its
  documents, takes the current one at its next upload. The current identity is read from Ollama before
  every embedding, so a model pulled again is seen at once. Responses do not show it.
- A search fails, returning no sections, when any knowledge base it covers holds chunks of another
  identity, or of none (chunks stored before identities were recorded). A run then ends with its usual
  notice, "The agent could not finish this request: knowledge search is not available."; the server log
  names each such knowledge base and every differing value. An upload into one is refused (below).
- **Re-embed** (ADR 081). `POST /knowledge-bases/{knowledgeBaseId}/re-embed` takes no body. It embeds every
  section of the knowledge base again from its stored title, heading path, and content with the current
  identity, replaces each section's vector without changing its id, records that identity, and answers when
  done with `{ kbId, chunks }`, the number of sections embedded again. Documents, files, and anything that
  refers to a section, such as evaluation cases and runs, are kept. It is all or nothing: if the embedding
  service fails, nothing changes. Uploads into the knowledge base, and deleting it or its documents, wait
  while it stores its vectors; a section deleted while it was embedding is not counted, and a section added
  while it was embedding refuses it with `409` naming `kbId`, changing nothing (re-embed again). A knowledge
  base without sections answers `chunks: 0` and keeps its identity. An unknown knowledge base, or one deleted
  meanwhile, gets `404`. A document deletion now also takes its knowledge base's lock, as an upload does, and
  answers `404` if the knowledge base was deleted while it waited.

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

**Sections.** Each heading starts a section. Each section is embedded from the configured input (its heading
path and text by default; see `THINKXECAI_EMBEDDING_INPUT` in CONFIGURATION.md), and the original Markdown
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
  embedding identity (see Knowledge bases). The message says to re-embed the knowledge base, delete its
  documents and upload them again, or use a new knowledge base; the server log gives the values. It is refused before anything is embedded,
  and again when saving, so two uploads at once never leave two identities.

## Tools

```
GET    /tools
```

Returns every tool a person sees, fixed ones first (not `terminate`), as
`{ name, callName, label, description, type }`: `name` is what an agent's `allowedTools` stores, `callName`
what the model calls, and `label` what the UI shows.

## Tool packs

```
GET    /tool-packs
```

Lists the data tool packs an agent can be given, by name, as `{ name, label, description, tools }`, each tool
as `{ name, group, description }`. The pack `payment_platform` has 20 read-only lookups of the records a
benchmark import stores, in four groups (ADR 094): `query_accounts`, `query_payments`, `query_webhooks`, and
`get_runtime_state`. Each takes the account and environment (all but `get_service_status`) and an optional
`asOf` no later than the run's clock, and returns at most 50 records as they were at that time.

## RAG modes

```
GET    /rag-modes
```

Lists the RAG modes the backend has, in the order to offer them, as
`{ name, label, description, isDefault, offersDataToolPacks }`: `NAIVE`, `HYBRID` (the default) and `AGENTIC`.
`offersDataToolPacks` is true where an agent's data tool packs are offered, today only for `AGENTIC`.

Agentic (ADR 095) attaches nothing to the question: the model searches and reads the agent's knowledge bases with
four tools, as often as it needs, and uses the agent's data tool packs:

- `knowledgeSearch`: the Hybrid pipeline as configured, with a `query` and optional `effectiveAt`, `apiVersion`,
  `docTypes`, `errorCodes` and `knowledgeBaseIds`; returns the best 10 sections.
- `readNeighbours`: the sections `before` and `after` one section (0–2 each, 1 by default), in document order.
- `readDocument`: a document's sections in order, at most 30, with its front matter.
- `listDocuments`: documents by name, at most 50, each with its section count and, from its front matter, `title`,
  `doc_type`, `effective_from`, `effective_to`, `api_versions` and `error_codes` where it has them.

The first three name each document once, in `documents` as `{ doc, documentId, document }`, and give each section as
`{ sectionId, doc, headingPath, content }`. A section the run has already returned has `"alreadyReturned": true` in
place of `content` (ADR 098). The retrieval log keeps every section whole.

A run makes at most 12 model calls and 30 tool calls, set in `thinkxecai.rag.agentic.*`. A call that repeats an
earlier one with the same arguments is refused, unless the earlier one ended in `TOOL_ERROR`; an email that
Gmail did not answer in time is not sent again in that run. The last model call, and every call once the tool
calls are used, is offered no tools and asked to answer from what it has. A run whose last reply still asks for
tools ends with the notice "The agent used its 12 model calls without finishing the request."

An Agentic run also has `ask_user`, with `missingFields` (1–20 names, such as `environment`, or other facts such
as a symptom) and `question` (at most 1,000 characters). It counts as a tool call; after the reply's other calls
have run, the run ends with its question as the reply (see Chat messages). Before each Agentic run, one model call
that is not among the 12 reads the case conditions from the new message (see Case conditions).

A data tool that requires a scope field, such as `accountId` or `environment`, is offered only when the run starts
with a value for each it requires (ADR 098); without them the payment platform's pack offers only
`get_service_status`, and the model is told what the other tools wait for. All are offered in a run whose
reading failed; a later run asks for the values again.

## Case conditions

```
GET    /case-conditions/session/{sessionId}
```

Lists what each user message of an Agentic chat gave as case conditions (ADR 096), oldest first; empty for a chat
never read, and `404` for an unknown session. Each entry has:

- `messageId`: the user message read; `failed`: true when the reading failed, which stores no changes;
- `changes`: what the message changed, each `{ field, kind, value, action, replaces }`, where `kind` is `SCOPE`
  (such as `accountId` or `environment`), `ID` (a kind of id, such as `paymentId`) or `VALUE` (`asOf`,
  `apiVersion`), `action` is `SET` or `CLEAR`, and `replaces` is the value a `SET` corrected, or null;
- `conditions`: the conditions after the message, each `{ field, values }`, a scope field or value with one
  value and an id kind with its ids.

The fields are the agent's data tool packs' scope fields and id kinds, plus `asOf` and `apiVersion`. A new value
corrects the old one; a changed scope field clears the ids the same message did not repeat. Deleting a user
message (`DELETE /chat-messages/{chatMessageId}`) deletes its reading, so what it gave is undone and an id it
cleared comes back. A value a later message only repeated goes too, since a repeat stores nothing.

## Retrieval log

```
GET    /retrieval-log/session/{sessionId}
```

Lists a chat's retrievals, oldest first. Each entry has:

- `triggerMessageId`: the user message it was made for;
- `kind` (`RETRIEVAL` for the search made before a Naive or Hybrid run, `DATA_TOOL` for a data tool call,
  `KNOWLEDGE_TOOL` for an Agentic search or read), `mode`, `strategy`, `query`, `filters`,
  `kbIds`, `durationMs`;
- `chunks`: the sections as the model saw them, each with its ids, `title`, `content`, `documentName`,
  `kbName`, `rank`, a `provenance` of `denseRank`, `keywordRank`, `fusedScore`, `rerankScore` (null where a
  stage did not run or a search did not find the section), and the document's `metadata` at retrieval:
  `docType`, `effectiveFrom`, `effectiveTo` (each null when not given), `apiVersions` (`["all_supported"]`
  for every version), and `errorCodes` (each an empty list when not given). `metadata` is null when the
  document has none of them, and for a retrieval logged before they were kept (ADR 091);
- `toolMessageId`, `toolName`, `recordIds`: for a `DATA_TOOL` entry, the tool message that holds the result,
  the tool, and the evidence ids of the records returned (`sql:payment:…`, `runtime:req:…`); its `query` is the
  call's arguments as JSON with the time used as `asOf`, and `filters`, `kbIds` and `chunks` are empty. A call
  refused before it ran has no entry. Null for a `RETRIEVAL` entry;
- for a `KNOWLEDGE_TOOL` entry, `toolMessageId` and `toolName` as for a data tool, `kbIds` the knowledge bases
  read and `chunks` the sections returned, with `recordIds` null. A `knowledgeSearch` entry has the strategy
  `hybrid`, its query and filters, and each section's provenance; a `readNeighbours` or `readDocument` entry
  has no strategy, its arguments as `query`, empty `filters` and no provenance, and each section's `rank` is its
  place in the result. A failed or refused call, and every `listDocuments` call, has no entry.

## Benchmark import

```
GET    /benchmark/import
POST   /benchmark/import
GET    /benchmark/import/{importId}
```

Imports the benchmark release in the folder `THINKXECAI_DATASET_PATH` names ([CONFIGURATION.md](CONFIGURATION.md),
ADR 077). `POST` takes no body. It checks the release, records an import, and answers at once with the
import and `status` `RUNNING`; the import runs in the background, and `GET` reads it until `status` is
`COMPLETED` or `FAILED`. An import has `id`, `releaseId`, `datasetId` (null until its dataset exists),
`status`, `reason` (why it failed, else null), `report` (when completed, else null), `startedAt`, and
`finishedAt` (null while it runs). `GET /benchmark/import` lists every import, the latest started first, each
as `GET …/{importId}` gives it.

- **The release check.** The release's `release_manifest.json` must match the SHA-256 in its
  `release_manifest.sha256`, and each file the import reads (the documents, the chunk index, the case
  file, and the record files) must match the hash the manifest lists for it; a file under the corpora that
  the manifest does not list, a document the chunk index does not know, a document whose front matter has no
  `doc_id` or another than the chunk index gives it, two documents of a corpus with the same `doc_id`, and a
  case the evaluation cannot store are refused too. A refusal is `400` with the message
  `The benchmark release cannot be imported: <what and where>.`, and nothing is recorded.
- **What it creates.** One dataset per release id, and one knowledge base per corpus, named
  `<release id> · <corpus>`, which shows in the knowledge-base list like any other. Each document goes
  through the normal upload path (so its sections are embedded) unless a document with its `doc_id` is
  already in that knowledge base. Each case is stored once per dataset.
- **Records.** The release's business and runtime records (accounts, payments, API requests, and so on) are
  stored first, all or none, in the tables of the schema `payment_platform` (ADR 092); a record that does not
  fit fails the import, naming its kind, its number, and the column, or only its table when the table refuses
  it, as for a repeated id. Only a fixed list of tables and columns is
  stored. One release's records are held at a time: to import another, clear them first
  ([CONFIGURATION.md](CONFIGURATION.md#importing-another-benchmark-release)). Nothing reads them yet.
- **Alignment.** Each piece of a case's document evidence is matched to the one chunk of its document whose
  heading is the evidence's section. A piece that does not match stays with a reason:
  `NOT_IN_CHUNK_INDEX`, `DOCUMENT_NOT_IMPORTED`, `NO_CHUNK_WITH_HEADING`, or `SEVERAL_CHUNKS_WITH_HEADING`.
  A case with every piece matched is `ALIGNED`, otherwise `PARTIAL`. Every import aligns every case of
  the release again, against the chunks stored then.
- **The report.** `knowledgeBases`, `documents`, and `cases` in the release, `alignedCases`,
  `partialCases`, `unaligned` (each piece that did not match, as `{ caseId, evidenceId, reason }`), and
  `records` (how many of each kind are stored, such as `{ "payment": 3 }`; null for an import from before
  records were imported).
- **Failure and resuming.** When a step fails, the import is `FAILED` with a `reason` naming the step,
  and what it finished stays. Importing the same release again continues from there; importing a
  completed release again adds nothing. An import still `RUNNING` when the backend stopped is marked
  `FAILED` by the next `POST`. So only one backend may run imports against a database: a `POST` to a
  second one would mark the first one's import `FAILED`.

| `code` | When                                                                                         |
|--------|----------------------------------------------------------------------------------------------|
| `400`  | `THINKXECAI_DATASET_PATH` is not set or is not a readable folder, or the release check fails  |
| `404`  | `GET` of an unknown import id                                                                |
| `409`  | An import is already running, an evaluation run is running, the release id is already imported from a different manifest, or another release's records are stored |

## Evaluation datasets and cases

```
GET    /eval/datasets
GET    /eval/datasets/{datasetId}
GET    /eval/datasets/{datasetId}/cases
GET    /eval/cases/{caseId}
GET    /eval/strategies
```

Reads what is stored; nothing here changes it.

- **A dataset.** `id`, `name`, `source` (`BENCHMARK` or `MANUAL`), `releaseId` and `manifestSha256` (null for
  a dataset not imported), `createdAt`, `knowledgeBases` (`kbId`, `kbName`: what its runs search), and
  `cases`, `alignedCases`, `partialCases`. `GET /eval/datasets` lists them newest first.
- **The case list.** `GET …/cases` gives the dataset's cases by external id: `id`, `externalId`, `question`,
  `questionType`, `difficulty`, `split`, `source`, `alignmentStatus`, `documentEvidence` (its pieces of
  document evidence), and `alignedEvidence` (those that aligned). The filters `questionTypes`, `splits`, and
  `difficulties` work as a run's: repeat a parameter for several values
  (`?questionTypes=MULTI_HOP&questionTypes=SIMPLE_RETRIEVAL`); one left out does not restrict, and an empty
  value (`?splits=`) is refused with 400 naming the filter.
- **A case.** `GET /eval/cases/{caseId}` adds `datasetId`, `asOf` (UTC, or null), `apiVersionContext`,
  `referenceAnswer`, and `documents`: each piece of document evidence with `evidenceId`, `docId`, `section`,
  and either `chunk` (the chunk it aligned to: `chunkId`, and its `title`, `documentName`, and `kbName`, each
  null when the chunk is no longer stored) or `reason` (why it did not align; see Benchmark import).
- **Strategies.** `GET /eval/strategies` lists the registered retrieval strategies' names, in name order
  (today `hybrid` and `naive`); a run takes any of them. `hybrid` needs the re-ranker running, unless its re-ranking is
  turned off ([Hybrid retrieval](CONFIGURATION.md#hybrid-retrieval)).

| `code` | When                                                                                         |
|--------|----------------------------------------------------------------------------------------------|
| `400`  | A filter's value is not one of its values, a difficulty is outside 1 to 5, or a filter is given empty |
| `404`  | An unknown dataset or case                                                                   |

## Evaluation runs

```
GET    /eval/runs?datasetId=
POST   /eval/runs
GET    /eval/runs/{runId}
POST   /eval/runs/{runId}/stop
GET    /eval/runs/{runId}/report
GET    /eval/runs/{runId}/results?strategy=&k=&missesOnly=
```

A run measures how well the evidence of a dataset's cases is found. There are two kinds:

- A **retrieval run** (`kind` `RETRIEVAL`, ADR 079) scores retrieval strategies, without calling a chat model.
  `POST` takes `{ datasetId, strategies, kValues, questionTypes?, splits?, difficulties? }`: one or more distinct
  registered strategies (today `hybrid` and `naive`) and one or more distinct k values from 1 to 20.
- An **agent run** (`kind` `AGENT`, ADR 097, ADR 100) asks each case of an agent, in any mode, and scores what it
  retrieved. It calls the agent's model at least once per case. `POST` takes `{ datasetId, agentId,
  questionTypes?, splits?, difficulties? }`, without `strategies` and `kValues`: the run's one strategy is the
  agent's mode in lower case (`naive`, `hybrid` or `agentic`) and its k values are 3, 5 and 10. Each case is asked
  once: how steady the answers are is not measured (ADR 100). The agent must have
  exactly the dataset's knowledge bases and no optional tools (`allowedTools`), which could act outside the chat, as
  the email tool does.

The filters are optional and the same for both. A filter left out does not restrict; given, it lists at least one value, from
`SIMPLE_RETRIEVAL`, `MULTI_DOCUMENT`, `MULTI_HOP`, `TEMPORAL_VERSIONED`, `TOOL_USE_DIAGNOSTIC`,
`MULTI_SOURCE`; `DEV`, `TEST`; and 1 to 5. It answers at once with the run and `status` `RUNNING`; the run
goes on in the background, and `GET` reads it until `status` is `COMPLETED`, `FAILED`, or `STOPPED`.

- **Listing runs.** `GET /eval/runs` lists every run, the latest started first, each as `GET …/{runId}` gives
  it; with `datasetId`, only that dataset's (`404` for an unknown dataset).
- **What a retrieval run does.** It first rebuilds the keyword index, so sections deleted or replaced before do not change
  the rankings (ADR 089); uploads and all searches wait meanwhile. It waits at most
  5 seconds for each lock it needs, then the run ends `FAILED`. It then takes the
  dataset's cases that match the filters, in order of their external id. For each case and each strategy it
  retrieves the question once, with the largest k, over every knowledge base of the dataset and with no
  metadata filter, and scores every k from that one ranking. It creates no chat and no retrieval-log entry.
- **What an agent run does.** It rebuilds the keyword index and takes the cases in the same way. Each case is asked
  once, in a chat session of its own, as its question. In a case that holds facts back, each time an Agentic agent asks the user (`ask_user`), the simulated
  user (`THINKXECAI_SIMULATED_USER`) answers: every fact not given yet whose category has a keyword in the question,
  else its fallback reply, posted as the next user message, and the agent runs again. When the case's clarification
  turns are spent and it asks again, the case ends `ASKED_USER` without an answer. A case that gives every fact is
  asked once, and nothing answers it. The agent works as in a chat of its mode, with Agentic's limits on model and tool calls for each turn, and each turn loads the whole session, at the case's own
  moment (`asOf`), or at the run's start for a case without one. A Naive or Hybrid agent's first reply is the case's
  answer. The sections its knowledge tools, or a fixed pipeline's retrieval, returned, each once and in the order
  first returned, are scored at each k as a ranking is. The record ids
  its data tools returned are compared with those the case expects. The run judges evidence, outcomes and cost, not
  the answers; a scoring judges those afterwards (see Answer scorings). The sessions are kept, read-only (see Chat
  sessions).
- **What counts as found.** A case's relevant sections are the chunks its document evidence aligned to
  (see Benchmark import); another section of the same document is a miss. A case with no aligned evidence
  is retrieved but not measured.
- **The metrics, at each k.** `recall`: relevant sections in the top k over all relevant sections.
  `precision`: relevant sections in the top k over the sections in the top k (0 when none was returned).
  `mrr`: 1 over the rank of the first relevant section in the top k, 0 with none (its mean over cases is
  MRR). `ndcg`: relevance 1 or 0, discounted by log2(rank + 1), over the best order of as many relevant
  sections as fit in k.
- **A run.** `id`, `kind`, `datasetId`, the dataset's `releaseId` and `manifestSha256` when it started (null for a
  dataset not imported), `strategies`, `strategySettings` (each strategy's settings when the run was accepted, by
  strategy name: `candidates` and `rerankCandidates` for `hybrid`, and for `agentic`, whose searches are Hybrid's;
  none for `naive`; null for a run from before they were recorded), `agent` (agent runs only, else null: the agent
  when the run was accepted, as `id`, `name`, `ragMode` (`AGENTIC` for a run stored before ADR 100), `model`,
  `toolPacks`, `maxModelCalls`, `maxToolCalls`; the two limits are null for a Naive or Hybrid agent), `kValues` (ascending), `filters` (`questionTypes`, `splits`,
  `difficulties`, each null when not given), `embeddingIdentity` (`provider`, `model`, `digest`,
  `dimensions`, `input`: the identity the run searched with), `knowledgeBases` (`kbId`, `kbName`, `chunks`
  when it started), `status`, `reason` (why it failed, else null), `casesTotal` (the cases chosen),
  `casesDone` (the cases whose results are stored), `startedAt`, and `finishedAt` (null while it runs).
  `embeddingIdentity` and `knowledgeBases` are null until the run has read them.
- **Failure.** When the keyword index cannot be rebuilt, the run ends `FAILED` before its first case, with a reason
  naming it. In a retrieval run, the first case whose retrieval fails, for example because the embedding service or
  the re-ranker does not answer or a knowledge base was embedded with another identity, ends the run `FAILED` with
  `Case <external id>: <cause>`; no further case is
  retrieved. In an agent run, a case whose agent run ends with an
  error, such as a model service that does not answer, is stored as `FAILED` with its reason, and the run goes on to
  the next case. So is a case in which a tool broke (`TOOL_ERROR`, for example because the re-ranker did not answer)
  and did not work again: what it would have found is unknown. Any other error, such as a result that cannot be
  stored, ends the run `FAILED` as above.
- **Stop.** `POST …/stop` stops a running run before its next case; it ends `STOPPED` and keeps the
  results it finished. An agent run also stops its running case between two steps, and keeps nothing of that case.
  The answer is the run as it is at that moment. A run that is not running is returned unchanged.
- **The agent stays as it was.** While an agent run runs, changing or deleting its agent, or changing or deleting a
  knowledge base the agent uses, is refused with `409`. Uploading or deleting documents and re-embedding are not, and
  change what later cases find, as in a retrieval run.
- **One at a time.** A second run while one runs, or a run while a benchmark import or an answer scoring runs, is
  refused with `409`, and an import while a run runs too. A run still `RUNNING` when the backend stopped is marked
  `FAILED` by the next `POST`, so only one backend may run evaluations against a database.
- **The report.** `GET …/report` gives `{ runId, status, strategies, agentic }`: for each strategy, `byK` lists each
  k with `overall` and `byQuestionType` (only the types with cases). Each has `measured`, `notMeasured`,
  and `metrics`, which maps each metric's name to its mean over the measured cases, to 4 decimals, and is
  null when no case was measured. It is computed from the run's stored results only, so it does not
  change when knowledge bases do. A `COMPLETED` or `STOPPED` run has a report (a stopped run's covers the
  cases it finished).
- **The report's `agentic` part**, null for a retrieval run, is `{ overall, byQuestionType }`, with
  `{ questionType, figures }` for each type with cases. `overall` and each `figures` have:
  - `cases`, and `failed`, how many of them failed. A failed case is left out of every other figure.
  - `outcomes`: `{ outcome, cases }` for each way a case can end, 0 included: `ANSWERED`, `TERMINATED` (the agent
    ended the run itself), `ASKED_USER`, `MAX_STEPS`, and `MODEL_CALLS` (it used its model calls without finishing).
  - The means `turns` (played with the simulated user, 0 for a case that gives every fact), `modelCalls`, `toolCalls`,
    `maxPromptTokens` (the largest prompt of one model call), `totalTokens`, and
    `toolResultChars`, to 4 decimals. The tokens are the provider's own, over the cases it reported any for; a mean
    is null when no case has a value. The call that reads the question's case conditions before the run (ADR 096) is
    in neither `modelCalls` nor the tokens.
  - `sections` and `records`, each `{ measured, recall, precision }`: over every section the knowledge tools
    returned, not only the first k, and over every record the data tools returned. `measured` counts the cases that
    expect such evidence; the means are null when it is 0.
- **Per-case results.** `GET …/results` gives, for one `strategy` and one `k` the run used (both required),
  `{ runId, strategy, k, missesOnly, cases }`: each case the run stored, by external id, with `caseId`,
  `externalId`, `question`, `questionType`, `difficulty`, `split`, `measured`, `metrics` (each metric's value
  at k by name; null when not measured), `relevant` (the relevant sections the case was measured on, each
  `{ chunk, rank }`, `rank` being where it was found within k, or null), and `ranked` (the top k sections,
  each `{ rank, chunk, relevant }`). A `chunk` is `{ chunkId, title, documentName, kbName }`, the names read
  now and null for a chunk no longer stored; ranks and metrics are the stored ones and never change.
  `missesOnly=true` keeps only the measured cases with recall 0 at k. It is refused like the report while the
  run is running or when it failed.
- **A case's `agentic` part**, null for a retrieval run, has `outcome` (one of the report's, or `FAILED`), `reason`
  (why it failed, else null), `modelCalls`, `toolCalls`, `maxPromptTokens` and `totalTokens` (null when the provider
  reported none), `toolResultChars`, `sections` and `records` (each `{ recall, precision }` over all of them, or null
  when not measured), `returnedRecords` (`{ id, expected }`, in the order first returned), `expectedRecords`, and
  `sessionId`, the session to read its trace from (null once it is gone), and `turns`, how many replies the
  simulated user gave (0 for a case asked once). The counts and what was returned are over all its turns, with the
  largest prompt of one model call. A failed case is listed as not measured,
  with nothing ranked, and is never a miss.

| `code` | When                                                                                         |
|--------|----------------------------------------------------------------------------------------------|
| `400`  | A field is missing or out of range, a strategy is not registered or repeated, a k value is repeated, the dataset has no knowledge bases, or no case matches the filters; `agentId` with `strategies` or `kValues`, or neither kind given in full; an agent run that chooses a case holding facts back while `THINKXECAI_SIMULATED_USER` names no usable file; an agent whose knowledge bases are not exactly the dataset's, or that has optional tools; per-case results without `strategy` or `k`, or with one the run did not use |
| `404`  | An unknown dataset, agent, or run                                                            |
| `409`  | A run, a scoring or an import is running; the report or per-case results of a run that is running or failed |

## Answer scorings

```
POST   /eval/runs/{runId}/scorings
GET    /eval/runs/{runId}/scorings
GET    /eval/scorings/{scoringId}
POST   /eval/scorings/{scoringId}/stop
POST   /eval/scorings/{scoringId}/resume
GET    /eval/scorings/{scoringId}/report
GET    /eval/scorings/{scoringId}/results
GET    /eval/scorings/{scoringId}/export
GET    /eval/scorings/{scoringId}/waiting
POST   /eval/scorings/{scoringId}/waiting/{itemId}
```

A scoring scores the answers a completed agent run stored (ADR 099, 100), whatever its agent's mode. It reads the run's sessions and never asks the
agent again, so a run can be scored several times. The run's own rows never change. The application calls no model to
score: it checks each answer by rule, and lists each answer for a judge outside the application, who gives its
verdicts through this API.

- **Starting.** `POST /eval/runs/{runId}/scorings`, without a body, answers at once with the scoring, `RUNNING`; `GET
  /eval/scorings/{scoringId}` reads it until it is `COMPLETED`, `FAILED` or `STOPPED`. Only a `COMPLETED` agent run
  can be scored. Scorings run one at a time, never with a run or an import (see Evaluation runs), and a scoring left
  `RUNNING` by a backend that stopped is marked `FAILED` by the next run or scoring.
- **What is scored.** Every case of the run that did not fail, by external id. A case that ended `ANSWERED` or
  `TERMINATED` has an answer: the conversation's last reply that is not a question to the user, after every turn
  with the simulated user. One that ended otherwise
  (`ASKED_USER`, `MAX_STEPS`, `MODEL_CALLS`) has none, is counted as without an answer, and is not judged. A case that
  cannot be scored ends the scoring `FAILED`, naming the case.
- **Word overlap** checks each required statement: it is supported when, with whitespace removed, the answer holds the
  statement or at least half of its distinct character pairs.
- **The trajectory, by rule.** `toolsUsed`: the case's required tools that returned something (a corpus's search tool
  when a knowledge tool returned a section of that corpus, a data tool's group when one of its operations returned).
  `steps`: the case's expected steps completed: its searches, its lookups, and its conclusion, complete when every
  required statement is supported. `callsWasted`: knowledge and data tool calls that returned no section or record
  not already returned, failed and refused ones included. `onlySupportCases`: whether the answer rests only on
  sections of the support cases' corpus, named by `THINKXECAI_SUPPORT_CORPUS`; null when that is not set. The
  trajectory is not measured for a Naive or Hybrid case, whose retrieval is fixed, so all four are null for it, and
  it is in none of their means.
- **Completed, then judged.** A scoring is `COMPLETED` once every case is scored by rule. Each answer then waits for
  the judge, and a required statement the judge decided against word overlap waits for a second judge.
- **Stop and resume.** `POST …/stop` stops a running scoring before its next case; it ends `STOPPED` and keeps the
  cases it scored. `POST …/resume` scores the cases a `FAILED` or `STOPPED` scoring has left, or one a stopped backend
  left `RUNNING`, and answers with it `RUNNING`.
- **A scoring.** `id`, `runId`, `supportCorpusSet` (whether `onlySupportCases` was measured), `status`, `reason` (why
  it failed, else null), `casesTotal` (the run's cases that did not fail), `casesDone`, `startedAt` and `finishedAt`
  (null while it runs). `GET /eval/runs/{runId}/scorings` lists a run's scorings, the latest started first.
- **The report.** `GET …/report` gives `{ scoringId, overall, byQuestionType, byDifficulty }`, with
  `{ questionType, figures }` for each type with cases and `{ difficulty, figures }` for each difficulty with cases,
  from 1 to 5. `overall` and each `figures` have `cases`, `answered`, `noAnswer`, `judged` (answered cases
  whose pass is decided), `passed`, `waiting` (answered cases whose pass waits; a case that already fails is judged,
  even while a disputed statement of it is still listed as waiting), `passRate` (passed of judged),
  `passRateAllCases` (passed of all cases), and the means of each case's share, to 4 decimals: `faithfulness`,
  `relevancy`, `toolsUsed`, `steps` and `callsWasted`. A mean is null when no case has the value. `onlySupportCases`
  is the share of answers so flagged, null when not measured. `overlapAgreement` is, over the settled required
  statements of answered cases, the share where word overlap matched the final verdict (the judge's, or the second
  judge's when disputed), pooled over the statements; null when there is none. A case passes when every required statement is
  supported and no forbidden one is made; one unsupported or made decides it, even while another statement waits.
- **Per-case results.** `GET …/results` gives each case, by external id: `caseId`, `externalId`, `question`,
  `questionType`, `answered`, `passes` (null without an answer, or while it waits), `waits` (whether anything of it
  waits), `judgedBy` (the judge of its answer, null until judged), `statements` (the required, then the forbidden
  ones, each `{ kind, position, text, holds, reason, decidedBy }`, `holds` null while it waits), `claims` (the
  answer's claims as its judge gave them, each `{ text, relevant, supported }`; null until judged), and `faithfulness`, `relevancy`, `toolsUsed`,
  `steps` and `callsWasted`, each `{ counted, total, share }` or null (`faithfulness` and `relevancy` until judged or
  without claims, `steps` while the conclusion waits), and `onlySupportCases`. Both the report and the results are
  read from the verdicts given so far, and are refused with `409` until the scoring is `COMPLETED`.
- **The export.** `GET …/export` gives `{ scoringId, runId, ragMode, cases, leftOut }` for the cross-check outside the
  application (ADR 101): each judged case, by external id, as `{ caseId, externalId, questionType, difficulty,
  question, answer, sources, statements, faithfulness, relevancy }`. `sources` are what its judge was shown: the tool
  results, or a Naive or Hybrid run's retrieved sections. `statements` are as in the results, with final verdicts. A
  case without an answer is left out, and so is a judged case whose chat session was deleted since: `leftOut`
  counts those, and the cross-check warns of them and records them in its summary. It is `409` until the scoring is completed with nothing waiting. It holds the
  benchmark's text, so keep it out of the repository.
- **The waiting list.** `GET …/waiting` lists what waits: first each answer not yet judged, by case, then each
  disputed statement. Each item is `{ id, kind, question, answer, required, forbidden, toolResults, statement }`.
  `kind` `ANSWER` (its `id` is the case's) lists the required and forbidden statements and what the answer was given,
  `statement` null: an Agentic case's tool results, of every turn, oldest first; a Naive or Hybrid case's retrieved
  sections, each its title and then its text (what one of its fixed tools, such as the date, returned is not listed). `kind` `REQUIRED` (its `id` is the statement's) gives only the `statement`, the others
  null. No earlier verdict, and nothing of why an item waits, is listed.
- **A judgement.** `POST …/waiting/{itemId}` with an answer's id takes `{ required, forbidden, claims, judge }`: one
  `{ holds, reason }` for each statement, in the listed order, and the answer's claims, each `{ text, relevant,
  supported }`, an empty list when it makes none. Faithfulness is the share of claims supported by what was given,
  relevancy the share relevant to the question. With a disputed statement's id it takes `{ holds, reason, judge }`,
  from a judge other than the answer's (names compared ignoring case). `judge` names who decided and is stored with each verdict, which is final. It
  answers with the item's case as the results give it.

| `code` | When                                                                                         |
|--------|----------------------------------------------------------------------------------------------|
| `400`  | `THINKXECAI_SUPPORT_CORPUS` names no corpus of the run's dataset; a judgement without `judge`, with a verdict missing, extra or without `reason`, without `claims` or with a claim without text, with a claim supported when the session returned nothing, or with `holds` or `reason` for an answer; a verdict on a disputed statement without `holds` or `reason`, with the answer's lists, or from the answer's own judge |
| `404`  | An unknown run, scoring, or waiting item                                                     |
| `409`  | The run is not a completed agent run; a run, a scoring or an import is running; a resume of a running or completed scoring; the report or results of a scoring not completed; its export while it is not completed or anything waits; a judgement of an answer already judged, or a verdict on a statement already settled |

## Scoring comparisons

```
GET    /eval/comparisons?scorings={scoringId},{scoringId}[,{scoringId}]
```

- **What it compares.** Two or three completed scorings of one dataset's agent runs, side by side (ADR 101), each over
  the cases every one of them scored. A case that failed in one run, so was not scored there, is in none of the
  figures; each scoring's own report still counts it.
- **The comparison** is `{ datasetId, sharedCases, scorings }`, the scorings in the order named. Each is
  `{ scoringId, runId, agentName, ragMode, model, overall, byQuestionType, byDifficulty }`, the agent as it was when
  its run was accepted. `byQuestionType` has `{ questionType, figures }` for each type with shared cases;
  `byDifficulty` has `{ difficulty, figures }` for each difficulty with shared cases, from 1 to 5.
- **Figures** are `{ run, answers }`, computed as the reports compute them. `run` has the fields of an agent run
  report's `agentic` figures: retrieval (`sections` and `records`, each `{ measured, recall, precision }`) and cost
  (`turns`, `modelCalls`, `toolCalls`, `totalTokens` and the others). `answers` has the fields of a scoring report's
  figures: the answers and the trajectory, which is null for a Naive or Hybrid run.

| `code` | When                                                                                                    |
|--------|---------------------------------------------------------------------------------------------------------|
| `400`  | Fewer than 2 or more than 3 scorings; one named twice; two of one run; runs on different datasets; no shared case |
| `404`  | An unknown scoring                                                                                      |
| `409`  | A scoring that is not completed                                                                         |

## Overview

```
GET    /overview
```

- **What it gives.** Everything the overview page shows, read in one transaction (ADR 105):
  `{ agents, chats, knowledgeBases, evaluation }`.
- **`agents`** is `{ total, byMode, items }`: `byMode` has a count for every registered RAG mode, 0 included, and
  `items` is every agent as `{ id, name, ragMode }`, newest first.
- **`chats`** is `{ total, recent }`: the five chats changed last, newest first, as
  `{ id, title, agentId, agentName, updatedAt }`. An evaluation run's sessions are not chats. A chat whose agent was
  deleted has a null `agentId` and `agentName`.
- **`knowledgeBases`** is `{ total, documents, items }`: `documents` is the sum, and `items` is every knowledge base
  as `{ id, name, documents, sections }`, by name.
- **`evaluation`** is `{ datasets, latestRun, latestScoring }`. `latestRun` is the run of any dataset started last:
  `{ id, datasetId, datasetName, kind, agentName, ragMode, status, casesDone, casesTotal, startedAt }`, with the agent
  as it was run, and a null `agentName` and `ragMode` for a retrieval run. `latestScoring` is the scoring started
  last: `{ id, runId, status, casesDone, casesTotal, startedAt, passRate, faithfulness, relevancy }`, its figures the
  report's overall ones, null until it has completed. Either is null when there is none.

## Outside `/api`

- `GET /health` and `GET /sse-test` return plain text `ok`.

## Live updates (SSE)

```
GET    /sse/connect/{chatSessionId}        text/event-stream
```

- An `init` event on connect, then `message` events carrying JSON of the form
  `{ "type": ..., "payload": { "message", "statusText", "done" }, "metadata": { "chatMessageId" } }`.
- A saved message's event has the message's `seq` as its event id (ADR 103).
- While a chat run's reply is being written, `AI_TEXT` events carry the reply's text so far in
  `payload.statusText`, at most every 100 ms and once more at the end when it changed; they have no message and
  no id, are never sent again after a reconnect, and the saved message replaces them.
- Connecting to a chat that already has a stream sends the old one a `replaced` event and closes it.
- An unknown or deleted chat gets a real HTTP 404, so the browser stops reconnecting.

## API contract

The backend describes its API with OpenAPI (`/v3/api-docs`), and the frontend's request and response types
are generated from it into `ui/src/api/schema.d.ts`. After changing the API, run the backend tests (they
export `backend/target/openapi.json`), then `npm run gen:api` in `ui/`, and commit the regenerated file.
The `build / contract` CI job fails when the two sides differ.
