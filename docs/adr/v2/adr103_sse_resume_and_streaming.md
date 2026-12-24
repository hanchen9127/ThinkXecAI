# ADR 103: Saved messages are numbered per session, a reconnect reads what it missed, and chat answers stream as they are written

- **Status:** Accepted, 2026-12-24

## Context

A chat's stream sends each message a run saves, once, to the tab that has the stream open (ADR 044, 048). Two problems
remain:

- **A reconnect reloads everything.** On `init` the chat loads the whole history again to fill what it missed while
  disconnected. Nothing says what it already has, so a long chat reloads all of it after every blip.
- **An answer appears all at once.** Every model call waits for the whole reply. The chat shows the working row for
  the whole call, then the full paragraph at once.

Spring AI's streaming calls (1.1.8) do not use the clients the backend configures for plain calls (ADR 039):

- DeepSeek and Qwen stream through `WebClient`, so the `RestClient` timeouts and DeepSeek's "thinking disabled"
  interceptor do not apply to them.
- A streaming call is never retried.
- DeepSeek's request has no field for `stream_options`, so a stream reports no token usage. Qwen's OpenAI client has
  `streamUsage`.
- Gemini streams through its SDK. Its parts arrive in pieces, and its function calls come whole.

## Options considered

1. **How answers appear word by word.**
   - Real streaming for every model's chat runs.
   - Real streaming for DeepSeek only.
   - The answer still arrives whole, and the chat types it out.
2. **Where a message's sequence number comes from.**
   - A counter on the session, taken under the session lock every save already holds.
   - An event table with a copy of every saved item.
3. **How a chat catches up after a reconnect.**
   - Saved messages carry their number as the SSE event id, and the chat reads the messages after its last number.
   - The backend replays the messages after `Last-Event-ID` on the new connection.
4. **What a streamed text event carries.**
   - The step's whole text so far, at most every 100 ms.
   - Only the new piece.

## Decision

Owner, 2026-12-24: the first option of each.

1. **Chat runs stream every model call.** Evaluation runs keep the plain call.
   - Each model's streaming client gets the same timeouts and settings as its plain call: the connect timeout, and
     thinking disabled for DeepSeek. A streaming call also asks for its usage: DeepSeek and Qwen through
     `stream_options`, which the app adds to their requests, and Gemini through its usage metadata.
   - The read timeout applies to the gap between two pieces of a stream, for every model, in the runtime.
   - A stream that fails before its first piece is retried like a plain call: at most 3 attempts, 2 and 6 seconds
     apart, for the same errors. One that fails after its first piece is not retried, since the chat has shown part of
     the reply.
   - The pieces of one call make one assistant message (text, tool calls, usage), saved as before. Nothing of a reply
     whose stream failed is saved.
   - A DeepSeek or Qwen stream that ends without a finish reason was cut short, for example by a gateway closing the
     body, and fails like a stream that broke. Gemini's client gives every piece a finish reason, so its streams
     cannot be checked this way (owner, 2026-12-25, after review).
2. **`chat_session.last_seq` counts the session's saved messages.** Each saved message takes the next number, under the
   session lock that every save already holds; `chat_message.seq` is unique in its session. `V24` numbers the
   messages stored so far in the order they were saved.
3. **A saved message's SSE event carries its number as its id.** On `init` the chat reads
   `GET /api/chat-messages/session/{id}?after=<its last number>` and merges by id. A page loaded from scratch reads
   them all.
4. **A text event carries the step's text so far.** It has no number, is sent at most every 100 ms, and is never
   replayed. The saved reply replaces it. A chat that reconnects mid-answer shows the text again at the next event.

## Trade-offs

- **A chat run's model calls are no longer the evaluation's.** Evaluation runs keep the plain call, so their results
  stay comparable with Phase 18 and 19. A difference between the two paths shows only in chat.
- **A stream cut after its first piece fails the call.** A plain call would have been tried again; the user gets the
  "model did not respond" notice and Try again.
- **The text of a step that ends in tool calls also streams.** It shows as the run's thought, as it does once saved.
- **Text events are not stored.** A reconnect loses nothing saved, but the partial text of a reply comes back only
  with the next event or the saved reply.
- **More code per model.** DeepSeek needs its request extended for `stream_options` and thinking, which Spring AI does
  not offer; it goes once a Spring AI release supports both.
