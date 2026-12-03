import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { RetrievalLogEntry, RetrievedChunk } from '../api/api'
import { type Route, deferred, fakeApi } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'

// A question's retrieval in the chat (ADR 074, spec web-chat): the band's line, the sections table, and
// the side panel.

const agent = {
  id: 'a1',
  name: 'Store helper',
  description: null,
  model: 'deepseek-chat',
  allowedTools: [],
  allowedKbs: ['kb1', 'kb2'],
  chatOptions: { temperature: 0.7, topP: 1, messageLength: 10 },
  systemPrompt: null,
  createdAt: '2026-11-01T03:00:00',
  updatedAt: '2026-11-01T03:00:00',
}
const knowledgeBase = (id: string, name: string) => ({
  id,
  name,
  description: null,
  createdAt: '2026-11-01T03:00:00',
  updatedAt: '2026-11-01T03:00:00',
})
const message = (
  id: string,
  role: string,
  content: string | null,
  second: number,
  metadata: object | null = null,
) => {
  const at = `2026-12-03T09:12:${String(second).padStart(2, '0')}`
  return { id, sessionId: 's1', role, content, metadata, createdAt: at, updatedAt: at }
}
// One question answered after a Think that called a tool: two rows, 4.0 s.
const history = [
  message('m1', 'user', 'How many days do I have to return an item?', 1),
  message('m2', 'assistant', 'The returns section answers this.', 3, {
    toolCalls: [{ id: 'c1', type: 'function', name: 'getDate', arguments: '{}' }],
  }),
  message('m3', 'tool', null, 4, {
    toolResponse: { id: 'c1', name: 'getDate', responseData: '"2026-12-03"', failure: null },
  }),
  message('m4', 'assistant', 'You have 30 days.', 5),
]

const section = (
  rank: number,
  title: string,
  documentName: string,
  kbName: string,
  content: string,
): RetrievedChunk => ({
  chunkId: `c${rank}`,
  documentId: `d-${documentName}`,
  kbId: kbName === 'Store policies' ? 'kb1' : 'kb2',
  title,
  content,
  documentName,
  kbName,
  rank,
  provenance: { denseRank: rank, keywordRank: null, fusedScore: null, rerankScore: null },
})
const SECTIONS = [
  section(
    1,
    'Return window',
    'returns.md',
    'Store policies',
    'Items can be returned within 30 days.',
  ),
  section(
    2,
    'Refunds to the original card',
    'returns.md',
    'Store policies',
    'Refunds go back to the card used.\n\nThey take 5 days.',
  ),
  section(3, 'Delivery times', 'shipping.md', 'Shipping guide', 'Orders arrive in 3 days.'),
]
const logged = (chunks: RetrievedChunk[], kbIds = ['kb1', 'kb2']): RetrievalLogEntry => ({
  id: 'r1',
  sessionId: 's1',
  triggerMessageId: 'm1',
  toolMessageId: null,
  kind: 'RETRIEVAL',
  mode: 'NAIVE',
  strategy: 'naive',
  toolName: null,
  query: 'How many days do I have to return an item?',
  filters: { effectiveAt: null, apiVersion: null, docTypes: [], errorCodes: [] },
  kbIds,
  chunks,
  recordIds: null,
  durationMs: 80,
  createdAt: '2026-12-03T09:12:02',
})

function backend(log: Route, knowledgeBases?: Route) {
  return fakeApi({
    'GET /agents': [agent],
    'GET /knowledge-bases': knowledgeBases ?? [
      knowledgeBase('kb1', 'Store policies'),
      knowledgeBase('kb2', 'Shipping guide'),
    ],
    'GET /chat-sessions': [
      {
        id: 's1',
        title: 'Returns',
        agentId: 'a1',
        createdAt: '2026-12-03T09:12:00',
        updatedAt: '2026-12-03T09:12:05',
      },
    ],
    'GET /chat-messages/session/s1': history,
    'GET /retrieval-log/session/s1': log,
  })
}

async function openChat() {
  renderApp('/chat/s1')
  return screen.findByText('How many days do I have to return an item?')
}

const band = (question: HTMLElement) => question.closest('.rounded-ui') as HTMLElement

describe("a question's retrieval", () => {
  // Scenario: Sections from two knowledge bases
  it('shows a line on the question band, not a step on the rail', async () => {
    backend([logged(SECTIONS)])
    const question = await openChat()

    const line = await within(band(question)).findByText(
      'With 3 sections from Store policies and Shipping guide',
    )
    expect(line.parentElement?.querySelector('svg')).not.toBeNull()
    expect(within(band(question)).getByRole('button', { name: 'Show' })).toBeInTheDocument()

    const run = screen.getByRole('article', { name: 'Store helper' })
    await userEvent.click(within(run).getByRole('button', { name: 'Show steps' }))
    const steps = within(run).getAllByRole('listitem')
    expect(steps).toHaveLength(2)
    expect(steps[0]).toHaveTextContent(/^Think/)
  })

  // Scenario: Nothing matched
  it('says nothing matched, with no Show', async () => {
    backend([logged([], ['kb1'])])
    const question = await openChat()

    expect(
      await within(band(question)).findByText('No matching sections in Store policies'),
    ).toBeInTheDocument()
    expect(within(band(question)).queryByRole('button', { name: 'Show' })).toBeNull()
  })

  // Scenario: An agent without retrieval
  it('shows only the question when it had no retrieval', async () => {
    const api = backend([])
    const question = await openChat()

    await waitFor(() =>
      expect(api.calls.some((call) => call.path === '/retrieval-log/session/s1')).toBe(true),
    )
    expect(band(question)).toHaveTextContent(/^>How many days do I have to return an item\?$/)
  })

  // Scenario: The log cannot be loaded
  it('shows the history without retrieval lines when the log fails to load', async () => {
    backend(() => {
      throw { code: 500, message: 'Internal server error' }
    })
    const question = await openChat()

    expect(await screen.findByText('You have 30 days.')).toBeInTheDocument()
    expect(band(question)).toHaveTextContent(/^>How many days do I have to return an item\?$/)
    expect(screen.queryByRole('alert')).toBeNull()
  })

  // Scenario: Opening the table
  it('opens a table of the sections without their text', async () => {
    backend([logged(SECTIONS)])
    const question = await openChat()

    await userEvent.click(await within(band(question)).findByRole('button', { name: 'Show' }))

    const table = within(band(question)).getByRole('list', { name: 'Retrieved sections' })
    const rows = within(table).getAllByRole('button')
    expect(rows.map((row) => row.getAttribute('aria-label'))).toEqual([
      'Return window',
      'Refunds to the original card',
      'Delivery times',
    ])
    expect(rows[0]).toHaveTextContent('returns.md · Store policies')
    expect(rows[2]).toHaveTextContent('shipping.md · Shipping guide')
    expect(rows.map((row) => row.textContent?.slice(-2))).toEqual(['#1', '#2', '#3'])
    expect(table).not.toHaveTextContent('Items can be returned')
    expect(within(band(question)).getByRole('button', { name: 'Hide' })).toBeInTheDocument()
    // The headers are not read out, so each row says what its last column is.
    expect(rows[1]).toHaveAccessibleDescription('returns.md · Store policies, dense #2')
  })

  it('waits for the knowledge-base list before naming the ones searched', async () => {
    const list = deferred<object[]>()
    backend([logged([], ['kb1'])], () => list.promise)
    const question = await openChat()
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(band(question)).not.toHaveTextContent('Unknown knowledge base')
    expect(band(question)).not.toHaveTextContent('No matching sections')

    list.resolve([knowledgeBase('kb1', 'Store policies')])

    expect(
      await within(band(question)).findByText('No matching sections in Store policies'),
    ).toBeInTheDocument()
  })

  // Scenario: Reading a section
  it('opens a section in the side panel, and closes it from its row', async () => {
    backend([logged(SECTIONS)])
    const question = await openChat()
    await userEvent.click(await within(band(question)).findByRole('button', { name: 'Show' }))

    const row = screen.getByRole('button', { name: 'Refunds to the original card' })
    await userEvent.click(row)

    const panel = await screen.findByRole('dialog', { name: 'Refunds to the original card' })
    expect(within(panel).getByText('Section 2 of 3')).toBeInTheDocument()
    expect(
      within(panel).getByRole('heading', { name: 'Refunds to the original card' }),
    ).toBeInTheDocument()
    expect(within(panel).getByText(/^returns\.md · Store policies/)).toHaveTextContent(
      'returns.md · Store policies · dense #2',
    )
    const text = within(panel).getByText(/^Refunds go back to the card used\./)
    expect(text).toHaveTextContent('Refunds go back to the card used. They take 5 days.')
    expect(text.className).toContain('whitespace-pre-wrap')
    expect(row).toHaveAttribute('aria-pressed', 'true')

    await userEvent.click(row)
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
  })

  it('shows another section when another row is clicked', async () => {
    backend([logged(SECTIONS)])
    const question = await openChat()
    await userEvent.click(await within(band(question)).findByRole('button', { name: 'Show' }))
    await userEvent.click(screen.getByRole('button', { name: 'Return window' }))
    expect(await screen.findByText('Section 1 of 3')).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Delivery times' }))

    const panel = screen.getByRole('dialog', { name: 'Delivery times' })
    expect(within(panel).getByText('Section 3 of 3')).toBeInTheDocument()
    expect(within(panel).getByText('Orders arrive in 3 days.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Return window' })).toHaveAttribute(
      'aria-pressed',
      'false',
    )
    expect(screen.getByRole('button', { name: 'Delivery times' })).toHaveAttribute(
      'aria-pressed',
      'true',
    )
  })

  // Scenario: Moving to the next section
  it('moves to the next section from the last back to the first, and the reverse', async () => {
    backend([logged(SECTIONS)])
    const question = await openChat()
    await userEvent.click(await within(band(question)).findByRole('button', { name: 'Show' }))
    await userEvent.click(screen.getByRole('button', { name: 'Delivery times' }))
    const panel = await screen.findByRole('dialog')

    await userEvent.click(within(panel).getByRole('button', { name: 'Next' }))
    expect(within(panel).getByText('Section 1 of 3')).toBeInTheDocument()
    expect(within(panel).getByRole('heading', { name: 'Return window' })).toBeInTheDocument()

    await userEvent.click(within(panel).getByRole('button', { name: 'Previous' }))
    expect(within(panel).getByText('Section 3 of 3')).toBeInTheDocument()
  })

  // Scenario: Closing with Escape
  it('closes with Escape and puts focus on the row of the section it showed', async () => {
    backend([logged(SECTIONS)])
    const question = await openChat()
    await userEvent.click(await within(band(question)).findByRole('button', { name: 'Show' }))
    await userEvent.click(screen.getByRole('button', { name: 'Return window' }))
    const panel = await screen.findByRole('dialog')
    await userEvent.click(within(panel).getByRole('button', { name: 'Next' }))

    await userEvent.keyboard('{Escape}')

    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    await waitFor(() =>
      expect(screen.getByRole('button', { name: 'Refunds to the original card' })).toHaveFocus(),
    )
  })

  it('closes with Close and puts focus back on the row', async () => {
    backend([logged(SECTIONS)])
    const question = await openChat()
    await userEvent.click(await within(band(question)).findByRole('button', { name: 'Show' }))
    await userEvent.click(screen.getByRole('button', { name: 'Delivery times' }))

    await userEvent.click(
      within(await screen.findByRole('dialog')).getByRole('button', { name: 'Close' }),
    )

    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    await waitFor(() =>
      expect(screen.getByRole('button', { name: 'Delivery times' })).toHaveFocus(),
    )
  })
})

describe('the folded line', () => {
  // Scenario: The folded line after a retrieval
  it('starts with the count of sections the question went with', async () => {
    backend([logged(SECTIONS)])
    await openChat()

    const run = screen.getByRole('article', { name: 'Store helper' })
    expect(await within(run).findByText('3 sections · 2 steps in 4.0 s')).toBeInTheDocument()
  })

  // Scenario: The folded line (unchanged without a retrieval)
  it('is only the steps without a retrieval, or when nothing matched', async () => {
    backend([logged([], ['kb1'])])
    await openChat()

    expect(await screen.findByText('No matching sections in Store policies')).toBeInTheDocument()
    const run = screen.getByRole('article', { name: 'Store helper' })
    expect(within(run).getByText('2 steps in 4.0 s')).toBeInTheDocument()
  })
})
