# Changelog

## Unreleased

The backend is reorganised before version 3 ([ADR 107](docs/adr/v2/adr107_backend_refactor.md)): stored JSON is
written and read in one place, the document upload, answer verdicts and agent runtime are split into smaller parts;
behavior and the API are unchanged, and the backend tests grow from 1,832 to 1,842.
The UI is reorganised the same way: formatMetric takes a missing value as null, and the agent form, overview and
chat run keep their state while their parts move into agents/, overview/ and chat/; the frontend tests grow from 607
to 612.

## 2.0.0 — 2026-12-25

The second release: a workbench for comparing ways of retrieving knowledge, built on 1.0.0. Each agent
uses one of three RAG modes: Naive (search with the question, then answer), Hybrid (keyword and vector
search, fused and re-ranked; the default for new agents) or Agentic (the model searches, reads and looks
records up itself with typed, read-only data tools). Every retrieval and every model reply's tokens are
stored, so a benchmark kept outside the repository can be imported and the modes measured against it:
retrieval runs score each mode's ranking against the benchmark's evidence, agent runs ask its cases of
any agent, playing a case that holds facts back with a simulated user, and scorings judge the answers.
Sending a message is safe to repeat, a run is saved step by step and marked interrupted if the backend
stops, the chat resumes after a lost connection and shows the answer as it is written, and an overview
page at `/` says what the app is for and where to start. The decisions are ADR 068–106 in
[docs/adr/](docs/adr/README.md).

### Measured results

All on the benchmark's 240 test cases, with every agent answering on `deepseek-flash`, thinking off. The
full reports, with their setups and intervals, are in [docs/evaluation/](docs/evaluation/three-modes.md).
Only scores are published; no benchmark content is.

- **Hybrid finds more evidence than Naive:** its first 10 sections hold, on average, 0.532 of a question's
  evidence against Naive's 0.387, a gain of 0.145 (95% interval 0.104 to 0.188).
- **Hybrid's answers pass more often than Naive's:** 0.60 of the cases against 0.53, a gain of 0.08 (0.03 to
  0.13).
- **Agentic and Hybrid pass about as often over all cases,** 0.59 against 0.60, but not by case kind. On the
  144 multi-turn cases Agentic passes 0.54 against Hybrid's 0.42 and Naive's 0.33; on the 96 single-turn
  cases it passes 0.66 against Hybrid's 0.89, because in 28 of them it asked the user a question that
  nothing answers.
- **By question type,** Hybrid passes more often than the other modes on simple retrieval (0.96) and
  multi-document questions (0.78), and Agentic on multi-hop (0.56) and multi-source questions (0.59). Temporal questions gain most
  from Hybrid over Naive: 0.60 against 0.20.
- **Agentic's answers are the most faithful and relevant,** 0.94 and 0.88 on average, against Hybrid's 0.92
  and 0.85 and Naive's 0.89 and 0.79, each judged against the sources that mode retrieved, so an indication only.
- **Agentic costs about 40 times as much:** 147,375 tokens a case on average, against Hybrid's 3,697.
- **The judges:** word overlap agreed with the final verdict on 0.77 of Naive's and Hybrid's required
  statements and 0.82 of Agentic's, and a second judge decided the 291 where they disagreed. A cross-check
  with DeepEval on a local model agrees poorly on every metric, for reasons found on DeepEval's side; it
  comes closest on required statements, at 0.77 agreement and a kappa of 0.54.

### Database

- Schema changes are Flyway migrations, applied when the backend starts (PR #23, ADR 068). The three
  version 1 scripts are `V1`–`V3`, unchanged; an existing version 1 database keeps its data and is
  recorded as being at `V3` after a check that it is complete, and an incomplete one is refused.
  `db/init/` is gone: the backend creates the schema.
- `V5` adds the `retrieval_log` table; an existing database gains it empty, keeping its chats.
- `V6` adds a document's front matter (`document.source_metadata`, with `doc_id` unique per knowledge
  base) and each chunk's section number and heading path (ADR 075). Existing documents and chunks keep
  them empty (and, from `V9`, are searched again only once uploaded again).
- `V7` moves an agent's stored temperature of 2 or more to 1.9 and top-p of 0 or less to 0.05, the
  nearest values every chat model accepts (ADR 076); other values, and the agent's `updated_at`, are
  unchanged.
- `V8` adds evaluation datasets, their cases (from a benchmark or written by hand, with the same fields),
  the knowledge base of each benchmark corpus, and benchmark imports (ADR 077).
- `V9` adds each knowledge base's embedding identity (ADR 078) and fills in none. **A behaviour change on
  upgrade:** a knowledge base that already holds sections has no identity, so its searches fail and uploads
  into it are refused until it is re-embedded (`POST /api/knowledge-bases/{id}/re-embed`, ADR 081), its
  documents are deleted and uploaded again, or it is replaced by a new knowledge base. Re-embedding keeps
  every section's id, so a benchmark's cases and runs stay valid. Until then the data is kept.
- `V10` adds evaluation runs and their per-case results (ADR 079); an existing database gains them empty.
- `V11` installs `pg_search` where it is missing and adds a BM25 index over every section's title and text
  (ADR 085). An existing database builds it from its stored sections on the first start. A database where
  `pg_search` cannot be installed now stops startup in `V11`.
- `V12` drops the approximate vector index (ADR 088). An existing database loses it on the first start;
  its sections and embeddings are unchanged, and nothing is embedded again.
- `V13` adds each evaluation run's strategy settings (ADR 089); runs from before have none.
- `V14` makes `HYBRID` the RAG mode of an agent created without one (ADR 090); stored agents keep theirs.
- `V15` adds the schema `payment_platform` for a benchmark release's records (ADR 092); an existing database
  gains it empty.
- `V16` adds each agent's data tool packs (`agent.allowed_tool_packs`); existing agents gain an empty list and
  keep their other settings.
- `V17` lets the retrieval log hold `KNOWLEDGE_TOOL` rows; stored rows are kept.
- `V18` adds the case conditions' change log (`condition_extraction`, `session_condition`, ADR 096); an existing
  database gains it empty, keeping its chats.
- `V19` adds each evaluation run's kind and agent, the run a chat session belongs to, and the per-case figures of
  Agentic runs (`eval_agent_case`, ADR 097). Stored runs become retrieval runs, and stored chats stay chats.
- `V20` adds answer scorings (`eval_scoring`, `eval_answer_score`, `eval_verdict`, ADR 099); stored runs are kept,
  unscored.
- `V21` makes every agent run kind `AGENT`, adds each case's turns, and lets a scored answer have no trajectory
  (ADR 100). Stored Agentic runs become agent runs, their cases with 0 turns.
- `V23` adds the chat runs (`chat_run`, ADR 102): each user message sent from now on is stored with its run and
  request id, its status (queued, running, ended or interrupted), the steps it has saved and how it ended.
  Messages already stored have no run.
- `V24` numbers each chat's messages (`chat_message.seq`, `chat_session.last_seq`, ADR 103): every message saved
  takes its session's next number. Stored messages are numbered in the order they were saved.
- The database runs on `paradedb/paradedb:0.27.2-pg18`: PostgreSQL 18.7 with pgvector 0.8.6, as before,
  and `pg_search` for the BM25 keyword search that Hybrid retrieval uses (ADR 084). Compose preloads
  the image's libraries on the command line, so a volume from the earlier image can load `pg_search`, and
  turns off the image's automatic tuning, so new and existing volumes run with the same settings.
  `pg_search` is licensed AGPL-3.0 and runs unmodified in its own container. **An upgrade step:** an
  existing volume is reused, but its databases log a collation version mismatch on every connection until
  their indexes on text are rebuilt and their collation version refreshed once, as described in
  [backend/CONFIGURATION.md](backend/CONFIGURATION.md#moving-an-existing-volume-to-the-paradedb-image).
  Data and search results are unchanged; the volume cannot go back to the earlier image afterwards.

### Documents

- A Markdown file may start with YAML front matter, between a first line `---` and a line `---` or
  `...` (ADR 075). It is stored as the document's source metadata, read with SnakeYAML's safe loading
  (no repeated keys, a date kept as the text written), and never becomes a section, a title, or an
  embedding; document responses do not show it. Known keys (`doc_id`, `doc_type`, `authority`,
  `language`, `product_areas`, `supersedes`, `error_codes`, `rule_ids`, `api_versions`,
  `effective_from`, `effective_to`) have fixed types; other keys are kept as YAML reads them, a date as
  its text.
- An upload is refused with `400` naming `file`, before any embedding call, when its front matter does
  not parse (naming the line), is not key: value pairs, gives a known key the wrong type (naming the
  key), holds a key that is not text, a NUL character, a number over 1,000 digits, or a value JSON
  cannot hold (such as an explicit `!!binary`), has text after its opening or closing marker, or is never
  closed. A `doc_id` has at most 200 characters. **A behaviour change for version 1 files:** a file whose first line is a
  thematic break (`---`) is now read as front matter, so it is refused unless that line opens a closed
  block.
- A `doc_id` already used in the knowledge base is refused with `409`, also when two uploads race.
- A knowledge base records the embedding identity of its sections (ADR 078): provider, model, the model's
  digest as Ollama lists it (read before every embedding), dimensions, and what is embedded. Its first
  upload, or the first after all its documents were deleted, records it; an upload into a knowledge base
  holding sections of another identity, or of none, is refused with `409` naming `kbId`: before anything
  is embedded when the difference is known, and when saving if two uploads race.
  A vector that is not 1,024 numbers fails the upload. The refusal's message says to re-embed the
  knowledge base, upload its documents again, or use a new one.
- What is embedded for each section is a setting, `THINKXECAI_EMBEDDING_INPUT` (ADR 081): `title` (as in
  version 1), `title-content` (the title, a blank line, the section text), or `path-content` (the heading
  path joined by ` > `, a blank line, the section text; a section stored without a path uses its title).
  Any other value stops the backend at startup. The input is part of the embedding identity, so after a
  change every knowledge base embedded with the earlier one is unsearchable until re-embedded.
- `path-content` is the default (ADR 082). On the benchmark's dev split it raised Naive's recall at 10 from
  0.136 with the title to 0.299, and MRR at 10 from 0.097 to 0.251; `title-content` reached 0.264 and 0.240.
  **A behaviour change on upgrade:** every knowledge base holding sections was embedded from its title, so
  its searches fail and uploads into it are refused until it is re-embedded, or the setting is put back to
  `title`.
- `POST /api/knowledge-bases/{id}/re-embed` embeds every section of a knowledge base again from its stored
  title, heading path, and text with the current identity, replaces each vector without changing the
  section's id, records the identity, and answers when done with `{ kbId, chunks }` (ADR 081). It is all or
  nothing: the embedding calls come first, holding no database connection, then every vector and the
  identity are written in one transaction under the knowledge base's lock, so uploads and deletions wait
  for it (a document deletion now takes the knowledge base's lock too), and a section deleted meanwhile is
  not counted; a section added meanwhile refuses the re-embed with `409`, changing nothing. A knowledge base
  without sections answers `0` unchanged; an unknown one, or one deleted meanwhile, gets `404`.
- Each section is numbered in document order and records its heading path, the titles of the headings
  that enclose it; a heading without text is not counted, and a title over several lines becomes one
  line.

### Retrieval

- Hybrid mode (ADR 087): a second RAG mode, chosen per agent. Like Naive it searches once, with the question,
  before the agent's first step, and attaches the best 10 sections. It takes 50 sections from vector search and
  50 from keyword search, fuses the two lists by reciprocal rank, re-ranks the best 20, orders those by both
  ranks, and logs every stage's rank or score. When any stage fails, the re-ranker included, the run ends with
  the "knowledge search is not available" notice; it never falls back to Naive. Evaluation runs can measure it
  as the strategy `hybrid`.
- Hybrid is the default for new agents, and both modes attach 10 sections instead of 3 (ADR 090). On the
  benchmark's development split Hybrid finds, on average, 0.478 of a question's evidence in its first 10
  sections, against Naive's 0.299, in about 0.2 s a question. **A behaviour change:** Naive agents read more
  text with each question, and without an NVIDIA GPU a new agent needs `THINKXECAI_HYBRID_RERANK_CANDIDATES=0`, which
  turns re-ranking off, or its answers end with the "knowledge search is not available" notice.
- Agentic mode (ADR 095): a third RAG mode, chosen per agent, listed after Hybrid. Nothing is attached to the
  question; the model has four tools over the agent's knowledge bases: `knowledgeSearch` (the Hybrid pipeline as
  configured, with metadata filters, 10 sections), `readNeighbours` (up to 2 sections each side of one),
  `readDocument` (a document in order, at most 30 sections) and `listDocuments` (at most 50, with the
  metadata that filters), and it uses the agent's data tool packs. Its instructions add rules of evidence: only tool results
  are fact, ids are looked up, an empty lookup is a finding, and a missing fact is asked for.
- Knowledge tool results are short (ADR 098): each document is named once, and a section the run has already
  returned comes back as a reference without its text.
- Each search and read an Agentic run makes is logged as a `KNOWLEDGE_TOOL` row with the sections it returned:
  a search with its query, filters and each section's provenance, a read with its arguments. Failed and refused
  calls, and document lists, are not logged.
- Case conditions (ADR 096): an Agentic chat keeps the facts a user gives that scope its lookups. The fields are
  each data tool pack's scope fields and id kinds (the payment platform pack has `accountId`, `environment` and
  9 kinds of id), plus `asOf` and `apiVersion` for every Agentic agent. Before each Agentic run, one call with the
  agent's model and no tools reads the new message and returns its values as JSON; values are checked (a known
  field, at most 200 characters with no control character, an allowed value, an ISO-8601 time, at most 20 ids of
  a kind) and merged by rule: a new value is a correction, a changed account or environment clears the ids the
  message did not repeat, and ids add up. Each change is stored with the message that caused it, and deleting a
  message undoes what it gave. A failed reading is stored as failed with no changes, and the run goes on with the
  conditions so far. `GET /api/case-conditions/session/{sessionId}` lists a chat's readings,
  oldest first, each with its changes and the conditions after it.
- The run's system message lists the current conditions after the time line, marks a correction and the ids it
  cleared, and after a changed scope tells the model to query again. Agentic's rules of evidence say to ask the
  user with `ask_user` instead of guessing, and not to use a cleared id.
- A data tool that needs the account and environment is offered only once the chat has them (ADR 098); until then
  the model is told what its record tools wait for. When the message could not be read, that run is offered all.
- Retrieval strategies and RAG modes are two registries of named components checked at startup, so a
  new way of retrieving is one new component (PR #24, ADR 070).
- Naive mode: before an agent's first step, its question is searched in all of its knowledge bases at
  once (the 10 nearest sections as one ranking), and the sections are attached to the question as a
  numbered "Retrieved context" block with their titles and sources (ADR 069). The model no longer has a
  knowledge-search tool, and `GET /tools` no longer lists it; stored calls to it in older chats stay
  readable. If the search fails, the run ends with "The agent could not finish this request: knowledge
  search is not available." instead of answering without it.
- Each agent stores a RAG mode (`ragMode`, ADR 071). Existing agents become `NAIVE`, and a new agent
  without one gets the default. `GET /api/rag-modes` lists the modes the backend has, with a label, a
  one-line description, and the default marked; any other name is refused with `400`. The backend
  refuses to start while an agent stores a mode it does not have.
- The agent form offers the mode as cards at the top of its Knowledge section, the default already
  chosen; the agent's profile shows its mode after its model.
- Every retrieval is logged before the model is called (ADR 074): the question it was made for, the
  mode, the strategy, the query, the filter, the knowledge bases searched, how long it took, and each
  section returned with its text, names, rank, how each stage ranked it, and its document's metadata
  (ADR 091): the type, effective dates, API versions, and error codes of its front matter, none of which
  the model is shown. A row keeps the sections as they were at retrieval after a document is changed or
  deleted, and goes with its chat. A retrieval
  that fails is not logged; if a row cannot be written, the run ends with "The agent could not finish
  this request: an unexpected error occurred." instead of answering without its record.
- `GET /api/retrieval-log/session/{sessionId}` lists a chat's retrievals, oldest first; a section's
  `metadata` is null when its document has none of these fields.
- The dense search can be limited by front matter (ADR 075): a date the document is in force on (the
  end date not included), an API version it covers, document types, and error codes (any one). The
  filter first selects the matching documents, and only their chunks are compared with the question, so
  nearer chunks that fail the filter do not hide matching ones; when no document matches, the
  query is not embedded. Naive mode passes no filter, so its search is unchanged.
- A search fails, returning no sections, when any knowledge base it covers holds sections of another
  embedding identity than the current one, or of none (ADR 078); a filter matching no document does not
  skip that check. The run ends with its usual "knowledge search is not available" notice; the server log
  names each knowledge base and every differing value. The chat shows no identity details.
- Vector search is exact (ADR 088): it compares the question with every section of the searched knowledge
  bases. Version 1's HNSW index was approximate, and whenever PostgreSQL chose to use it a search could miss
  sections, even the nearest. The time now grows with the sections searched, about 20 ms for 10,000.
- Sections at the same distance from the question are ordered by their id (ADR 079), and the ids also decide
  which of several tied sections fall inside k (ADR 088).
- A keyword search finds the sections whose title or text share at least one term with the question,
  ranked by BM25 score and then by id, for Hybrid retrieval to fuse with the dense search. Title and
  text are split by the ICU tokenizer (ADR 085): Chinese into words, English terms and codes such as
  `ERR_4012` or `v2.3` kept whole and matched whatever their case; a hyphen splits a code, so `1001` finds
  `E-1001`. The question is plain text, never query syntax. It keeps to the requested
  knowledge bases and takes the same front-matter filter as the dense search, inside the index's own
  query, so better matches elsewhere never take the places. On the
  benchmark's development split, keyword search alone found, on average, 0.438 of a question's evidence in its first
  10 sections, against the dense search's 0.299.
- A re-ranker scores how well each candidate section answers the question and keeps the best, for Hybrid
  retrieval (ADR 086). It sends every section's heading path and text in one request to
  `bge-reranker-v2-m3`, which runs locally, and equal scores keep the candidates' order. When the service cannot
  be reached, refuses, takes longer than 10 seconds, or does not score every section once, the search fails: it
  is not retried, and the earlier order is never used instead. The service scores one section at a time, so the
  same question and candidates always get the same scores (ADR 087).

### Evaluation

- `POST /api/benchmark/import` imports the benchmark release in the folder `THINKXECAI_DATASET_PATH`
  names, in the background, and `GET /api/benchmark/import/{id}` reads its status and report (ADR 077).
  The release must match its own checksum file and file hashes, and each document's front matter must
  carry the `doc_id` the chunk index gives it, one per corpus, or it is refused with `400` naming the
  file. Each corpus becomes a knowledge base, each document is uploaded through the normal upload path,
  and each case's document evidence is matched to the chunk whose heading is its section; the report
  lists every piece that did not match and why.
- A failed import keeps what it finished, and importing the same release again continues from there; a
  second import of a completed release adds nothing. One import runs at a time, one backend runs imports
  per database, and a release id already imported from a different manifest is refused with `409`.
- An import also stores the release's business and runtime records, 17 kinds, in typed tables (ADR 092). Their
  files are checked against the manifest like the others, a record that does not fit fails the import before
  any document is stored, and what would tell a question's answer is left out. The report counts each kind,
  and the Evaluation page shows the sum as "Records". A release imported before gets its records when it is
  imported again. One release's records are held at a time; importing another is refused with `409` until
  they are cleared ([how](backend/CONFIGURATION.md#importing-another-benchmark-release)).
- A CI check fails a pull request whose code, database files, ADRs, evaluation reports, README or CHANGELOG contain a
  benchmark id.
- The Naive baseline on the test split is recorded in
  [docs/evaluation/naive-baseline.md](docs/evaluation/naive-baseline.md): 240 cases, retrieval only,
  overall and by question type at k 3, 5, and 10 (recall at 10: 0.3870; MRR at 10: 0.2666). Later
  strategies are compared against it.
- Hybrid on the test split is recorded in
  [docs/evaluation/hybrid-vs-naive.md](docs/evaluation/hybrid-vs-naive.md), with and without re-ranking, overall
  and by question type. Recall at 10 is 0.5323 against Naive's 0.3870 (a gain of 0.145, 95% interval 0.104 to
  0.188); the re-ranker's own part of it is 0.030 (0.006 to 0.054).
- `POST /api/eval/runs` starts a retrieval-only evaluation run over a dataset's cases, chosen by question
  type, split, and difficulty, with one or more strategies and k values (ADR 079). Each case's question
  is retrieved once per strategy, at the largest k, over every knowledge base of the dataset, with no
  model call; a hit is one of the chunks the case's evidence aligned to, and a case with none is counted
  as not measured. Recall, precision, reciprocal rank, and nDCG are stored for every k.
- `GET /api/eval/runs/{id}` gives a run's status and what it measured: the release, the strategies, the k
  values, the filters, the embedding identity, and each knowledge base's chunk count.
  `POST /api/eval/runs/{id}/stop` stops it before its next case, keeping its results. The first failing
  case fails the run, naming the case.
- Runs can be compared (ADR 089): each stores its strategies' settings, for Hybrid how many sections each search
  gives and how many are re-ranked, as `strategySettings` in the API and on the run's page. Each run rebuilds
  the keyword index first, so sections deleted or replaced before do not change its rankings; all searches wait
  meanwhile, about 0.1 s. A run whose rebuild fails, or waits more than 5 seconds for a lock, ends `FAILED`, naming
  the index.
- `GET /api/eval/runs/{id}/report` gives the mean of each metric per strategy and k, overall and by
  question type, with the measured and not-measured counts, computed from the stored results only.
- One evaluation run or benchmark import runs at a time: each refuses the other with `409`.
- An evaluation run can take an Agentic agent instead of strategies and k values (ADR 097): `POST /api/eval/runs` with
  `agentId`. The agent must be in Agentic mode over exactly the dataset's knowledge bases, without optional tools.
  Each case is asked once, its first message only, at the case's own moment, in a chat session of its own. The
  sections the agent's tools returned are scored at k 3, 5 and 10 in the order first returned, so they read beside
  Naive's and Hybrid's. A case that fails, or in which a tool broke and did not work again, is counted and the run
  goes on. The answers themselves are not judged yet.
- An Agentic run's report and per-case results have an `agentic` part, null for retrieval runs: how the cases ended,
  the mean model calls, tool calls, tokens and characters of tool results, and recall and precision over every
  section and every record the tools returned.
- An agent run takes an agent in any mode (ADR 100): its strategy is the mode's name, and it asks each case once,
  in a session of its own. A Naive or Hybrid case's ranking is what its retrieval returned, and its first reply is its
  answer. Per-case results give each case's `turns`, and the run's agent its `ragMode`.
- A case that holds facts back is played as a conversation (ADR 100): each time an Agentic agent asks the user, a
  simulated user gives the facts whose category the question names by keyword, each once, from a private file named
  by `THINKXECAI_SIMULATED_USER`, up to the case's clarification turns; then the case has no answer. A case's counts
  are summed over its turns.
- The Agentic results on the test split are recorded in
  [docs/evaluation/agentic-vs-hybrid.md](docs/evaluation/agentic-vs-hybrid.md): evidence, outcomes and cost. Its first 10
  sections hold 0.403 of a question's evidence on average, against Hybrid's 0.530; everything it retrieved in a case,
  53 sections on average, holds 0.812, which is not comparable with Hybrid's 0.530 over 10
  sections. Its answers are judged in the three modes' report, below.
- The three modes' answers on the test split are recorded in
  [docs/evaluation/three-modes.md](docs/evaluation/three-modes.md), every answer judged. Over all 240 cases, answers
  pass 0.53 of the time for Naive, 0.60 for Hybrid and 0.59 for Agentic: Hybrid against Naive +0.08 (95% interval
  0.03 to 0.13). Agentic passes more often than Hybrid on the 144 multi-turn cases, +0.12 (0.03 to 0.22). It passes
  less often on the 96 single-turn ones, −0.23 (−0.34 to −0.11), where it asked the user in 28 cases and so gave no
  answer. It uses about 40 times the tokens. DeepEval on a local model agrees with the judges on 0.77 of the required
  statements, but with a kappa of 0.54, under ADR 101's threshold of 0.6, and poorly on the rest. Every metric
  agrees poorly overall, for causes found on DeepEval's side, so the figures are published with their causes and the
  metrics are unchanged (ADR 101).
- The sessions of an Agentic run are in no chat list, can be opened from a case's result, and refuse every change
  with `409`. While the run runs, so does changing or deleting its agent or a knowledge base the agent uses.
- Reads for the screens (ADR 080): `GET /api/benchmark/import` lists the imports, latest first;
  `GET /api/eval/datasets` and `/{id}` give each dataset with its knowledge bases and case counts;
  `GET /api/eval/datasets/{id}/cases` lists its cases, filtered by question type, split, and difficulty
  (a filter repeats its parameter for several values); `GET /api/eval/cases/{id}` gives a case with its
  reference answer and each piece of evidence with its section, or why it did not align;
  `GET /api/eval/strategies` lists the strategies; `GET /api/eval/runs?datasetId=` lists a dataset's runs.
- `GET /api/eval/runs/{id}/results?strategy=&k=` gives each case's metrics at that k, its relevant
  sections with the rank each was found at, and its top k sections; `missesOnly=true` keeps the measured
  cases with recall 0. Like the report, it is refused with `409` while the run runs or when it failed.
- The UI gains an Evaluation section, the rail's fourth: the datasets in its list; on its home, Import
  benchmark and the latest import's report, read every 2 seconds while it runs; on a dataset's page,
  its runs with a form to start one and its cases with filters and evidence; on a run's page, its
  progress with Stop, then the means by question type and each case's ranking, with only the misses on
  request. The pages are laid out for a wide screen only.
- The form to start a run offers the two kinds, and for an agent run every agent, grouped by mode. An agent run's page
  names its mode, agent, model, packs and limits, and adds one table by question type that switches between Outcomes,
  Cost (the mean turns with the simulated user first) and Evidence. An open case shows its figures, such as "Answered
  after 2 turns", above its ranking and records, and links to its trace, a read-only chat. The list of runs names an
  agent run's agent and mode.
- A completed agent run's answers can be scored (ADR 099, 100): `POST /api/eval/runs/{id}/scorings` scores each answer
  in the background by rule, calling no model. Word overlap checks the required statements, and the agent's tool use
  is scored: required tools used, expected steps completed, wasted calls, and answers resting only on the corpus
  `THINKXECAI_SUPPORT_CORPUS` names. A scoring can be stopped and resumed, runs alone like a run, and has its report by
  question type and its results per case. Each answer then waits for a judge outside the application:
  `GET /api/eval/scorings/{id}/waiting` lists it, and one `POST` gives a verdict on each required and forbidden
  statement and the answer's claims, for faithfulness and relevancy. A required statement judged against word overlap
  waits for a second judge, who sees neither verdict and whose verdict is final. A conversation's last reply is its
  answer, judged against the tool results of every turn; a Naive or Hybrid answer is judged against its retrieved
  sections and has no tool-use figures. A scoring's results give each statement's text, the judge's claims and the
  case's question. Its report also gives the figures by difficulty, and how often word overlap matched the final
  verdict on the required statements (ADR 101).
- Two or three completed scorings of one dataset are compared side by side (ADR 101):
  `GET /api/eval/comparisons?scorings=…` gives, for each, its agent and mode, and its retrieval, answers, trajectory
  and cost over the cases all of them scored, by question type and by difficulty.
- A completed scoring with nothing waiting is exported for the cross-check outside the application:
  `GET /api/eval/scorings/{id}/export` gives each judged answer with its question, the sources its judge read, its
  final verdicts and its scores, and counts the judged answers it left out because their sessions were deleted. It
  holds the benchmark's text and is kept out of the repository (ADR 101).
- `eval-crosscheck/`, outside the application and run by hand: DeepEval's faithfulness, answer relevancy and a G-Eval
  per statement, on a local model through Ollama, over a fixed sample of exported answers, with the agreement figures
  and the thresholds of ADR 101, over all statements and for required and forbidden ones apart. It warns of an
  export's left-out answers and records them in its summary. To run on a local GPU it caps each reply and penalizes
  repetition, lists at most 40 facts for faithfulness, and leaves out of faithfulness, counted, an answer whose
  sources do not fit the context; an answer whose faithfulness failed is tried again. Its tests use a fake judge and
  call no model.
- A completed agent run's page lists its scorings, latest first, with their progress and pass rate, and starts one.
  The scorings come before the case list, the header's facts wrap between words, and the note on cases not measured
  reads "its evidence" for one case (ADR 106).
  A scoring's page says what still waits for a judge, then shows its figures by question type and by difficulty in
  three views (Answers, Quality, Tool use), with how often word overlap agreed in the Answers view, and its cases; an
  opened case shows its scores, each statement with its verdict, reason and judge, and the answer's claims.
- A dataset's page lists its completed scorings, each with a tick; two or three of them open on a comparison page,
  which puts them side by side over their shared cases, grouped under answers, trajectory, retrieval and cost, then
  shows one chosen figure as bars by question type or by difficulty. The best value of each figure is bold, ties
  as shown included; a Naive or Hybrid trajectory reads "not measured"; scorings of one agent and mode are told
  apart by model, then by place; and a refused comparison shows why, offering to try again only for a scoring not
  completed yet or a server error.
- Every evaluation screen shows its means and shares to two decimals, so a table scans at a glance.

### Overview

- `GET /api/overview` summarises the app in one read (ADR 105): the agents with a count by mode, the five chats
  changed last, each knowledge base with its documents and sections, the number of datasets, and the newest run and
  scoring, the scoring with its overall pass rate, faithfulness and relevancy once it has completed.
- The app opens on an overview page at `/`, the first link of the rail: an intro saying what the app is for with
  a button for the next step, beside the latest chats; four tiles counting agents, chats, knowledge bases and
  evaluation sets; then the steps of where to start as a numbered list, beside the agents by mode, the knowledge
  bases and the latest evaluation. A new chat stays at `/chat/new`. The agents part names only the modes that have
  agents, the latest evaluation shows each status with its date below it, and the intro and the Carry on card
  share one height (ADR 106): the intro has a box for each mode with the button at its bottom, and Carry on shows
  three chats at once, the rest scrolling inside it.

### Chat

- A question shows what its retrieval returned on its band: "With 3 sections from Store policies and
  Shipping guide", or "No matching sections in …". Show opens a table of the sections (rank, title,
  document and knowledge base) without their text, with a column for each stage that ran: Dense, and for
  Hybrid Keyword and Re-rank (ADR 091). A row opens the section in a side panel from the right, with its
  path to the final rank (each search's rank or "not found", the fused score, the re-rank score), its
  document's metadata, its text, and Previous and Next. An answered run's folded line starts with the count: "3
  sections · 2 steps in 4.1 s". The chat loads the log with its messages and again when a run's first
  message arrives.
- A data tool call whose list was cut at 50 records keeps its success dot and reads "Truncated: …"; it is not
  counted among the failed calls in the folded line. Data tool calls never change a question's sections line.
- An Agentic search or read reads "10 sections" in the trace, or "Truncated: 30 sections" for a document cut at
  the cap, and Show opens its sections in the same table and side panel; a read has an Order column and no stage
  columns. An Agentic question has no sections line, and its folded line starts with the steps.
- An Agentic question's band shows the conditions its run started with on one quiet line: "Conditions:", each
  field and its values, a corrected value followed by "(corrected from …)" and a cleared id struck through. A
  message that could not be read shows "Conditions so far:" with "(not read from this message)" in danger ink.
  The chat loads the conditions with its messages and again when an Agentic run's first message arrives.
- A question to the user is the run's reply: an indigo rule labelled "Question for you", with the missing fields
  as tokens. The `ask_user` call that asked is not a step; a failed one is.
- The working row's timer counts from the run's start, its question, so a reload does not restart it, and the new
  chat's agent picker groups the agents by mode, like the run form's (ADR 106).

### Agent runs

- A chat reply that writes its tool calls as text instead of making them (DeepSeek's markup, for example) is no
  longer saved as the answer (ADR 106): it is asked once more, and a second such reply ends the run with the
  "model did not respond" notice. The second call counts against an Agentic run's model calls, so it never goes
  past the limit. A streamed reply shows its text only up to the markup, never part of it. The markers are a
  setting, `thinkxecai.chat.tool-call-markers`. Evaluation runs keep what the model wrote.
- **A breaking API change:** `POST /api/chat-messages` requires a `requestId`, a UUID the client makes for each
  message (ADR 102). Sent again with the same content, the same id returns the message saved the first time and
  starts no second run; with other content it is refused with `409`. A request without it gets `400`.
- Each chat message has `seq`, its number in its session, and `GET /api/chat-messages/session/{id}` takes
  `?after=` to return only the messages numbered above it (ADR 103).
- A chat run the backend left unfinished is told at the next start (ADR 102): each run queued before the start
  and not ended becomes interrupted, and its chat ends with "The agent could not finish this request: the backend
  stopped during this run.", oldest first. Nothing runs again by itself; Try again sends the question anew.
- Every chat model can stream a call (ADR 103): a stream fails when no piece arrives for the read timeout, and
  is tried again, at most 3 times, only while none of its pieces has arrived. DeepSeek and Qwen ask for the
  usage of a stream, DeepSeek again without thinking; Gemini streams through a client of its own whose whole
  stream is cut after `thinkxecai.chat.gemini-stream-timeout` (15 minutes).
- Each saved message's live event carries its number as the event id, and a chat whose stream reconnects loads
  only the messages saved after the last number it heard, instead of the whole history (ADR 103). A sent
  message's own number does not count, so a reply saved while the stream was down still appears.
- A chat run streams each reply and saves the joined pieces as one message (ADR 103); while it is written,
  `AI_TEXT` live events carry its text so far, at most every 100 ms. A stream that fails after some text, or a
  DeepSeek or Qwen stream that ends without its finish reason, saves none of it and ends the run with the usual
  notice. Evaluation runs keep whole calls.
- The chat shows a reply as it is written, as Markdown in place of the waiting row; the saved message replaces it,
  and a reconnect or a stopped run leaves none of it behind (ADR 103).
- The chat sends each message with a request id (ADR 102). A failed send made again with the same text keeps its
  id, so a message saved before its answer was lost is shown and answered once; edited text and the next message
  get new ones.
- Each run reads the time once, when it starts (ADR 073). The model is told it on one line ("The
  current time is 2026-12-03 14:05 (Australia/Sydney).") and the date tool answers that date, so the
  two agree even if the run lasts past midnight. The zone is `THINKXECAI_RUN_CLOCK_ZONE`, the backend
  machine's zone when empty; an invalid zone stops startup.
- **A behaviour change for existing agents:** an agent's temperature and top-p are now sent with every
  model call of a run, as they were when it started, including the call without tools after a refused
  `terminate` (ADR 076). Agents keep the values they store, 0.7 and 1.0 by default. Agents still at
  the defaults now sample at temperature 0.7 on DeepSeek (Spring AI's default options set 1.0) and on
  Qwen (its provider's default); Gemini was already at 0.7. Top-p was never sent before, so every
  provider used its own default; all now get the agent's top-p, 1.0 by default.
- Each assistant message from a model call stores the call's token usage as `metadata.usage`
  `{ promptTokens, completionTokens, totalTokens }`, as the provider reported it (none when it reported
  none, or only zeros). Notices and tool results have none, and older messages read as having none.
  Qwen's thinking is inside its completion tokens; Gemini, by its API documentation, counts its
  thinking in the total only. The chat does not show usage.
- An Agentic run makes at most 12 model calls and 30 tool calls (ADR 095), set by
  `thinkxecai.rag.agentic.max-model-calls` and `max-tool-calls` and checked at startup. A call that repeats an
  earlier one, after keys are sorted, null fields dropped and text trimmed, is refused and still counts; one
  that ended in `TOOL_ERROR` may be made again, unless the tool cannot say whether its action happened. The
  last model call, and every one after the tool calls are used, is offered no tools and told to answer from what
  it has found; a run whose last reply still asks for tools ends with "The agent used its 12 model calls without
  finishing the request." Naive and Hybrid runs are unchanged.
- An Agentic run can call `ask_user` with the missing fields and a question (ADR 096). It counts as a tool call;
  after the reply's other calls have run, the run ends with the outcome `ASKED_USER`, and the question is saved
  as the run's reply with `metadata.askUser` `{ missingFields, question }`. The user's answer is an ordinary
  message that starts the next run. A call without missing fields is refused as wrong arguments, and the run goes
  on. The reading of the case conditions before a run is not one of its 12 model calls.

### Agents

- The DeepSeek chat model is `deepseek-flash`, the name DeepSeek lists, instead of `deepseek-chat`, an alias it
  may point at another model (ADR 100). Agents take and show the new name; `V22` moves stored agents to it, and a
  run's stored agent keeps the name it was asked under. `deepseek-chat` is refused with `400`. Every DeepSeek
  request is sent with thinking disabled, as `deepseek-chat` answered; DeepSeek then ignores the agent's top-p.
- Temperature must be at least 0 and below 2, and top-p above 0 and at most 1 (ADR 076): Qwen refuses a
  temperature of 2 and DeepSeek a top-p of 0. Other values are refused with `400`. The form's sliders run
  0–1.9 and 0.05–1, and the form and profile no longer say the values are unused.
- Decided for the data tool packs that come with Agentic mode (ADR 083): they will be offered in
  Agentic only, so Naive and Hybrid stay document-retrieval baselines; packs listed on an agent in those
  modes will be kept and offered again when it switches back to Agentic.
- An agent stores the data tool packs it may use, `allowedToolPacks`, checked like its tools: only packs that
  `GET /api/tool-packs` lists, at most 50, duplicates dropped. A stored pack the backend no longer has stops
  startup, naming the agent.
- The agent form's Tools section offers each pack as a card with its tool count and description; outside Agentic
  it says the packs are not used there and keeps them. The profile shows an agent's packs, and a pack's tool
  count opens its tools by group. `GET /api/rag-modes` says which modes offer packs (`offersDataToolPacks`).

### Tools

- The database tool connects with a login of its own that can read only the sample tables, where it used the
  backend's login before and could read every table, chats and evaluation answers included (ADR 093). The
  backend creates it at startup, with nothing to configure. The backend's own login must be a
  superuser, as the Compose setup's `postgres` user is, and the database URL must not name a user or password,
  or the backend does not start. Other logins that are not superusers can no longer use the schema `paradedb`
  or end sessions in this database.
- Data tool packs (ADR 094): sets of typed tools a mode can offer an agent, listed by `GET /api/tool-packs`.
  A new pack is a bean and needs no change to the agent runtime. Agentic offers them; Naive and Hybrid do not.
- The pack `payment_platform` has 20 read-only lookups of the stored records in four groups: accounts, payments,
  webhooks, and runtime state. Each takes the account and environment (all but the service status), runs fixed
  statements with bound values in a read-only transaction with a 5-second limit, and accepts no SQL. An
  optional `asOf`, never after the run's clock, sets the time it reads at: records made later are left out, a
  later change is undone where the record's own timestamps give the earlier state, and shown as "not known"
  where they do not. Lists return at most 50 records, newest first, and say when they were cut. API requests,
  delivery attempts, and usage are kept only for the retention of the plan the account had then, and of its
  plan at the run's time, from `THINKXECAI_DATA_TOOLS_RETENTION`; without an entry for either plan, those lookups fail naming the plan and the setting.
- Each data tool call that ran is logged with its arguments, its time, and the evidence ids of the records it
  returned, as a `DATA_TOOL` row of the retrieval log beside the tool message.

### Running it

- `docker compose --profile app up -d` builds the backend and frontend images on every run, and the app
  containers no longer restart with Docker, so they never run older code than the working tree
  (ADR 072); `--build` is no longer needed. The backend container gets `THINKXECAI_RUN_CLOCK_ZONE` and
  `THINKXECAI_EMBEDDING_INPUT` from `.env`, and the folder `THINKXECAI_DATASET_PATH` names mounted read-only at `/dataset`.
  It also gets `THINKXECAI_DATA_TOOLS_RETENTION`.

- `docker compose up -d` now also starts the re-ranker, on `127.0.0.1:8081` (ADR 086). **A behaviour change:**
  it needs an NVIDIA GPU that Docker can use; without one, start PostgreSQL with
  `docker compose up -d postgres`, or the whole application with `docker compose --profile app up -d frontend`.
  Its first start downloads about 3 GB of image and 2.3 GB of model. See
  [backend/CONFIGURATION.md](backend/CONFIGURATION.md#the-re-ranker).

### Quality

- 1832 backend tests and 607 frontend tests; the benchmark import and an evaluation run are tested on a
  small release written for the project, in the benchmark's file layout, and each metric against
  hand-computed examples. A run against the real DeepSeek and Qwen APIs writes one
  retrieval row per answered question, and runs at both ends of the temperature and top-p ranges store
  each reply's usage. The payment platform pack is tested on made-up records changed after a chosen time; on
  a real release, 1,504 calls of its tools at four times returned no value later than the time asked.

### Not included

Feedback on chat answers and hand-written evaluation cases (moved to a later version, ADR 104),
authentication and multiple users, document formats other than Markdown, and a layout designed for
narrow screens. A reply that writes its tool calls as text is asked again only in chats; evaluation
runs store it as written, as they did when the results above were measured (ADR 106).

## 1.0.0 — 2026-11-09

The first release: every phase listed in the README is done, and the whole system was verified end to end
against a real model (DeepSeek) with local `bge-m3` embeddings. The decisions behind it are in
[docs/adr/](docs/adr/README.md) (ADR 001–067).

### Agents and models

- Agents with a name, description, system prompt, chat model, allowed tools and knowledge bases, and
  chat options (temperature, top-p, memory window; temperature and top-p are stored but not yet used
  at run time).
- Three chat models through Spring AI: DeepSeek (`deepseek-chat`), Qwen (`qwen3.8-flash`), and an
  optional Gemini (`gemini-3.8-flash`). Each call has timeouts and at most three attempts.
- A Think-Execute loop of up to 20 steps that runs tools itself, stores every assistant and tool
  message, and ends on an answer, `terminate` with text, the step cap, or a stop. Messages to one
  chat run one after another; a run that cannot finish leaves a notice saying why.
- Stopping: `POST /api/chat-sessions/{id}/stop` ends the running run and those queued behind it,
  between steps, each with a "Stopped." notice.

### Tools and knowledge

- Fixed tools (knowledge search, terminate, city, date, sample weather) and optional ones: a
  read-only PostgreSQL query (one `SELECT` in a read-only transaction on its own connection, 5-second
  limit, 200 rows) and email through the Gmail API to an allowlist of recipients.
- Every tool result records its outcome: success, `UNKNOWN_TOOL`, `INVALID_ARGUMENTS`, `REFUSED`,
  or `TOOL_ERROR`, so failures can be shown and counted.
- Markdown upload into knowledge bases: all-or-nothing, split by heading, embedded with a local
  Ollama `bge-m3`, searched with pgvector within the agent's own knowledge bases.

### Live chat and frontend

- One Server-Sent Events stream per chat pushes each stored message as it is made; a second tab
  takes the stream over, and a deleted chat closes it.
- A React frontend for agents, knowledge bases, and chats. Each run is shown as a trace: steps on a
  rail, tool results summarised and opened in place, failed and refused calls marked, a timer while
  the agent works, Stop beside Send, and Try again on a run that did not answer. Deleting a chat
  or a document can be undone for 5 seconds; deleting an agent or a knowledge base asks first.
  Usable from the keyboard, with a skip link and focus kept in place.
- Errors say what failed and what to do next.

### Running it

- `docker compose up -d` starts PostgreSQL with pgvector; `docker compose --profile app up -d --build`
  also runs the backend and frontend in containers. Ports are published on `127.0.0.1` only, and the
  backend answers only requests addressed to `localhost` or `127.0.0.1`.

### Quality

- 609 backend tests against a real PostgreSQL and 366 frontend tests, run by CI on every pull
  request, with a check that the frontend's API types match the backend's OpenAPI description.
- From PR #13 (the tool system) on, every pull request was reviewed by two reviewers (correctness and
  security; specs, tests, and maintainability) before merging; the twelve earlier ones were reviewed
  the same way afterwards and their findings fixed together (PR #14). The UI went through five design
  reviews.

### Not included

Authentication and multiple users, WebSocket transport, token-by-token streaming, document formats
other than Markdown, and a layout designed for phones (narrow windows work, but are not refined).
