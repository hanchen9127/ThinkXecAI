-- Front matter as document metadata (ADR 075). Every new column is nullable, with no backfill: a document
-- uploaded before keeps working as in v1, with no metadata, section number, or heading path, until it is
-- uploaded again. The front matter is stored once, on the document, in whatever keys it has: a filter selects
-- the matching documents from it first, so no metadata convention becomes a column.

-- The whole front-matter block as YAML read it; null without front matter or with an empty block.
ALTER TABLE document ADD COLUMN source_metadata JSONB;

-- A doc_id is unique within a knowledge base; the id stays in the metadata, so the index is on the expression.
-- Only documents whose front matter has the key are indexed.
CREATE UNIQUE INDEX document_kb_doc_id ON document (kb_id, (source_metadata ->> 'doc_id'))
    WHERE source_metadata ? 'doc_id';

-- A chunk's place in its document, from its Markdown headings.
ALTER TABLE chunk_bge_m3
    ADD COLUMN section_no   INTEGER,  -- from 1 in document order, over the sections that become chunks
    ADD COLUMN heading_path TEXT[];   -- outermost enclosing heading down to the section's own title
