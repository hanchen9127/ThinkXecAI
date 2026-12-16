# ADR 075: Front matter is document metadata, and chunks know their section

- **Status:** Accepted, 2026-12-04. Revised the same day, before merge: the filter fields are no longer copied onto chunks; a filter selects documents first. Amended by ADR 088 (the filtered chunk search is exact, without an index scan) and by ADR 091 (the retrieval log's endpoint and the chat show five of the fields with each retrieved section).

## Context

Version 1 reads an uploaded Markdown file only as Markdown. A file that starts with a YAML front-matter block, as many documentation tools write them, does not get metadata: CommonMark reads the opening `---` as a thematic break and the YAML lines with the closing `---` as a level-2 setext heading, so the block becomes a section whose title is the YAML text. That section is embedded and searched like any other.

Version 2 needs that block. The benchmark's documents describe themselves in it (an id, a type, the API versions they cover, the dates they are in force, the error codes they discuss), and two later steps depend on it: evaluation aligns evidence by document and section (Phase 16), and retrieval filters by effective date, API version, document type, and error code (Phases 17 and 18). A chunk also does not know where it sits in its document, which the alignment and the planned "read the neighbouring sections" tool need.

The decisions: how the block is read; what is refused; the types of the known keys; where the fields that retrieval filters on are stored; how a chunk records its place; whether the dense search applies the filter now; what happens to documents uploaded before; whether clients see the metadata; and whether a document id must be unique.

## Options considered

- **Reading the block:** flexmark's YAML front-matter extension to find it and SnakeYAML to parse it; the extension alone, which yields a list of strings per key and no YAML types or errors; or finding the `---` lines in the application and parsing them with SnakeYAML, with no parser extension.
- **Refusing:** only YAML that does not parse; also a known key of the wrong type; or also a block that is not a key–value map and a block that is opened but never closed.
- **A single value where a list is expected** (`error_codes: E-1`): read as a one-item list, or refused as the wrong type.
- **The filter fields:** typed columns on `document`, joined in every filtered search; the same columns copied onto each chunk, as `kb_id` already is; the whole front matter copied onto each chunk as JSON (LangChain's `cmetadata`); expression indexes on the JSON metadata; or the metadata kept only on the document, a filter first selecting the matching documents there (as KamaAgenticRAG keeps it) and the search then limited to their ids.
- **The heading path:** a text array from the outermost heading down to the section's own; one text joined with ` > `; or the ancestors only.
- **The filter in dense search:** stored now and applied by the first change that passes a filter; or applied now, treating a document without a date or version either as unknown (excluded) or as unrestricted (kept).
- **Earlier documents:** new columns left empty until a document is uploaded again; or a Java migration that re-reads each stored file.
- **Clients:** nothing new; a read-only field in the document API; or the field and a display in the knowledge-base view.
- **The document id:** not enforced; or unique within a knowledge base.

## Decision

**Reading.** flexmark's YAML front-matter extension finds a block that opens on the file's first line (after the byte order mark is removed and line endings become LF) with `---` and closes with `---` or `...`. SnakeYAML parses the block's text with safe loading: no custom tags, a limit on aliases, and only plain data types. This replaces v1's "do not enable additional parser extensions" for this one extension. The block is never section content, never a section title, and never embedded; the first section is the first heading after it. A file without front matter is read exactly as in v1.

**Refused with `400`, before the embedding call,** naming the file and, where there is one, the key:

- YAML that does not parse, with its line;
- a block that is not a key–value map (a list or a single value); an empty block (`---` followed by `---`) is accepted and gives no metadata;
- a first line `---` with no closing line, so a file that starts with a Markdown thematic break is refused too;
- a known key whose value has the wrong type.

**Known keys and their types,** each optional:

- text: `doc_id`, `doc_type`, `authority`, `language`;
- list of text (an empty list allowed; a single text is the wrong type): `product_areas`, `supersedes`, `error_codes`, `rule_ids`;
- `api_versions`: a list of text, or the text `all_supported`;
- dates, `yyyy-MM-dd` whether quoted or not, or null: `effective_from`, `effective_to`.

The whole block is stored in `document.source_metadata` (`JSONB`, null without front matter or with an empty block). Other keys are kept as YAML read them (text, numbers, booleans, lists, maps); a date in another key is kept as `yyyy-MM-dd` text.

**A filter selects documents first.** The front matter is stored once, in `document.source_metadata`, and no key of it becomes a column: a knowledge base with another metadata convention needs no migration. A filtered search first reads the ids of the documents, in its knowledge bases, whose metadata meets the filter, and then searches only their chunks (`doc_id` among those ids), so a dense search, and in Phase 17 a BM25 search, reuses one list. Every filter is about a document, as front matter is; a chunk carries none of it.

**A chunk's place.** `section_no` numbers the sections that become chunks from 1 in document order (a heading without text is not counted). `heading_path` is a text array from the outermost enclosing heading down to the section's own title: a heading's parent is the nearest earlier heading of a lower level, so a skipped level leaves no gap. In a title written over several lines, each line break becomes a space, in `heading_path` and in the chunk's title alike.

**The filter in dense search, now.** A `MetadataFilter` given to the dense retriever selects the documents in SQL over their metadata; the chunk search keeps to those documents inside the strict-order index scan of ADR 024, so a filtered search still returns k results when k match. When no document matches, nothing is searched. The rules:

- an effective date `t` keeps a document when `effective_from` is missing or not after `t`, and `effective_to` is missing or after `t`;
- an API version keeps a document whose `api_versions` contains it, is `all_supported`, or is missing;
- document types keep a document whose `doc_type` is one of them (a document without a type is dropped);
- error codes keep a document whose `error_codes` contains any of them, not all of them (a document without codes is dropped).

A missing date or version means "not restricted"; a missing type or code means "does not match". The fixed pipelines still pass no filter.

**Earlier documents.** `V6` adds `source_metadata`, `section_no`, and `heading_path` as nullable columns, in plain SQL. A document uploaded before keeps working as in v1, with no metadata, section number, or heading path, and with its front-matter section, until it is uploaded again.

**Clients.** The API and the UI do not change: the metadata serves retrieval and evaluation.

**The document id.** A `doc_id` is unique within a knowledge base; a second upload with the same `doc_id` there is refused with `409`, also when two uploads race.

Owner, 2026-12-04.

## Trade-offs

- A Markdown file that starts with a thematic break (`---`) is refused, although v1 accepted it. Its author removes the line or adds front matter. Front matter that is quietly half-read would be worse: a wrong date would drop or keep a document in every filtered search with nothing to show why.
- A list key written as a single value is refused; the author writes `[E-1]`. One rule per key keeps the parser and its messages short.
- A filtered search is two queries, the documents and then their chunks, and the list of document ids grows with the corpus: fine for thousands of documents, not for millions with a broad filter. The first query also tells how many documents match, which a later change can use to rank the few chunks of a narrow filter by an exact scan instead of the index.
- A filter can only be about a whole document. Metadata of a single section would need storage on chunks; front matter has none.
- The filter rules are SQL over JSON keys (a date read from text), not typed columns; the upload's type checks are what make them safe.
- An error-code filter keeps only documents that list codes in their front matter, typically troubleshooting guides and support cases. Business rules and API references that explain why a code occurs usually list none, so a search filtered by a code cannot find them. The filter suits finding the guide for a reported code, not the later steps of a question that needs the rule behind it; the Agentic guidance (Phase 18) has to say so.
- Error codes match on any one of those given, so a search for two codes returns the documents of either. Finding only the documents that list all of them takes a search per code and a comparison of the results.
- The dense filter exists before any mode passes one, and its rules and `MetadataFilter`'s fields still name the benchmark's keys: a new convention needs no migration, but its filter rules are code. Its rules for a missing date or version are chosen now, before they can be measured; Phase 17 can revisit them with an amendment.
- Documents uploaded before this change keep their front-matter section and have no section numbers or heading paths until they are uploaded again; nothing tells the user. Re-reading stored files in a migration would tie the migration to the parser's code.
- The metadata cannot be seen in the UI, so a refused or surprising value is found only through the upload's error or the database.
- A document id that must be unique makes uploading a corrected version of a document a delete followed by an upload.
