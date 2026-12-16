# ADR 091: The trace shows how each section was found

- **Status:** Accepted, 2026-12-16 (amends 074: the table's columns, the side panel, and what the log keeps of a section; and 075: five front matter fields are now shown)

## Context

The chat shows a question's retrieved sections in a table and opens one in a side panel (ADR 074). Both show only the rank from vector search, which was all that Naive had. Hybrid is now the default mode (ADR 090): a section that only keyword search found shows nothing, and the fused and re-rank scores are not visible, though the retrieval log stores all four values.

The trace should also show what kind of document a section comes from: its type, the dates it is in force, its API versions and its error codes. Those are the fields that a metadata filter knows (ADR 075). The retrieval log does not hold them.

## Options considered

- **The table:** separate columns for dense rank, keyword rank and re-rank score; one column "Found by" with both ranks; or the same column in words ("Both searches").
- **How a section was found, in the side panel:** one line of values; a list of labels and values; or the path through the stages, drawn as boxes.
- **The metadata, in the side panel:** one line; a list of labels and values; or one line that each table row shows too.
- **Where the metadata comes from:** stored in the log with each section when it is retrieved; or read from the document when the chat is opened.

## Decision

**The table** has the columns "Dense", "Keyword" and "Re-rank" after the section. A column is shown only when its stage ran in that retrieval, so a Naive retrieval keeps the one column "Dense". A cell is empty when that search did not find the section.

**The side panel** shows the path: Dense and Keyword, then Fused, Re-rank and Final, each a box with its value. Stages that did not run have no box, so Naive's path is Dense, then Final. A search that ran without finding the section reads "not found". Final is the section's rank.

**The metadata** is a list of labels and values in the side panel: "Document type", "Effective from", "Effective to", "API versions" and "Error codes". A field that the document does not have is left out, and a document with none of them has no list.

**The log stores the metadata** with each section at retrieval time, as it already stores the title and the text. Changing or deleting the document later does not change it. The sections are stored as JSON, so no migration is needed. Rows written before this change have no metadata and show no list. `GET /api/retrieval-log/session/{sessionId}` returns the metadata with each section.

What the model is given does not change: it sees neither the provenance nor the metadata.

Owner, 2026-12-16, choosing the table and both parts of the side panel from three drawings each.

## Trade-offs

- The table does not always read in the order of any one column. The final order combines the fused order with the re-ranker's order (ADR 090), and the log does not hold that sum, so the panel shows the final rank without the number behind it.
- Earlier rows never gain metadata. Reading it from the document instead would fill them in, but with today's values, and with nothing once the document is deleted.
- A front-matter key other than these five is not shown. Showing another one means reading it in the two searches and adding a label.
- The search queries read five more values for each section they return, from the document row that they already join.
