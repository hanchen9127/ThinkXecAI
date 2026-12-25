import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { type ApiCall, deferred, fakeApi } from '../test/fakeApi'
import { RAG_MODES } from '../test/ragModes'
import { renderApp } from '../test/renderApp'
import { TOOLS } from '../test/tools'

const agent = (id: string, name: string) => ({
  id,
  name,
  description: null,
  model: 'deepseek-flash',
  allowedTools: [],
  allowedToolPacks: [],
  allowedKbs: [],
  chatOptions: { temperature: 0.7, topP: 1, messageLength: 10 },
  systemPrompt: null,
  createdAt: '2026-11-01T03:00:00',
  updatedAt: '2026-11-01T03:00:00',
})
const storeAnalyst = agent('a1', 'Store analyst')
const supportDesk = agent('a2', 'Support desk')

const session = (id: string, title: string | null, agentId: string | null, updatedAt: string) => ({
  id,
  title,
  agentId,
  createdAt: updatedAt,
  updatedAt,
})

let clock = 0
const msg = (role: string, content: string | null, metadata: object | null = null) => {
  clock += 1
  const at = `2026-11-02T03:00:${String(clock).padStart(2, '0')}`
  return {
    id: `m${clock}`,
    sessionId: 's1',
    seq: clock,
    role,
    content,
    metadata,
    createdAt: at,
    updatedAt: at,
  }
}
const toolCall = (id: string, name: string, args: string) => ({
  toolCalls: [{ id, type: 'function', name, arguments: args }],
})
const toolResult = (id: string, name: string, data: string) =>
  msg('tool', null, { toolResponse: { id, name, responseData: data, failure: null } })

function history() {
  clock = 0
  return [
    msg('user', 'Which phones are out of stock, and when do they come back?'),
    msg(
      'assistant',
      'I will find the phones that are out of stock.',
      toolCall('c1', 'dataBaseTool', '{"sql":"SELECT sku FROM t_product;"}'),
    ),
    toolResult(
      'c1',
      'dataBaseTool',
      JSON.stringify('| sku | name |\n|---|---|\n| SP-NX12L | Nova X12 Lite |'),
    ),
    msg('assistant', 'Now the date.', toolCall('c2', 'dateTool', '{}')),
    toolResult('c2', 'dateTool', '{"date":"2026-11-02"}'),
    msg(
      'assistant',
      'Now the restock rule.',
      toolCall('c3', 'knowledgeSearch', '{"query":"restock time"}'),
    ),
    toolResult('c3', 'knowledgeSearch', 'not json at all'),
    msg('assistant', 'One phone is out of stock: **Nova X12 Lite**.'),
  ]
}

function backend(extra: Record<string, (call: ApiCall) => unknown> = {}) {
  let sessions = [
    session('s1', 'Out-of-stock products', 'a1', '2026-11-01T23:00:00'),
    session('s2', 'Earbud returns', 'a2', '2026-10-30T03:00:00'),
    session('s3', null, null, '2026-10-28T03:00:00'),
  ]
  const api = fakeApi({
    'GET /agents': [storeAnalyst, supportDesk],
    'GET /knowledge-bases': [],
    'GET /chat-sessions': () => sessions,
    'GET /chat-messages/session/s1': history,
    'GET /chat-messages/session/s3': [],
    'GET /chat-messages/session/s9': [],
    'POST /chat-sessions': ({ body }) => {
      const created = { ...session('s9', null, null, '2026-11-02T04:00:00'), ...(body as object) }
      sessions = [created, ...sessions]
      return created
    },
    'POST /chat-messages': ({ body }) => ({ ...msg('user', null), ...(body as object) }),
    'PATCH /chat-sessions/s2': ({ body }) => {
      const updated = { ...sessions[1], ...(body as object) }
      sessions = sessions.map((s) => (s.id === 's2' ? updated : s))
      return updated
    },
    'DELETE /chat-sessions/s1': () => {
      sessions = sessions.filter((s) => s.id !== 's1')
      return null
    },
    ...extra,
  })
  return api
}

function posts(api: { calls: ApiCall[] }) {
  return api.calls.filter((c) => c.method === 'POST').map((c) => [c.path, c.body])
}

describe('a new chat', () => {
  it('creates the chat, then the message, exactly once, then opens it', async () => {
    const message = deferred<void>()
    const api = backend({
      'POST /chat-messages': async ({ body }) => {
        await message.promise
        return { ...msg('user', null), ...(body as object) }
      },
    })
    renderApp('/chat')

    expect(
      await screen.findByRole('heading', {
        level: 1,
        name: 'What should Store analyst look into?',
      }),
    ).toBeInTheDocument()
    const box = screen.getByRole('textbox', { name: 'Message' })
    await userEvent.type(box, 'Which phones are out of stock?{Enter}')
    await userEvent.type(box, '{Enter}')
    await userEvent.click(screen.getByRole('button', { name: /Send/ }))

    message.resolve()
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Which phones are out of stock?' }),
    ).toBeInTheDocument()
    expect(posts(api)).toEqual([
      ['/chat-sessions', { agentId: 'a1', title: 'Which phones are out of stock?' }],
      [
        '/chat-messages',
        {
          sessionId: 's9',
          requestId: expect.any(String),
          content: 'Which phones are out of stock?',
        },
      ],
    ])
    // The new chat becoming its session is not a move to another page (ADR 061).
    expect(document.querySelector('[data-entering]')).toBeNull()
  })

  it('marks the chosen agent with a check', async () => {
    backend()
    renderApp('/chat')

    await userEvent.click(await screen.findByRole('combobox', { name: 'Agent' }))
    const selected = document.querySelector('.ant-select-item-option-selected')
    expect(selected).toHaveTextContent('Store analyst')
    expect(selected?.querySelector('.anticon-check')).not.toBeNull()
  })

  it("groups the agents by mode, in the backend's order, leaving out empty modes (ADR 106)", async () => {
    fakeApi({
      'GET /agents': [
        { ...storeAnalyst, ragMode: 'AGENTIC' },
        { ...supportDesk, ragMode: 'NAIVE' },
      ],
      'GET /rag-modes': RAG_MODES,
      'GET /knowledge-bases': [],
      'GET /chat-sessions': [],
    })
    renderApp('/chat/new')

    await userEvent.click(await screen.findByRole('combobox', { name: 'Agent' }))
    await screen.findByRole('option', { name: 'Support desk' })
    const groups = Array.from(document.querySelectorAll('.ant-select-item-group')).map(
      (g) => g.textContent,
    )
    expect(groups).toEqual(['Naive', 'Agentic'])
  })

  it('starts with the agent named in the address, and can change it', async () => {
    const api = backend()
    renderApp('/chat?agent=a2')

    expect(
      await screen.findByRole('heading', { name: 'What should Support desk look into?' }),
    ).toBeInTheDocument()
    await userEvent.click(screen.getByRole('combobox', { name: 'Agent' }))
    await userEvent.click(await screen.findByRole('option', { name: 'Store analyst' }))
    expect(
      screen.getByRole('heading', { name: 'What should Store analyst look into?' }),
    ).toBeInTheDocument()

    await userEvent.type(screen.getByRole('textbox', { name: 'Message' }), 'Hi{Enter}')
    await waitFor(() =>
      expect(posts(api)[0]).toEqual(['/chat-sessions', { agentId: 'a1', title: 'Hi' }]),
    )
  })

  it.each([
    ['keeps the agent of the open chat', 'a2', 'Support desk'],
    ['falls back to the first agent when the open chat has none', null, 'Store analyst'],
  ])('New chat %s', async (_, agentId, name) => {
    backend({
      'GET /chat-sessions': () => [session('s9', 'Refunds', agentId, '2026-11-02T03:00:00')],
      'GET /chat-messages/session/s9': () => [],
    })
    renderApp('/chat/s9')

    await userEvent.click(await screen.findByRole('button', { name: 'New chat' }))

    expect(
      await screen.findByRole('heading', { name: `What should ${name} look into?` }),
    ).toBeInTheDocument()
    // `/chat/new`, so a narrow screen shows the new chat, not the list (ADR 063)
    expect(screen.getByRole('main')).not.toHaveClass('hidden')
  })

  it('leads an open chat back to the list of chats, from a header that stays on a narrow screen', async () => {
    backend()
    renderApp('/chat/s1')

    await screen.findByRole('heading', { level: 1, name: 'Out-of-stock products' })
    const back = screen.getByRole('link', { name: 'Back to chats' })
    expect(back).toHaveAttribute('href', '/chat')
    // A chat opens at its end: the header must not scroll away with the messages (Phase 14 check).
    expect(back.closest('header')).toHaveClass('sticky', 'top-0', 'wide:static')
  })

  it('keeps the text and reuses the new chat when the message fails', async () => {
    let fail = true
    const api = backend({
      'POST /chat-messages': ({ body }) => {
        if (fail) throw { code: 500, message: 'Internal server error' }
        return { ...msg('user', null), ...(body as object) }
      },
    })
    renderApp('/chat')

    const box = await screen.findByRole('textbox', { name: 'Message' })
    await userEvent.type(box, 'Hello{Enter}')
    // what failed and what to do, not the server's own "Internal server error"
    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent("Couldn't send your message.")
    expect(alert).toHaveTextContent('The server ran into a problem. Try again')
    expect(alert).not.toHaveTextContent('Internal server error')
    expect(box).toHaveValue('Hello')

    fail = false
    await userEvent.type(box, '{Enter}')
    expect(await screen.findByRole('heading', { level: 1, name: 'Hello' })).toBeInTheDocument()
    expect(posts(api).map(([p]) => p)).toEqual([
      '/chat-sessions',
      '/chat-messages',
      '/chat-messages',
    ])
    // The same first message sent again keeps its request id, so it is saved once (ADR 102).
    const [first, again] = posts(api)
      .filter(([p]) => p === '/chat-messages')
      .map(([, body]) => (body as { requestId: string }).requestId)
    expect(again).toBe(first)
  })

  it('sends edited text of a failed first message with a new request id', async () => {
    let fail = true
    const api = backend({
      'POST /chat-messages': ({ body }) => {
        if (fail) throw { code: 500, message: 'Internal server error' }
        return { ...msg('user', null), ...(body as object) }
      },
    })
    renderApp('/chat')

    const box = await screen.findByRole('textbox', { name: 'Message' })
    await userEvent.type(box, 'Hello{Enter}')
    await screen.findByRole('alert')
    fail = false
    await userEvent.type(box, ' there{Enter}')
    // The chat keeps the title its first text gave it.
    expect(await screen.findByRole('heading', { level: 1, name: 'Hello' })).toBeInTheDocument()
    const [first, edited] = posts(api)
      .filter(([p]) => p === '/chat-messages')
      .map(([, body]) => (body as { requestId: string }).requestId)
    // Another text is another message: the id of "Hello", which the backend may have saved, would be refused.
    expect(edited).not.toBe(first)
  })

  it('opens the agent form right here when there is no agent yet', async () => {
    fakeApi({ 'GET /agents': [], 'GET /knowledge-bases': [], 'GET /chat-sessions': [] })
    renderApp('/chat')
    await userEvent.click(await screen.findByRole('button', { name: 'Create an agent' }))
    expect(await screen.findByRole('dialog', { name: 'New agent' })).toBeInTheDocument()
    expect(screen.queryByRole('textbox', { name: 'Message' })).toBeNull()
  })

  it('tells an outage from having no agents, and tries again', async () => {
    let fail = true
    fakeApi({
      'GET /agents': () => {
        if (fail) throw { code: 503, message: 'The service is not answering. Try again shortly.' }
        return [storeAnalyst]
      },
      'GET /knowledge-bases': [],
      'GET /chat-sessions': [],
    })
    renderApp('/chat')

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent("Couldn't load agents.")
    expect(screen.queryByText(/there is none yet/)).toBeNull()
    expect(screen.queryByRole('button', { name: 'Create an agent' })).toBeNull()

    fail = false
    await userEvent.click(within(alert).getByRole('button', { name: 'Try again' }))
    expect(
      await screen.findByRole('heading', { name: 'What should Store analyst look into?' }),
    ).toBeInTheDocument()
  })

  it('explains Think and Execute under the question of a new chat', async () => {
    backend()
    renderApp('/chat/new')

    const question = await screen.findByRole('heading', { name: /look into\?$/ })
    expect(question.nextElementSibling).toHaveTextContent(
      'Each reply shows its work: Think is the agent deciding what to do, Execute is a tool it runs.',
    )
  })

  it('sends nothing blank, and Shift+Enter starts a new line', async () => {
    const api = backend()
    renderApp('/chat')

    const box = await screen.findByRole('textbox', { name: 'Message' })
    await userEvent.type(box, '   {Enter}')
    expect(posts(api)).toEqual([])
    await userEvent.clear(box)
    await userEvent.type(box, 'one{Shift>}{Enter}{/Shift}two')
    expect(box).toHaveValue('one\ntwo')
    expect(posts(api)).toEqual([])
  })
})

describe('a chat', () => {
  it('shows the question on a band, and the answer under one line that folds the steps', async () => {
    backend()
    renderApp('/chat/s1')

    const heading = await screen.findByRole('heading', { level: 1, name: 'Out-of-stock products' })
    expect(heading.nextElementSibling).toHaveTextContent(/^Store analyst on deepseek-flash$/)
    const question = await screen.findByText(
      'Which phones are out of stock, and when do they come back?',
    )
    expect(question.previousElementSibling).toHaveTextContent('>')

    // Six rows (three Think, three Execute), from the question at :01 to the answer at :08.
    const run = screen.getByRole('article', { name: 'Store analyst' })
    expect(within(run).getByText('6 steps in 7.0 s')).toBeInTheDocument()
    for (const tool of ['dataBaseTool', 'dateTool', 'knowledgeSearch']) {
      expect(within(run).getByText(tool)).toBeInTheDocument()
    }
    expect(within(run).queryByRole('list', { name: 'Agent steps' })).toBeNull()
    expect(within(run).getByText('Nova X12 Lite').tagName).toBe('STRONG')

    await userEvent.click(within(run).getByRole('button', { name: 'Show steps' }))
    const steps = within(run).getByRole('list', { name: 'Agent steps' })
    expect(within(steps).getAllByText('Think')).toHaveLength(3)
    expect(within(steps).getAllByText('Execute')).toHaveLength(3)
    expect(within(steps).getByText('Step 1, 1.0 s')).toBeInTheDocument()
    expect(within(steps).getByText('Step 6, 1.0 s')).toBeInTheDocument()
    expect(
      within(steps).getByText('I will find the phones that are out of stock.'),
    ).toBeInTheDocument()

    await userEvent.click(within(run).getByRole('button', { name: 'Hide steps' }))
    expect(within(run).queryByRole('list', { name: 'Agent steps' })).toBeNull()
  })

  it('sums up each tool result in a line and opens it in place, decoded', async () => {
    backend()
    renderApp('/chat/s1')

    const run = await screen.findByRole('article', { name: 'Store analyst' })
    await userEvent.click(within(run).getByRole('button', { name: 'Show steps' }))
    const steps = within(run).getByRole('list', { name: 'Agent steps' })
    expect(within(steps).getByText('1 row')).toBeInTheDocument()
    expect(within(steps).getByText('{"date":"2026-11-02"}')).toBeInTheDocument()
    expect(within(steps).getByText('not json at all')).toBeInTheDocument()
    expect(within(steps).queryByRole('table')).toBeNull()

    await userEvent.click(within(steps).getByRole('button', { name: 'Show dataBaseTool' }))
    expect(within(steps).getByText('sql: SELECT sku FROM t_product;')).toBeInTheDocument()
    expect(within(steps).getByRole('cell', { name: 'Nova X12 Lite' })).toBeInTheDocument()
    await userEvent.click(within(steps).getByRole('button', { name: 'Show dateTool' }))
    expect(within(steps).getByText(/"date": "2026-11-02"/)).toBeInTheDocument()
    await userEvent.click(within(steps).getByRole('button', { name: 'Show knowledgeSearch' }))
    expect(within(steps).getAllByText('not json at all')).toHaveLength(2)

    await userEvent.click(within(steps).getByRole('button', { name: 'Hide dataBaseTool' }))
    expect(within(steps).queryByRole('table')).toBeNull()
  })

  it('marks a refused call with a calm ring and its kind, and counts it in the folded line', async () => {
    clock = 0
    backend({
      'GET /tools': () => TOOLS,
      'GET /chat-messages/session/s1': () => [
        msg('user', 'Clear the old orders.'),
        msg('assistant', 'Deleting them.', toolCall('c1', 'databaseQuery', '{"sql":"DELETE"}')),
        msg('tool', null, {
          toolResponse: {
            id: 'c1',
            name: 'databaseQuery',
            responseData: '"Only SELECT statements are allowed."',
            failure: 'REFUSED',
          },
        }),
        msg('assistant', 'I can only read the database.'),
      ],
    })
    renderApp('/chat/s1')

    const run = await screen.findByRole('article', { name: 'Store analyst' })
    expect(within(run).getByText('1 refused')).toBeInTheDocument()
    await userEvent.click(within(run).getByRole('button', { name: 'Show steps' }))
    const steps = within(run).getByRole('list', { name: 'Agent steps' })
    const [think, execute] = within(steps).getAllByRole('listitem')
    // the answer is the run's strongest text; the thinking is quieter (critique of 2026-11-08, B)
    expect(screen.getByText('Clear the old orders.').parentElement).not.toHaveClass('border')
    expect(
      within(run).getByText('I can only read the database.').closest('.x-markdown'),
    ).toHaveClass('border-l-2', 'border-ink', 'text-answer')
    expect(within(think).getByText('Deleting them.').closest('.x-markdown')).toHaveClass(
      'text-sm',
      'text-muted',
    )
    // a rule doing its job reads as protection, in ink, not as a malfunction in red
    expect(within(execute).getByText('Refused:')).toHaveClass('text-ink')
    expect(within(run).getByText('1 refused')).toHaveClass('text-ink')
    expect(execute).toHaveTextContent('DatabaseRefused: Only SELECT statements are allowed.')
    // a shape, not only a colour: the ring takes the dot's place on the rail
    expect(execute.querySelector('.rail-mark [data-mark="refused"]')).not.toBeNull()
    expect(execute.querySelector('[data-mark="failed"]')).toBeNull()
    expect(think.querySelector('.rail-mark [data-mark]')).toBeNull()
    // the label names the call; the name the model called shows once it is opened
    await userEvent.click(within(execute).getByRole('button', { name: 'Show Database' }))
    expect(within(execute).getByText('databaseQuery')).toHaveClass('font-mono')
  })

  it('shows a truncated call as a partial result: its dot, "Truncated:", and no failure count', async () => {
    clock = 0
    backend({
      'GET /chat-messages/session/s1': () => [
        msg('user', 'Which requests failed?'),
        msg('assistant', 'Listing them.', toolCall('c1', 'list_requests', '{"accountId":"a1"}')),
        msg('tool', null, {
          toolResponse: {
            id: 'c1',
            name: 'list_requests',
            responseData: '{"asOf":"2026-03-10T12:00:00Z","records":[],"truncated":true}',
            failure: 'TRUNCATED',
          },
        }),
        msg('assistant', 'Fifty of them, at least.'),
      ],
    })
    renderApp('/chat/s1')

    const run = await screen.findByRole('article', { name: 'Store analyst' })
    expect(within(run).queryByText(/failed|refused/)).toBeNull()
    await userEvent.click(within(run).getByRole('button', { name: 'Show steps' }))
    const steps = within(run).getByRole('list', { name: 'Agent steps' })
    const execute = within(steps).getAllByRole('listitem')[1]
    expect(within(execute).getByText('Truncated:')).toHaveClass('font-semibold', 'text-ink')
    expect(execute.querySelector('.rail-mark [data-mark]')).toBeNull()
    expect(execute.querySelector('.rail-mark .rail-dot')).not.toBeNull()
  })

  it('marks any other failure with a danger cross and counts it as failed', async () => {
    clock = 0
    backend({
      'GET /chat-messages/session/s1': () => [
        msg('user', 'Mail the report.'),
        msg('assistant', 'Sending it.', toolCall('c1', 'sendEmail', '{"to":"a@b.c"}')),
        msg('tool', null, {
          toolResponse: {
            id: 'c1',
            name: 'sendEmail',
            responseData: '"Gmail did not accept the message."',
            failure: 'TOOL_ERROR',
          },
        }),
        msg('assistant', 'The email could not be sent.'),
      ],
    })
    renderApp('/chat/s1')

    const run = await screen.findByRole('article', { name: 'Store analyst' })
    expect(within(run).getByText('1 failed')).toHaveClass('text-danger')
    await userEvent.click(within(run).getByRole('button', { name: 'Show steps' }))
    const execute = within(within(run).getByRole('list', { name: 'Agent steps' })).getAllByRole(
      'listitem',
    )[1]
    expect(within(execute).getByText('Failed:')).toHaveClass('text-danger')
    expect(execute.querySelector('.rail-mark [data-mark="failed"]')).not.toBeNull()
  })

  it.each([
    ['Stopped.', 'stopped'],
    ['The agent could not finish this request: the model did not answer.', 'failed'],
  ])(
    'keeps a run that ended with %j open, its notice a quiet line after a mark',
    async (notice, mark) => {
      clock = 0
      backend({
        'GET /chat-messages/session/s1': () => [
          msg('user', 'What is the date?'),
          msg('assistant', 'Checking.', toolCall('c1', 'dateTool', '{}')),
          toolResult('c1', 'dateTool', '"2026-11-02"'),
          msg('assistant', notice),
        ],
      })
      renderApp('/chat/s1')

      const run = await screen.findByRole('article', { name: 'Store analyst' })
      expect(within(run).getByRole('list', { name: 'Agent steps' })).toBeInTheDocument()
      expect(within(run).queryByRole('button', { name: 'Show steps' })).toBeNull()
      const line = within(run).getByText(notice).closest('p')!
      expect(line).toHaveClass('text-muted')
      expect(line.querySelector(`[data-mark="${mark}"]`)).not.toBeNull()
    },
  )

  it('sends a message and moves the chat up the list', async () => {
    const api = backend({
      'POST /chat-messages': ({ body }) => ({ ...msg('user', null), ...(body as object) }),
    })
    renderApp('/chat/s1')

    await userEvent.type(
      await screen.findByRole('textbox', { name: 'Message' }),
      'Email it.{Enter}',
    )
    await waitFor(() =>
      expect(posts(api)).toEqual([
        [
          '/chat-messages',
          { sessionId: 's1', requestId: expect.any(String), content: 'Email it.' },
        ],
      ]),
    )
    await waitFor(() =>
      expect(api.calls.filter((c) => c.path === '/chat-sessions')).toHaveLength(2),
    )
    expect(screen.getByRole('textbox', { name: 'Message' })).toHaveValue('')
  })

  it("reuses a failed message's request id only while its text is unchanged", async () => {
    let fail = true
    const api = backend({
      'POST /chat-messages': ({ body }) => {
        if (fail) throw { code: 500, message: 'Internal server error' }
        return { ...msg('user', null), ...(body as object) }
      },
    })
    renderApp('/chat/s1')
    const ids = () =>
      posts(api).map(([, body]) => (body as { requestId: string; content: string }).requestId)

    const box = await screen.findByRole('textbox', { name: 'Message' })
    await userEvent.type(box, 'Email it.{Enter}')
    await screen.findByRole('alert')
    // Sent again unchanged, as after a lost answer: the same id, so the backend keeps one message.
    await userEvent.type(box, '{Enter}')
    await waitFor(() => expect(ids()).toHaveLength(2))
    expect(ids()[1]).toBe(ids()[0])
    // Edited, it is another message.
    await userEvent.type(box, ' Now.{Enter}')
    await waitFor(() => expect(ids()).toHaveLength(3))
    expect(ids()[2]).not.toBe(ids()[0])

    // Saved at last, the text is cleared; the next message gets an id of its own, even with that text.
    fail = false
    await userEvent.type(box, '{Enter}')
    await waitFor(() => expect(box).toHaveValue(''))
    expect(ids()[3]).toBe(ids()[2])
    await userEvent.type(box, 'Email it. Now.{Enter}')
    await waitFor(() => expect(ids()).toHaveLength(5))
    expect(ids()[4]).not.toBe(ids()[3])
  })

  it('sends Try again as a new message even after a typed send of its question failed', async () => {
    let fail = true
    const api = backend({
      'GET /chat-messages/session/s1': () => [
        msg('user', 'Where is my refund?'),
        msg(
          'assistant',
          'The agent could not finish this request: the backend stopped during this run.',
        ),
      ],
      'POST /chat-messages': ({ body }) => {
        if (fail) throw { code: 500, message: 'Internal server error' }
        return { ...msg('user', null), ...(body as object) }
      },
    })
    renderApp('/chat/s1')
    const ids = () => posts(api).map(([, body]) => (body as { requestId: string }).requestId)

    // A typed send of the same question fails: it may have been saved, so its id must not be Try again's.
    await userEvent.type(
      await screen.findByRole('textbox', { name: 'Message' }),
      'Where is my refund?{Enter}',
    )
    await screen.findByRole('alert')
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    await waitFor(() => expect(ids()).toHaveLength(2))
    expect(ids()[1]).not.toBe(ids()[0])

    // Try again failed too: clicked again, it is the same send, so it keeps its own id.
    fail = false
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    await waitFor(() => expect(ids()).toHaveLength(3))
    expect(ids()[2]).toBe(ids()[1])
  })

  it('offers Try again after a restart, which sends the question with a request id of its own', async () => {
    const api = backend({
      'GET /chat-messages/session/s1': () => [
        msg('user', 'Where is my refund?'),
        msg(
          'assistant',
          'The agent could not finish this request: the backend stopped during this run.',
        ),
      ],
    })
    renderApp('/chat/s1')

    await userEvent.click(await screen.findByRole('button', { name: 'Try again' }))
    await waitFor(() =>
      expect(posts(api)).toEqual([
        [
          '/chat-messages',
          { sessionId: 's1', requestId: expect.any(String), content: 'Where is my refund?' },
        ],
      ]),
    )
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Try again' })).toBeNull())
  })

  it('follows the chat again once a message is sent from higher up the page', async () => {
    backend({
      'POST /chat-messages': ({ body }) => ({ ...msg('user', null), ...(body as object) }),
    })
    renderApp('/chat/s1')
    // The page scrolls in `main`, not the window (ADR 063).
    const main = screen.getByRole('main')
    let top = 0
    const moves: number[] = []
    Object.defineProperty(main, 'scrollHeight', { configurable: true, get: () => 2000 })
    Object.defineProperty(main, 'clientHeight', { configurable: true, get: () => 500 })
    Object.defineProperty(main, 'scrollTop', { configurable: true, get: () => top })
    main.scrollTo = ((options: ScrollToOptions) => {
      moves.push(options.top ?? 0)
    }) as typeof main.scrollTo
    const box = await screen.findByRole('textbox', { name: 'Message' })

    top = 1500
    fireEvent.scroll(main)
    top = 900
    fireEvent.scroll(main)
    moves.length = 0

    await userEvent.type(box, 'Email it.{Enter}')
    await waitFor(() => expect(moves).toContain(2000))
  })

  it('keeps the message box on screen while the page scrolls', async () => {
    backend()
    renderApp('/chat/s1')

    const box = await screen.findByRole('textbox', { name: 'Message' })
    expect(box.closest('.sticky.bottom-0')).not.toBeNull()
  })

  it('says a chat whose agent was deleted can be read but not continued', async () => {
    backend()
    renderApp('/chat/s3')

    expect(
      await screen.findByText('Its agent was deleted. You can read this chat but not continue it.'),
    ).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 1, name: 'Untitled chat' })).toBeInTheDocument()
    expect(screen.getByRole('textbox', { name: 'Message' })).toBeDisabled()
    expect(screen.queryByText('Enter to send, Shift+Enter for a new line')).not.toBeInTheDocument()
  })

  it('shows the refusal when the agent went away meanwhile', async () => {
    backend({
      'POST /chat-messages': () => {
        throw { code: 409, message: 'Chat session has no agent' }
      },
    })
    renderApp('/chat/s1')

    const box = await screen.findByRole('textbox', { name: 'Message' })
    await userEvent.type(box, 'Hi{Enter}')
    expect(await screen.findByRole('alert')).toHaveTextContent('Chat session has no agent')
    expect(box).toHaveValue('Hi')
  })

  it('reloads the chats and agents after that refusal, so the chat shows its agent is gone', async () => {
    let agentDeleted = false
    const api = backend({
      'GET /chat-sessions': () => [
        session('s1', 'Out-of-stock products', agentDeleted ? null : 'a1', '2026-11-01T23:00:00'),
      ],
      'GET /agents': () => (agentDeleted ? [supportDesk] : [storeAnalyst, supportDesk]),
      'POST /chat-messages': () => {
        agentDeleted = true
        throw { code: 409, message: 'Chat session has no agent' }
      },
    })
    renderApp('/chat/s1')
    const box = await screen.findByRole('textbox', { name: 'Message' })
    const loads = (path: string) => api.calls.filter((c) => c.method === 'GET' && c.path === path)
    await waitFor(() => expect(loads('/agents')).toHaveLength(1))
    const sessionLoads = loads('/chat-sessions').length

    await userEvent.type(box, 'Hi{Enter}')

    expect(
      await screen.findByText('Its agent was deleted. You can read this chat but not continue it.'),
    ).toBeInTheDocument()
    expect(loads('/agents')).toHaveLength(2)
    expect(loads('/chat-sessions').length).toBeGreaterThan(sessionLoads)
    expect(box).toBeDisabled()
  })
})

describe('the chat list', () => {
  it('lists title, agent, and time, with untitled and agentless chats named', async () => {
    backend()
    renderApp('/chat')

    const list = await screen.findByRole('region', { name: 'Chats' })
    const items = await within(list).findAllByRole('listitem')
    expect(items.map((li) => li.querySelector('a')?.textContent)).toEqual([
      expect.stringMatching(/^Out-of-stock productsStore analyst, /),
      'Earbud returnsSupport desk, Oct 30',
      'Untitled chatNo agent, Oct 28',
    ])
  })

  it('filters by title or agent name from the search button', async () => {
    backend()
    renderApp('/chat')

    const list = await screen.findByRole('region', { name: 'Chats' })
    await within(list).findAllByRole('listitem')
    await userEvent.click(within(list).getByRole('button', { name: 'Search chats' }))
    const search = within(list).getByRole('textbox', { name: 'Search chats' })

    await userEvent.type(search, 'support')
    expect(within(list).getAllByRole('listitem')).toHaveLength(1)
    expect(within(list).getByRole('status')).toHaveTextContent('1 of 3 chats')

    await userEvent.clear(search)
    await userEvent.type(search, 'STOCK')
    expect(within(list).getByRole('link', { name: /Out-of-stock products/ })).toBeInTheDocument()

    await userEvent.keyboard('{Escape}')
    expect(within(list).queryByRole('textbox', { name: 'Search chats' })).toBeNull()
    expect(within(list).getAllByRole('listitem')).toHaveLength(3)
  })

  it('renames a chat in its row', async () => {
    const api = backend()
    renderApp('/chat')

    await userEvent.click(
      await screen.findByRole('button', { name: 'More actions for Earbud returns' }),
    )
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Rename' }))
    const field = screen.getByRole('textbox', { name: 'Title of Earbud returns' })
    await userEvent.clear(field)
    await userEvent.type(field, 'Returns{Enter}')

    expect(await screen.findByRole('link', { name: /^Returns/ })).toBeInTheDocument()
    expect(api.calls.filter((c) => c.method === 'PATCH')).toEqual([
      { method: 'PATCH', path: '/chat-sessions/s2', body: { title: 'Returns' } },
    ])
  })

  it('deletes the open chat after a confirmation, with Undo, and leaves it', async () => {
    const api = backend()
    renderApp('/chat/s1')

    await userEvent.click(
      await screen.findByRole('button', { name: 'More actions for Out-of-stock products' }),
    )
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Delete' }))
    const confirmation = await screen.findByRole('tooltip')
    expect(confirmation).toHaveTextContent('Its messages are deleted too.')
    await userEvent.click(within(confirmation).getByRole('button', { name: 'Delete' }))

    expect(
      await screen.findByRole('heading', { level: 1, name: /look into\?$/ }),
    ).toBeInTheDocument()
    const list = screen.getByRole('region', { name: 'Chats' })
    expect(within(list).getByRole('status')).toHaveTextContent('Out-of-stock products deleted')
    expect(within(list).queryByRole('link', { name: /Out-of-stock products/ })).toBeNull()

    await userEvent.click(within(list).getByRole('button', { name: 'Undo' }))
    expect(within(list).getByRole('link', { name: /Out-of-stock products/ })).toBeInTheDocument()
    expect(api.calls.filter((c) => c.method === 'DELETE')).toEqual([])
  })

  it('keeps focus through a row menu and its question, and the Undo bar in view', async () => {
    backend()
    renderApp('/chat')
    const more = await screen.findByRole('button', { name: 'More actions for Earbud returns' })

    // The menu takes focus when it opens, so the arrow keys move in it.
    await userEvent.click(more)
    const menu = await screen.findByRole('menu')
    await waitFor(() => expect(menu).toContainElement(document.activeElement as HTMLElement))
    await userEvent.click(within(menu).getByRole('menuitem', { name: 'Delete' }))
    const confirmation = await screen.findByRole('tooltip')
    await waitFor(() =>
      expect(within(confirmation).getByRole('button', { name: 'Cancel' })).toHaveFocus(),
    )
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(more).toHaveFocus())

    await userEvent.click(more)
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Delete' }))
    await userEvent.click(
      within(await screen.findByRole('tooltip')).getByRole('button', { name: 'Delete' }),
    )
    const list = screen.getByRole('region', { name: 'Chats' })
    // the row has gone, so focus goes to Undo, on a bar that stays at the panel's foot
    await waitFor(() => expect(within(list).getByRole('button', { name: 'Undo' })).toHaveFocus())
    expect(within(list).getByRole('status').closest('.sticky')).toHaveClass('bottom-0')

    // Undo brings the row back, and focus with it to its ⋯, as the bar folds away
    await userEvent.keyboard('{Enter}')
    await waitFor(() => expect(more).toHaveFocus())
  })

  it('puts focus back on the row menu after renaming', async () => {
    backend()
    renderApp('/chat')

    await userEvent.click(
      await screen.findByRole('button', { name: 'More actions for Earbud returns' }),
    )
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Rename' }))
    expect(screen.getByRole('textbox', { name: 'Title of Earbud returns' })).toHaveFocus()
    await userEvent.keyboard('{Escape}')

    await waitFor(() =>
      expect(screen.getByRole('button', { name: 'More actions for Earbud returns' })).toHaveFocus(),
    )
  })

  it('sends a waiting delete when the list closes', async () => {
    const api = backend()
    renderApp('/chat')

    await userEvent.click(
      await screen.findByRole('button', { name: 'More actions for Out-of-stock products' }),
    )
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Delete' }))
    await userEvent.click(
      within(await screen.findByRole('tooltip')).getByRole('button', { name: 'Delete' }),
    )
    await userEvent.click(screen.getByRole('link', { name: 'Agents' }))
    // Navigation waits for the next page's lazy code, so the list closes a moment after the click.
    await waitFor(() => expect(screen.queryByRole('region', { name: 'Chats' })).toBeNull())

    expect(api.calls.filter((c) => c.method === 'DELETE')).toEqual([
      { method: 'DELETE', path: '/chat-sessions/s1', body: undefined },
    ])
  })
})
