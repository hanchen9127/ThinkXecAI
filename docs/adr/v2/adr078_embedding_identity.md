# ADR 078: Each knowledge base records the identity of its embeddings, and a mismatch fails visibly

- **Status:** Accepted, 2026-12-08.

## Context

A chunk's vector can only be compared with a query vector made by the same model, from the same model files,
with the same number of dimensions, and from the same kind of text. Version 1 records none of these. If the
local model is pulled again with new weights, or a chunk starts being embedded from its title and content
instead of its title alone, old and new vectors sit side by side and a search ranks one against the other
without any sign that the ranking means nothing. The planned comparison of title-only and title-plus-content
embeddings needs this to be impossible.

The identity has five parts: the provider (`ollama`), the model (`bge-m3`), the model's digest as Ollama
reports it (`GET /api/tags`), the dimensions (1024), and what is embedded (`title`). The decisions: where it is
stored, when a knowledge base gets it, when the digest is read, what a search over several knowledge bases does
when one does not match, what existing knowledge bases get, and whether the API shows it.

## Options considered

- **Storage:** columns on `knowledge_base`; a separate table that knowledge bases point to; on each chunk.
- **When a knowledge base gets it:** at its first upload, an empty knowledge base having none; at creation.
- **When the digest is read:** with every embedding call; once per process, at the first embedding; never, a
  configured value instead.
- **One mismatched knowledge base among several:** the whole search fails and returns no chunks; the mismatched
  ones are left out with a notice and the others searched.
- **Existing knowledge bases:** fill the four parts version 1 always used and take the digest from the first
  embedding afterwards; mark them unknown, so their searches fail until they are embedded again; fill the four
  parts and never check their digest.
- **The API:** knowledge-base responses carry the identity; not shown now.
- **What the user is told:** a notice of its own naming the knowledge base, the differing part, and the fix; the
  usual notice, with the details only in the server log.

## Decision

**Columns on `knowledge_base`.** One identity per knowledge base, next to it; no join, and no way for one
knowledge base to hold vectors of two identities.

**A knowledge base takes the current identity when it has no chunks.** An empty knowledge base, new or emptied
by deleting its documents, holds no vectors, so nothing in it can mismatch; its next upload records the
identity of the embedding that made its chunks. An upload into a knowledge base that has chunks and a different
identity is refused, so vectors never mix.

**The digest is read from Ollama with every embedding call.** The check then always uses the model that will
actually embed, and a model pulled again while the backend runs is caught at the next search or upload. When
Ollama does not list the configured model, the embedding fails like any failing embedding call.

**One mismatch fails the whole search.** A search over several knowledge bases where any one does not match
returns no chunks. A result is then always over every knowledge base asked for, never quietly over part of
them.

**The user sees what to do; the log sees why.** A run whose retrieval fails on a mismatch ends with the same
notice as any failed retrieval ("knowledge search is not available"), and a refused upload's message says how
to recover, without identity values. A warning in the server log names each mismatched knowledge base, by id
and name, and every part that differs, with its recorded and its current value.

**Existing knowledge bases are marked unknown.** The migration gives knowledge bases that already have chunks
an unknown identity. Their searches fail and uploads into them are refused; the refusal says how to recover:
delete the knowledge base's documents and upload them again, or create a new knowledge base.
Knowledge bases without chunks simply have no identity yet.

**The API does not show the identity yet.** It can be added to the knowledge-base responses later, for
example with the evaluation screens.

## Trade-offs

- Every knowledge base made before this change must be embedded again before it can be searched; there is no
  re-embed action yet, so that means uploading its documents again. A benchmark imported before this change is
  deleted and imported again.
- Each search and each upload makes one more local request to Ollama, a few milliseconds.
- One stale knowledge base blocks every search that includes it, also over knowledge bases that match.
- The identity is not visible until something fails, and then only in the server log; in the chat a mismatch
  looks like any unavailable search.
- Changing what is embedded (title plus content) will need a way to embed a knowledge base again; that comes
  with the decision on what a chunk's embedding is made from.
