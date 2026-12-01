# ADR 069: Fixed retrieval results are attached to the question

- **Status:** Accepted, 2026-11-30

## Context

In version 1 the model searches knowledge bases itself, through `KnowledgeTool`: it decides whether to search, which knowledge base, and with what query, and the sections come back as a tool result. Version 2 adds retrieval modes that search before the model is called (a fixed pipeline: one search with the user's message before the first Think), so their results are not the answer to any tool call the model made. Storing them as an invented tool call and result would show the model, the chat history, and any later evaluation a call the model never made.

The results still have to reach the model somewhere. Two constraints apply. Every model call has exactly one system message, because the Gemini model of the framework version in use refuses a second one (ADR 041). And Gemini refuses a history that ends with the model's turn, which is why a run's memory ends with the message it answers (ADR 046).

## Options considered

- **Where the results go:**
  - attached to the run's in-memory copy of the answered user message: the context sits next to the question, document text has the authority of user text rather than of instructions, and the system message stays the same on every call of an agent;
  - a section of the system message, after the runtime instructions: the smallest change, but the system message then differs on every run, the context sits far from the question, and document text reads as instructions;
  - a separate user message right before the question: the question stays as typed, but two user messages in a row are merged or refused differently by each provider.
- **What each section shows:** a rank number, the section title, the document and knowledge-base names, and the content; title and content only; or the content only, as `KnowledgeTool` returned it.
- **Nothing to attach:** for an agent without knowledge bases, and for a search that found nothing, either attach nothing in both cases, or skip only the first and say "nothing found" in the second.
- **What the instructions say:** keep the knowledge-base list and say how to use the attached sections; also forbid answering from anything but the sections; or drop the list.

## Decision

The results are attached to the in-memory copy of the user message the run answers, after its text, as a block that starts with "Retrieved context:". Each section is numbered by rank and shows its section title, then a line naming its document and knowledge base, then its content:

```
<question as typed>

Retrieved context:

[1] Database setup
(from: install.md, knowledge base: Product docs)
Run the init script, then ...

[2] ...
```

The stored message does not change, the block is built again by each run, and the chat API and the trace show the question as typed. Only the run's own question gets a block; earlier questions in its memory appear as they were stored.

An agent without knowledge bases makes no search and gets no block. A search that finds nothing attaches "Retrieved context:" with "No matching sections were found in your knowledge bases.", so the model can tell that a search ran.

The system message keeps the knowledge-base list of ADR 041 (`- <id>: <name> — <description>`). Its last line, which told the model to search them with `KnowledgeTool`, becomes the mode's guidance: sections retrieved from these knowledge bases for the current question are attached to it; use them where they apply, and say so when they do not contain the answer. The model may still answer from its own knowledge and use its other tools.

Owner, 2026-11-30.

## Trade-offs

- A later run does not see the sections an earlier run was given, only that run's answer. A follow-up question is searched on its own text, so "and the second one?" retrieves poorly; rewriting the query from the conversation is not part of this decision.
- The retrieved text is not in the chat history. What a run was given is recorded by the retrieval log (a later change), not by the messages.
- The names in the block come from the database at run time, so a renamed document or knowledge base shows its new name in later runs.
- Retrieved documents still reach the model as text it may follow. Putting them in the user turn lowers their weight compared with the system message, but does not make a document's instructions harmless; the documents are the owner's own uploads (ADR 033).
