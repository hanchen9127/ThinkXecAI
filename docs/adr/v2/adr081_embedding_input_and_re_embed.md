# ADR 081: What a chunk is embedded from is a setting, and a knowledge base can be embedded again in place

- **Status:** Accepted, 2026-12-10.

## Context

A chunk is embedded from its section title alone, as in version 1. A title is usually a few words, while a
question is a sentence, and many sections share generic titles ("Status", "Errors", "Limits") across documents.
Before the Naive baseline is fixed, the roadmap measures what a chunk should be embedded from, and the choice
needs the candidates measured on the same cases with everything else unchanged.

Each knowledge base already records what its chunks were embedded from (`input`, ADR 078), and a search refuses
to compare vectors of different inputs. What is missing is a way to produce another input's vectors. Deleting a
knowledge base's documents and uploading them again would give every chunk a new id, while the benchmark's cases
are aligned to chunk ids at import and every stored run refers to them; the benchmark release cannot be imported
twice, and deleting it would delete the runs being compared against.

Every chunk already stores what any of the candidates needs: its title, its heading path (ADR 075), and its
section text.

## Options considered

- **Candidates measured:** title only against title and section text; those two and the heading path with the
  section text.
- **Producing the second embedding:** a setting for the input plus an action that embeds a knowledge base again
  in place; a second vector column per input, each strategy choosing one.
- **Starting the re-embed:** an endpoint that answers when done; an endpoint starting background work read by
  polling; a startup option that re-embeds every knowledge base whose identity differs.
- **An upload or delete during a re-embed:** it waits; it is refused with `409`.
- **A chunk without a heading path under the heading-path input:** its title stands for the path; the re-embed is
  refused.
- **After the choice:** the setting stays, with the chosen input as its default; the setting and the other inputs
  are removed.

## Decision

**Three inputs are measured.** `title` (as now), `title-content` (the title, a blank line, the section text), and
`path-content` (the heading path joined by ` > `, a blank line, the section text). The middle one separates what
the section text adds from what the section's place in its document adds; text with its heading context is the
usual practice today.

**A setting chooses the input, and re-embedding happens in place.** Uploads embed with the configured input, and
the current identity's `input` names it, so the existing identity check keeps inputs apart.
`POST /knowledge-bases/{kbId}/re-embed` embeds every stored chunk of one knowledge base again with the current
identity, replaces each chunk's vector without changing its id, records the new identity, and answers when it is
done. Documents, files, chunk ids, case alignment, and the stored results of earlier runs are kept. The same
action serves later identity changes where the text stays the same: a model pulled again with new weights, or
another model; a changed document still needs uploading again.

**A re-embed holds the knowledge base like an upload.** It locks the knowledge base's row for its writes, so an
upload or a delete there waits for it rather than failing.

**A chunk without a heading path is a path of one.** Chunks stored before heading paths were recorded use their
title as the path, which is what the path's last element always is.

**The setting stays after the choice.** The chosen input becomes its default, recorded in a later ADR with the
measured reports, and the others stay selectable so the comparison can be repeated, for example once hybrid
search and reranking exist.

## Trade-offs

- Re-embedding replaces the vectors it embeds again: the earlier input's vectors are not kept beside them, so a
  knowledge base is searchable with one input at a time, and switching back means re-embedding again.
- The endpoint answers only when every chunk is embedded again, which suits knowledge bases of hundreds of
  sections; a much larger one would want background work.
- Model-written context per chunk, a known further step, is not among the candidates: it needs a chat model call
  per chunk at upload.
- Owner, 2026-12-10.
