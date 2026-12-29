# ThinkXecAI frontend

React 19 + TypeScript + Vite 8 + React Router 8 + Ant Design, styled with Tailwind. See the repository
README for running the whole system.

## Using the app

The icon rail switches between five pages. They are laid out for a wide screen.

- **Overview** (`/`): what ThinkXecAI is for, a box per RAG mode, the latest chats, counts of
  what exists, the steps of where to start with the next one marked, and summaries of the agents, knowledge
  bases and the latest evaluation.
- **Agents:** create and edit agents, each with its model, RAG mode, tools and knowledge bases; Start chat
  begins a chat with one.
- **Knowledge bases:** create one, then drop Markdown files (up to 1 MB) onto its page to index them.
- **Chats:** each run shows as a trace of its steps and tool results as they arrive, with a timer, Stop and
  Try again; the answer shows as it is written and the steps fold above it when it is done.
- **Evaluation:** import the benchmark, browse its cases, start retrieval or agent runs and read their
  reports, score an agent run's answers, and compare two or three scorings.

How the chat behaves:

- Each message is sent with a request id, so a send that is repeated after a failure appears once.
- Stop takes effect between steps; a failed tool call is marked with its reason on the trace.
- Deleting a chat or a document waits 5 seconds for Undo.
- A run goes on when its tab is closed; its messages are stored and shown when the chat is opened again, and a
  reconnect loads only what was missed.
- One chat is live in one tab at a time; opening it in another tab moves the stream there.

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

| Folder                                                                                  | What is in it                                                                                                                                   |
| --------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------- |
| `api/`                                                                                  | The typed API client (below)                                                                                                                    |
| `layout/`                                                                               | The icon rail, list panel, and content area; which section a path belongs to                                                                    |
| `components/tabs/`                                                                      | The list panel of each section: agents, chats, knowledge bases, evaluation datasets                                                             |
| `components/views/`                                                                     | One page per route, each loaded when first opened                                                                                               |
| `components/chat/`, `agents/`, `overview/`, `knowledgeBases/`, `evaluation/`, `modals/` | Their parts; the pure rules (grouping messages, forms, file checks, labels and filters) sit in `.ts` files                                      |
| `contexts/`, `hooks/`                                                                   | The shared agent, knowledge-base, chat, tool, and dataset lists; loading data; polling; the SSE stream; delete with Undo; the working indicator |
| `test/`                                                                                 | The fake backend (`fakeApi`), the fake `EventSource`, and `renderApp` for whole-app tests                                                       |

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
