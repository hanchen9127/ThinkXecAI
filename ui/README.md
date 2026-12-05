# ThinkXecAI frontend

React 19 + TypeScript + Vite 8 + React Router 8 + Ant Design, styled with Tailwind. See the repository
README for running the whole system.

## Using the app

The icon rail on the left switches between three lists:

- **Agents** — New agent opens a dialog with sections (basics, model, tools, knowledge, chat
  options). Knowledge starts with the RAG mode, one card per mode the backend has, the default
  already chosen; the knowledge bases it searches follow. Clicking an agent opens its profile, which
  shows its mode after its model; Start chat begins a chat with it.
- **Knowledge bases** — create one, then drop Markdown files (`.md` / `.markdown`, up to 1 MB)
  onto its page. A file waits in the list while its sections are indexed. Deleting a knowledge base
  removes it from every agent that used it, and the dialog names those agents first.
- **Chats** — the newest first, with search by title or agent. A new chat asks what the chosen
  agent should look into; sending starts the agent. Its steps appear on a rail as they are
  produced: what it thought, and each tool it called with a one-line summary of the result (Show
  opens the arguments and the full result). A timer counts while it works. Once it answers, the
  steps fold into one line ("6 steps in 7.0 s" and the tools used) above the answer; Show steps
  opens them again.

While the agent works, a **Stop** button sits beside Send, and stays there while you type a
correction. Stopping takes effect between steps, so a model call or tool already running finishes
first; the button reads Stopping… until the run ends with "Stopped.". Stop also ends the messages
queued behind it. Send still queues a message while the agent works. "Stopped." and a run that could
not finish end with **Try again**, which sends the same question again. It shows only while that
notice is the last thing in the chat; to repeat an earlier question, send it again yourself.

A tool call that failed is marked on the rail with its reason: "Refused:" (a rule said no, such as a
query that is not a single SELECT) with a ring, and "Wrong arguments:", "Unknown tool:", or "Failed:"
with a red cross. A run that ends with a notice stays open, so its steps can be read.

Deleting a chat or a document waits 5 seconds for Undo before it is sent; leaving the page or
closing the tab sends it at once. Messages keep arriving if you close the tab mid-run: they are
stored, and the chat shows them all when it is opened again.

One chat can be live in one tab at a time. Opening it in a second tab moves the live stream there;
the first tab says the chat is open in another tab and offers Use it here, which takes it back. A
chat deleted in another tab is closed with a notice. A chat whose agent was deleted stays readable
but cannot continue.

While the backend is not up, the app shows an error with Try again; uploads, and answers of agents with
knowledge bases, fail while Ollama is not running.

## Scripts

| Script                            | What it does                                                                       |
| --------------------------------- | ---------------------------------------------------------------------------------- |
| `npm run dev`                     | Vite dev server; the backend must run on `http://localhost:8080`                   |
| `npm run build`                   | Type-check and build into `dist/`                                                  |
| `npm run typecheck`               | `tsc -b`, including the compile-time API type checks in `src/api/api.type-test.ts` |
| `npm run lint`                    | ESLint; any warning fails                                                          |
| `npm test`                        | Vitest unit tests (`src/**/*.test.ts(x)`, jsdom); no backend needed                |
| `npm run format` / `format:check` | Prettier                                                                           |
| `npm run gen:api`                 | Regenerate `src/api/schema.d.ts` from `../backend/target/openapi.json`             |

## Layout of `src/`

| Folder                                                      | What is in it                                                                                                                 |
| ----------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------- |
| `api/`                                                      | The typed API client (below)                                                                                                  |
| `layout/`                                                   | The icon rail, list panel, and content area; which section a path belongs to                                                  |
| `components/tabs/`                                          | The list panel of each section: agents, chats, knowledge bases                                                                |
| `components/views/`                                         | One page per route, each loaded when first opened                                                                             |
| `components/chat/`, `agents/`, `knowledgeBases/`, `modals/` | Their parts; the pure rules (grouping messages, forms, file checks) sit in `.ts` files with their own tests                   |
| `contexts/`, `hooks/`                                       | The shared agent, knowledge-base, chat, and tool lists; loading data; the SSE stream; delete with Undo; the working indicator |
| `test/`                                                     | The fake backend (`fakeApi`), the fake `EventSource`, and `renderApp` for whole-app tests                                     |

Colours, radii, and sizes are named once in `index.css` (`@theme`) and `theme.ts` (Ant Design), kept
equal by a test; components use those names, and lint refuses bracketed Tailwind values.

## API client

- `src/api/http.ts`: `fetch` wrapper that unwraps the backend's `{ code, message, data }` envelope and
  throws `ApiError` otherwise (also for a non-JSON reply, with its HTTP status). Path ids go through
  the `path` tag, which encodes them.
- `src/api/schema.d.ts`: generated from the backend's OpenAPI description; never edit it by hand. CI
  regenerates it and fails when the committed copy differs.
- `src/api/api.ts`: one typed function per endpoint, with request and response types derived from the
  generated schema by endpoint path.

After changing a backend request or response, run the backend tests (they export
`backend/target/openapi.json`), then `npm run gen:api`, and commit the regenerated file.
