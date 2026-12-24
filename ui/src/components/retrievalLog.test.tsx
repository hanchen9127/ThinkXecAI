import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { RetrievedChunk } from '../api/api'
import { type Route, deferred, fakeApi } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { retrievalLogEntry, retrievedChunk } from '../test/retrievalLog'

// A question's retrieval in the chat (ADR 074, spec web-chat): the band's line, the sections table, and
// the side panel.

const agent = {
  id: 'a1',
  name: 'Store helper',
  description: null,
  model: 'deepseek-flash',
  allowedTools: [],
  allowedToolPacks: [],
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
  return { id, sessionId: 's1', seq: second, role, content, metadata, createdAt: at, updatedAt: at }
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
) =>
  retrievedChunk(rank, {
    documentId: `d-${documentName}`,
    kbId: kbName === 'Store policies' ? 'kb1' : 'kb2',
    title,
    content,
    documentName,
    kbName,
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
const logged = (chunks: RetrievedChunk[], kbIds = ['kb1', 'kb2']) =>
  retrievalLogEntry({ query: 'How many days do I have to return an item?', kbIds, chunks })

function backend(log: Route, knowledgeBases?: Route, messages: Route = history) {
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
    'GET /chat-messages/session/s1': messages,
    'GET /retrieval-log/session/s1': log,
  })
}

async function openChat() {
  renderApp('/chat/s1')
  return screen.findByText('How many days do I have to return an item?')
}

// The band is the question's rounded container; it has no role or name of its own.
function band(question: HTMLElement): HTMLElement {
  const found = question.closest<HTMLElement>('.rounded-ui')
  if (!found) throw new Error('The question has no band')
  return found
}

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
    // The visible Dense cell, not the row's screen-reader text (", dense #1"), which getByText does not match.
    rows.forEach((row, i) => expect(within(row).getByText(`#${i + 1}`)).toBeVisible())
    expect(table).not.toHaveTextContent('Items can be returned')
    expect(within(band(question)).getByRole('button', { name: 'Hide' })).toBeInTheDocument()
    // The headers are not read out, so each row names its values.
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
    expect(within(panel).getByText('returns.md · Store policies')).toBeInTheDocument()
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

// A Hybrid retrieval: found by both searches, by keyword search only, and by dense search only.
const provenance = (
  denseRank: number | null,
  keywordRank: number | null,
  fusedScore: number | null,
  rerankScore: number | null,
) => ({ provenance: { denseRank, keywordRank, fusedScore, rerankScore } })
const HYBRID = [
  retrievedChunk(1, { title: 'Both', ...provenance(2, 1, 0.03252, 0.912) }),
  retrievedChunk(2, { title: 'Keyword only', ...provenance(null, 3, 0.01587, 0.003) }),
  retrievedChunk(3, { title: 'Dense only', ...provenance(1, null, 0.01639, 0) }),
]
const NOT_RERANKED = HYBRID.map((chunk) => ({
  ...chunk,
  provenance: chunk.provenance && { ...chunk.provenance, rerankScore: null },
}))

/** Opens the table; returns its header cells and each row's stage cells, as text. */
async function openTable(chunks: RetrievedChunk[]) {
  backend([logged(chunks)])
  const question = await openChat()
  await userEvent.click(await within(band(question)).findByRole('button', { name: 'Show' }))
  const list = screen.getByRole('list', { name: 'Retrieved sections' })
  const texts = (cells: ArrayLike<Element>) => Array.from(cells).map((cell) => cell.textContent)
  const header = list.previousElementSibling
  if (!header) throw new Error('The table has no header')
  return {
    columns: texts(header.children),
    // After the rank and the title.
    values: within(list)
      .getAllByRole('button')
      .map((row) => texts(row.children).slice(2)),
  }
}

/** Opens a section's panel; returns its path's boxes as "Dense #2", and the panel. */
async function openSection(chunks: RetrievedChunk[], title: string) {
  await openTable(chunks)
  await userEvent.click(screen.getByRole('button', { name: title }))
  const panel = await screen.findByRole('dialog', { name: title })
  const path = within(panel).getByRole('group', { name: 'How this section was found' })
  const names = within(path).getAllByText(/^(Dense|Keyword|Fused|Re-rank|Final)$/)
  return {
    panel,
    path: names.map((name) => `${name.textContent} ${name.nextElementSibling?.textContent}`),
  }
}

describe('how a section was found', () => {
  // Scenarios: A Hybrid retrieval; A section only one search found
  it('shows a column per stage of a Hybrid retrieval, empty where a search missed', async () => {
    const { columns, values } = await openTable(HYBRID)

    expect(columns).toEqual(['#', 'Section', 'Dense', 'Keyword', 'Re-rank'])
    expect(values).toEqual([
      ['#2', '#1', '0.91'],
      ['', '#3', '<0.01'],
      ['#1', '', '0.00'],
    ])
    expect(screen.getByRole('button', { name: 'Both' })).toHaveAccessibleDescription(
      'returns.md · Store policies, dense #2, keyword #1, re-rank 0.91',
    )
    expect(screen.getByRole('button', { name: 'Keyword only' })).toHaveAccessibleDescription(
      'returns.md · Store policies, keyword #3, re-rank <0.01',
    )
  })

  it('shows "<0.01" only for a positive score below it', async () => {
    const scores = [0.01, 0.0099, 0.007]
    const { values } = await openTable(
      scores.map((score, i) => retrievedChunk(i + 1, provenance(i + 1, i + 1, 0.03, score))),
    )

    expect(values.map((row) => row[2])).toEqual(['0.01', '<0.01', '<0.01'])
  })

  // Scenario: Hybrid without re-ranking
  it('has no Re-rank column or box when re-ranking was off', async () => {
    const { path } = await openSection(NOT_RERANKED, 'Both')

    expect(path).toEqual(['Dense #2', 'Keyword #1', 'Fused 0.0325', 'Final 1'])
    const list = screen.getByRole('list', { name: 'Retrieved sections' })
    expect(list.previousElementSibling).toHaveTextContent(/^#SectionDenseKeyword$/)
  })

  // Scenario: A Naive retrieval
  it('has only the Dense column for a Naive retrieval', async () => {
    const { columns, values } = await openTable(SECTIONS)

    expect(columns).toEqual(['#', 'Section', 'Dense'])
    expect(values).toEqual([['#1'], ['#2'], ['#3']])
  })

  // Scenario: The path of a Hybrid section
  it('shows every stage to the final rank', async () => {
    const { panel, path } = await openSection(HYBRID, 'Both')

    // The arrows say nothing that the boxes' order does not.
    const arrows = panel.querySelectorAll('svg')
    expect(arrows).toHaveLength(3)
    arrows.forEach((arrow) => expect(arrow).toHaveAttribute('aria-hidden', 'true'))
    expect(path).toEqual(['Dense #2', 'Keyword #1', 'Fused 0.0325', 'Re-rank 0.91', 'Final 1'])
  })

  // Scenario: The path of a section one search missed
  it('says which search did not find the section', async () => {
    const { panel, path } = await openSection(HYBRID, 'Keyword only')

    expect(path).toEqual([
      'Dense not found',
      'Keyword #3',
      'Fused 0.0159',
      'Re-rank <0.01',
      'Final 2',
    ])
    await userEvent.click(within(panel).getByRole('button', { name: 'Next' }))
    expect(within(panel).getByText('Keyword').nextElementSibling).toHaveTextContent('not found')
  })

  // Scenario: The path of a Naive section
  it('goes from Dense to Final for a Naive section', async () => {
    const { path } = await openSection(SECTIONS, 'Delivery times')

    expect(path).toEqual(['Dense #3', 'Final 3'])
  })
})

describe("a section's document metadata", () => {
  const fieldsOf = (panel: HTMLElement) =>
    within(panel)
      .queryAllByRole('term')
      .map((term) => `${term.textContent}: ${term.nextElementSibling?.textContent}`)

  // Scenario: A section with metadata
  it('lists the fields that have a value', async () => {
    const { panel } = await openSection(
      [
        retrievedChunk(1, {
          metadata: {
            docType: 'policy',
            effectiveFrom: '2026-03-01',
            effectiveTo: null,
            apiVersions: ['v1', 'v2'],
            errorCodes: [],
          },
        }),
        retrievedChunk(2, {
          metadata: {
            docType: null,
            effectiveFrom: null,
            effectiveTo: '2026-06-30',
            apiVersions: ['all_supported'],
            errorCodes: ['E1', 'E2'],
          },
        }),
      ],
      'Section 1',
    )

    expect(fieldsOf(panel)).toEqual([
      'Document type: policy',
      'Effective from: 2026-03-01',
      'API versions: v1, v2',
    ])
    await userEvent.click(within(panel).getByRole('button', { name: 'Next' }))
    expect(fieldsOf(panel)).toEqual([
      'Effective to: 2026-06-30',
      'API versions: All supported',
      'Error codes: E1, E2',
    ])
  })

  // Scenario: A section without metadata
  it('has no list without metadata', async () => {
    const { panel } = await openSection(SECTIONS, 'Return window')

    expect(panel.querySelector('dl')).toBeNull()
  })

  it('has no list when every field is empty', async () => {
    const { panel } = await openSection(
      [
        retrievedChunk(1, {
          metadata: {
            docType: '',
            effectiveFrom: null,
            effectiveTo: null,
            apiVersions: [],
            errorCodes: [],
          },
        }),
      ],
      'Section 1',
    )

    expect(panel.querySelector('dl')).toBeNull()
  })

  // jsdom has no layout: this pins that the list and the text share the one scroll area.
  it('scrolls with the text, from the top for each section', async () => {
    const metadata = {
      docType: 'error_reference',
      effectiveFrom: null,
      effectiveTo: null,
      apiVersions: [],
      errorCodes: ['E1'],
    }
    const { panel } = await openSection(
      [retrievedChunk(1, { metadata }), retrievedChunk(2, { metadata })],
      'Section 1',
    )
    const scroller = () => panel.querySelectorAll('.overflow-y-auto')
    expect(scroller()).toHaveLength(1)
    const first = scroller()[0]
    expect(first).toContainElement(panel.querySelector('dl'))
    expect(first).toContainElement(within(panel).getByText('Text'))

    await userEvent.click(within(panel).getByRole('button', { name: 'Next' }))
    expect(scroller()[0]).not.toBe(first)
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

describe('an Agentic question (ADR 095)', () => {
  const call = (id: string, name: string, args: object) => ({
    id,
    type: 'function',
    name,
    arguments: JSON.stringify(args),
  })
  const step = (id: string, second: number, toolCall: ReturnType<typeof call>) =>
    message(id, 'assistant', '', second, { toolCalls: [toolCall] })
  const answered = (
    id: string,
    second: number,
    toolCall: ReturnType<typeof call>,
    failure: string | null,
    data = '{}',
  ) =>
    message(id, 'tool', null, second, {
      toolResponse: { id: toolCall.id, name: toolCall.name, responseData: data, failure },
    })
  const search = call('c1', 'knowledgeSearch', { query: 'return window' })
  const read = call('c2', 'readDocument', { documentId: 'd1' })
  const list = call('c3', 'listDocuments', {})
  const longRead = call('c4', 'readDocument', { documentId: 'd2' })
  const agentic = [
    message('m1', 'user', 'How many days do I have to return an item?', 1),
    step('m2', 2, search),
    answered('m3', 3, search, null),
    step('m4', 4, read),
    answered('m5', 5, read, null),
    step('m6', 6, list),
    answered('m7', 7, list, null, '[{"documentId":"d1"},{"documentId":"d2"}]'),
    step('m8', 8, longRead),
    answered('m9', 9, longRead, 'TRUNCATED'),
    message('m10', 'assistant', 'You have 30 days.', 10),
  ]
  const unranked = (count: number, documentName: string) =>
    Array.from({ length: count }, (_, i) =>
      retrievedChunk(i + 1, {
        chunkId: `${documentName}-${i + 1}`,
        documentName,
        provenance: null,
      }),
    )
  const rows = [
    retrievalLogEntry({
      id: 'r1',
      kind: 'KNOWLEDGE_TOOL',
      mode: 'AGENTIC',
      strategy: 'hybrid',
      toolName: 'knowledgeSearch',
      toolMessageId: 'm3',
      chunks: Array.from({ length: 10 }, (_, i) => retrievedChunk(i + 1)),
    }),
    retrievalLogEntry({
      id: 'r2',
      kind: 'KNOWLEDGE_TOOL',
      mode: 'AGENTIC',
      strategy: null,
      toolName: 'readDocument',
      toolMessageId: 'm5',
      chunks: unranked(14, 'returns.md'),
    }),
    retrievalLogEntry({
      id: 'r3',
      kind: 'KNOWLEDGE_TOOL',
      mode: 'AGENTIC',
      strategy: null,
      toolName: 'readDocument',
      toolMessageId: 'm9',
      chunks: unranked(30, 'manual.md'),
    }),
  ]

  async function openAgentic() {
    backend(rows, undefined, agentic)
    await openChat()
    const run = screen.getByRole('article', { name: 'Store helper' })
    await userEvent.click(await within(run).findByRole('button', { name: 'Show steps' }))
    return run
  }

  function callOf(run: HTMLElement, number: number) {
    const item = within(run)
      .getByText(new RegExp(`^Step ${number}(,|$)`))
      .closest('li')
    if (!item) throw new Error(`No step ${number}`)
    return item
  }

  // Scenario: An Agentic question
  it('shows no retrieval line, and the folded line has no section count', async () => {
    backend(rows, undefined, agentic)
    const question = await openChat()

    const run = screen.getByRole('article', { name: 'Store helper' })
    expect(await within(run).findByText('4 steps in 9.0 s')).toBeInTheDocument()
    expect(within(band(question)).queryByText(/sections/)).toBeNull()
  })

  // Scenarios: A search's summary; A search in the trace
  it("counts a search's sections and opens them with a column per stage that ran", async () => {
    const run = await openAgentic()

    const searched = callOf(run, 1)
    expect(within(searched).getByText('10 sections')).toBeInTheDocument()
    await userEvent.click(within(searched).getByRole('button', { name: 'Show knowledgeSearch' }))
    const table = within(searched).getByRole('list', { name: 'Retrieved sections' })
    expect(within(table).getAllByRole('listitem')).toHaveLength(10)
    expect(within(searched).getByText('Dense')).toBeInTheDocument()
    expect(within(searched).queryByText('Keyword')).toBeNull()
  })

  // Scenario: A document read in the trace
  it('opens a read in document order, without stage columns, and a section in the side panel', async () => {
    const run = await openAgentic()

    const readStep = callOf(run, 2)
    expect(within(readStep).getByText('14 sections')).toBeInTheDocument()
    await userEvent.click(within(readStep).getByRole('button', { name: 'Show readDocument' }))
    const table = within(readStep).getByRole('list', { name: 'Retrieved sections' })
    expect(
      within(table)
        .getAllByRole('button')
        .map((row) => row.getAttribute('aria-label')),
    ).toEqual(Array.from({ length: 14 }, (_, i) => `Section ${i + 1}`))
    expect(within(readStep).getByText('Order')).toBeInTheDocument()
    expect(within(readStep).queryByText('Dense')).toBeNull()
    await userEvent.click(within(table).getByRole('button', { name: 'Section 3' }))
    expect(await screen.findByText('Section 3 of 14')).toBeInTheDocument()
  })

  // Scenario: A cut document's summary
  it('says a document cut at the cap was truncated, with its count', async () => {
    const run = await openAgentic()

    expect(callOf(run, 4)).toHaveTextContent('Truncated: 30 sections')
  })

  it('summarises a data-tool call as any tool call, though it has a row', async () => {
    const lookup = call('c1', 'get_payment', { paymentId: 'p1' })
    backend(
      [
        retrievalLogEntry({
          kind: 'DATA_TOOL',
          mode: 'AGENTIC',
          strategy: null,
          toolName: 'get_payment',
          toolMessageId: 'm3',
          recordIds: ['sql:payment:p1'],
        }),
      ],
      undefined,
      [
        message('m1', 'user', 'How many days do I have to return an item?', 1),
        step('m2', 2, lookup),
        answered('m3', 3, lookup, null, '[{"paymentId":"p1"}]'),
        message('m4', 'assistant', 'You have 30 days.', 4),
      ],
    )
    await openChat()
    const run = screen.getByRole('article', { name: 'Store helper' })
    await userEvent.click(await within(run).findByRole('button', { name: 'Show steps' }))

    expect(within(callOf(run, 1)).getByText('1 item')).toBeInTheDocument()
    expect(within(run).queryByText(/sections/)).toBeNull()
  })

  it('summarises a call without a row, such as a document list, as any tool call', async () => {
    const run = await openAgentic()

    expect(within(callOf(run, 3)).getByText('2 items')).toBeInTheDocument()
  })
})
