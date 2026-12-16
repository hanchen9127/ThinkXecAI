# ADR 074: Each retrieval is logged and shown with its question

- **Status:** Accepted, 2026-12-03 (amends 059: a retrieval is shown with the question, not on the rail). Amended by ADR 091 (the table and the side panel show every stage; a logged section keeps its document's metadata).

## Context

A Naive run makes one fixed retrieval before its first Think and attaches the sections to the run's in-memory copy of the question (ADR 069). Nothing of it is stored. The chat cannot show what the model was given, and the planned evaluation has nothing to score retrieval against. Version 2 needs one record of every retrieval, with what was asked, how, and what came back with its provenance, and the trace needs to show it.

Five things need deciding: how much of each section a record keeps, which retrievals are recorded, how the chat learns of a new record, what happens when a record cannot be written, and where the trace shows it.

## Options considered

- **What a record keeps of each section:** a full snapshot (ids, title, document and knowledge-base names, the text the model saw, rank, provenance); ids and ranks with the text fetched by id when opened; or ids and ranks only.
- **Which retrievals are recorded:** only those that returned, including those that found nothing; or failures too, with their error.
- **How the chat learns of a record:** loaded again with the messages, the stream unchanged; or a new stream event carrying the record.
- **A record that cannot be written:** the run ends before its first Think; or the run answers anyway and the record is missing.
- **Where the trace shows it:** a step on the run's rail before the first Think; or a line on the question's band.
- **How the sections are read:** each section's text inline under the line; a table without text whose rows open the section in a dialog, a side panel, or a popover.

## Decision

A `retrieval_log` table (migration `V5`) holds one row per retrieval: the session, the user message it was made for, its kind, the RAG mode, the strategy, the query, the metadata filter, the knowledge bases searched, the sections returned, and how long it took in milliseconds. Its rows are deleted with their session and with their message. The kind is `RETRIEVAL` or `DATA_TOOL`; the data-tool columns (the tool message, the tool name, the record ids) are there for the planned data tools, and nothing writes them yet.

Each row keeps a full snapshot of its sections: chunk, document, and knowledge-base ids, title, document and knowledge-base names, the text as the model saw it, rank, and provenance (dense rank, keyword rank, fused score, re-rank score, null where a stage did not run). Re-uploading or deleting a document later does not change a row.

Only retrievals that returned are logged, zero sections included. A failed retrieval writes nothing and still ends the run with its "knowledge search is not available" notice.

The row is written after the retrieval returns and before the first model call, naming the user message the sections were attached to. A row that cannot be written ends the run before its first Think with the unexpected-error notice, so no run answers without its record; a session deleted meanwhile ends the run quietly, as a deleted session does elsewhere.

`GET /api/retrieval-log/session/{sessionId}` lists a session's rows, oldest first. The chat loads it with the messages, on the stream's `init`, and when a streamed message arrives while the last question has no row yet and the agent has knowledge bases (one without them retrieves nothing); the stream itself is unchanged. A failed load shows the history without retrieval lines.

The trace shows a retrieval on its question's band, not as a step on the rail, so the rail stays the agent's own steps as the step cap counts them. The line reads "With 3 sections from Store policies and Shipping guide" with Show, or "No matching sections in Store policies". Show opens a table in place with the rank, the title with "document · knowledge base", and the dense rank, and no section text. A row opens that section in a side panel from the right, without a mask: "Section 2 of 3", the title, the source and dense rank, and the text as plain text, scrolling when long; Previous and Next wrap, and Close or Escape returns focus to the row. An answered run's folded line starts with the count: "3 sections · 2 steps in 4.1 s". The side panel is the same at every width.

Owner, 2026-12-03, choosing each element on the design canvas.

## Trade-offs

- Rows grow with section text: about 4 KB per question at three sections, more for longer sections or a larger k, and a session's rows are read at once. If that becomes too much, the list can leave out the text and a row endpoint can give it, without changing what is stored.
- The write is in the run's path: one insert before the first Think, small beside the model calls after it.
- A database failure on the write turns an answerable question into a failed run with Try again. The log is what the evaluation reads, so a run without its record is not accepted.
- Failed retrievals leave no row; the run's notice is their only trace.
- A question deleted on its own while its retrieval runs (deleting a single message does not take the session lock) fails the row's write, and the run ends with the unexpected-error notice rather than quietly. The window is the retrieval's duration, and the message is gone either way.
- The chat learns of a new row by reloading the list, so the line appears with the run's first message rather than the moment the retrieval returns; the working row covers the gap. A stream event would need a change to the stream's contract.
- Section text is shown as plain text, not Markdown: it is the model's input as stored, and plain text cannot load images or run script.
