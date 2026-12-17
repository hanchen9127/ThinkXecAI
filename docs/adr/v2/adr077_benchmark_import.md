# ADR 077: The benchmark is imported from a local path, in the background, and resumes after a failure

- **Status:** Accepted, 2026-12-06. Amended by ADR 092 (the import also reads records, and refuses another release while one release's records are stored).

## Context

Version 2 measures its retrieval modes on a benchmark that is kept on the owner's machine and never enters the repository. Before anything can be measured, ThinkXecAI has to read that benchmark: its documents become knowledge bases, its questions become evaluation cases, and each question's document evidence, which the benchmark names by its own chunk numbering, has to point at ThinkXecAI's chunks. The import reads the dataset from `THINKXECAI_DATASET_PATH`; tests and CI read only a small fixture in the same file layout, written for the project.

Uploading the benchmark's documents embeds roughly 800 sections with the local embedding model, which takes minutes, and any of those calls can fail. The decisions: what the release check compares, how the import runs, what a failed import leaves behind, how much of hand-written cases this first change builds, how the Docker setup reaches the dataset, and where the check that keeps benchmark ids out of committed files runs.

## Options considered

- **Release check:** a SHA-256 of the release manifest pinned in configuration, so only that one release imports; the release's own checksum file and the file hashes its manifest lists, so any intact release imports and a changed file is refused; or both.
- **Running:** in the background, `POST` answering at once with the import's id and the progress and report read with `GET`; or within the request, `POST` answering when the import is done.
- **After a failure:** remove everything the import created; keep what it finished, mark the import failed, and let a new import continue from there; or keep it, mark it failed, and leave the clean-up to the owner.
- **Hand-written cases now:** only their fields and `source`, the API coming with the evaluation screens; or also the case API (create, update, delete, list) now.
- **Docker:** mount the dataset folder into the backend container; or support the import only when the backend runs on the host.
- **The id check:** a shell step in a GitHub Actions workflow; a script file the workflow runs and the owner can run by hand; or a backend test that scans the repository.

## Decision

**The release checks itself.** The import reads the release manifest, refuses it when its SHA-256 differs from the release's checksum file, and refuses the dataset when a file the import reads (the documents, the chunk index, the evidence resolution) differs from the hash the manifest lists for it, or when a document's front matter does not carry the `doc_id` the chunk index gives it (the upload stores a document under its front matter's id, and a later import finds it by the index's). No hash is pinned in the code or configuration: an intact release imports, and a release with another id becomes another dataset. Importing a release that is already imported completely changes nothing; a release whose id is already imported but whose manifest hash differs is refused with `409`, so a changed release never merges into the old dataset.

**Docker reaches the dataset through a read-only mount.** The backend container mounts the folder named by `THINKXECAI_DATASET_PATH` at `/dataset`, read-only, and its own variable is set to `/dataset` only when the owner's is set; otherwise an empty placeholder folder is mounted and the import is refused by name, as on the host.

**In the background.** `POST /api/benchmark/import` checks the path and the release, records an import, answers at once with its id and status `RUNNING` (envelope code `200`, as every success in the API), and runs the import on an executor of its own, with one thread. `GET /api/benchmark/import/{id}` gives its status (running, completed, failed with a reason) and, when done, its report: documents and cases imported, cases fully aligned, and every piece of evidence that did not align. Only one import runs at a time; a second `POST` while one runs is refused with `409`. Only one backend runs imports against a database: a backend takes any `RUNNING` import it did not start for one a restart left behind.

**A failure keeps what was finished, and the next import continues.** Each document is uploaded through the normal upload path and is committed on its own, as an upload is. When a call fails, the import is marked failed with the reason, and the knowledge bases, documents, and cases already stored stay. A new import of the same release reuses them: a document whose `doc_id` is already in its corpus's knowledge base (unique there, ADR 075) is skipped, cases already stored are not added again, and the alignment and the report are computed over everything at the end.

**Cases have one shape, whatever their source.** `eval_case.source` is `BENCHMARK` or `MANUAL`, with the same fields for both; the benchmark's name stays out of the code. This change builds the import only: the API for hand-written cases comes with the evaluation screens, which decide its shape.

**The id check is a workflow step.** A step in a GitHub Actions workflow runs `git grep` for the benchmark's document and question id patterns over `backend/`, `ui/`, `db/`, and `docs/adr/`, and fails the pull request's checks on any match, naming the file and line. The fixture uses an id format of its own, so it never matches.

## Trade-offs

- With no pinned hash, the check proves a release is intact, not that it is the release the published numbers came from; the dataset's stored release id and manifest hash say which one a report used.
- A background import needs a status that outlives the request and an executor task; a restart during an import leaves it marked running until the next import, which marks a stale running import failed before it starts.
- Resuming keeps partial knowledge bases in the database after a failure; they are visible in the knowledge-base list until the import completes.
- Hand-written cases have their columns before any way to create them.
- The id check runs only in CI, so a match is found after a push, on the pull request, not before.
- Owner, 2026-12-06.
