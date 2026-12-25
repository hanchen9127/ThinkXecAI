import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { EvalCaseResult, EvalRun, EvalRunReport } from '../api/api'
import { completedRun, fixtureCases, fixtureDataset } from '../test/evaluation'
import { type Route, fakeApi } from '../test/fakeApi'
import { FakeEventSource } from '../test/fakeEventSource'
import { RAG_MODES } from '../test/ragModes'
import { renderApp } from '../test/renderApp'

const agent = (id: string, name: string, ragMode: string, more: object = {}) => ({
  id,
  name,
  description: null,
  model: 'deepseek-flash',
  ragMode,
  allowedTools: [],
  allowedToolPacks: [],
  allowedKbs: ['k1'],
  chatOptions: { temperature: 0.7, topP: 1, messageLength: 10 },
  systemPrompt: null,
  createdAt: '2026-11-01T03:00:00',
  updatedAt: '2026-11-01T03:00:00',
  ...more,
})
const support = agent('a1', 'Support agent', 'AGENTIC', { allowedToolPacks: ['orders'] })
const second = agent('a2', 'Second agent', 'AGENTIC', { model: 'qwen3.8-flash', allowedKbs: [] })
const plain = agent('a3', 'Plain agent', 'HYBRID')

const agenticRun: EvalRun = {
  ...completedRun,
  kind: 'AGENT',
  agent: {
    id: 'a1',
    name: 'Support agent',
    ragMode: 'AGENTIC',
    model: 'deepseek-flash',
    toolPacks: ['orders'],
    maxModelCalls: 12,
    maxToolCalls: 20,
  },
  strategies: ['agentic'],
  strategySettings: { agentic: { candidates: 50 } },
  casesTotal: 3,
  casesDone: 3,
}

type Figures = NonNullable<EvalRunReport['agentic']>['overall']
const outcomes = (answered: number, asked: number): Figures['outcomes'] => [
  { outcome: 'ANSWERED', cases: answered },
  { outcome: 'TERMINATED', cases: 0 },
  { outcome: 'ASKED_USER', cases: asked },
  { outcome: 'MAX_STEPS', cases: 0 },
  { outcome: 'MODEL_CALLS', cases: 0 },
]

/** One failed case of three; the failed one's type has no other case. */
const report: EvalRunReport = {
  runId: 'r1',
  status: 'COMPLETED',
  strategies: [
    {
      strategy: 'agentic',
      byK: [3, 5, 10].map((k) => ({
        k,
        overall: {
          measured: 2,
          notMeasured: 0,
          metrics: { recall: 0.5, precision: 0.25, mrr: 0.4, ndcg: 0.45 },
        },
        byQuestionType: [],
      })),
    },
  ],
  agentic: {
    overall: {
      cases: 3,
      failed: 1,
      outcomes: outcomes(1, 1),
      turns: 1.5,
      modelCalls: 2.5,
      toolCalls: 3,
      maxPromptTokens: 1900,
      totalTokens: 13418.5,
      toolResultChars: 812,
      sections: { measured: 2, recall: 0.75, precision: 0.2 },
      records: { measured: 1, recall: 0.5, precision: 1 },
    },
    byQuestionType: [
      {
        questionType: 'SIMPLE_RETRIEVAL',
        figures: {
          cases: 2,
          failed: 0,
          outcomes: outcomes(1, 1),
          turns: 1.5,
          modelCalls: 2.5,
          toolCalls: 3,
          maxPromptTokens: 1900,
          totalTokens: 26837,
          toolResultChars: 812,
          sections: { measured: 2, recall: 0.75, precision: 0.2 },
          records: { measured: 1, recall: 0.5, precision: 1 },
        },
      },
      {
        questionType: 'MULTI_HOP',
        figures: {
          cases: 1,
          failed: 1,
          outcomes: outcomes(0, 0),
          turns: null,
          modelCalls: null,
          toolCalls: null,
          maxPromptTokens: null,
          totalTokens: null,
          toolResultChars: null,
          sections: { measured: 0, recall: null, precision: null },
          records: { measured: 0, recall: null, precision: null },
        },
      },
    ],
  },
}

const answered: EvalCaseResult = {
  caseId: 'c1',
  externalId: 'q-0001',
  question: 'Where is my order?',
  questionType: 'SIMPLE_RETRIEVAL',
  difficulty: 2,
  split: 'DEV',
  measured: true,
  metrics: { recall: 1, precision: 0.33, mrr: 1, ndcg: 1 },
  relevant: [],
  ranked: [
    {
      rank: 1,
      chunk: { chunkId: 'x1', title: 'Tracking', documentName: 'Guide', kbName: 'handbook' },
      relevant: true,
    },
  ],
  agentic: {
    outcome: 'ANSWERED',
    reason: null,
    modelCalls: 5,
    toolCalls: 6,
    maxPromptTokens: 6020,
    totalTokens: 21340,
    toolResultChars: 9412,
    sections: { recall: 1, precision: 0.25 },
    records: { recall: 0.5, precision: 0.5 },
    returnedRecords: [
      { id: 'order:1', expected: true },
      { id: 'order:2', expected: false },
    ],
    expectedRecords: ['order:1', 'order:3'],
    sessionId: 's7',
    turns: 0,
  },
}
const failedCase: EvalCaseResult = {
  ...answered,
  caseId: 'c2',
  externalId: 'q-0002',
  question: 'Which limit applies?',
  measured: false,
  metrics: null,
  ranked: [],
  agentic: {
    outcome: 'FAILED',
    reason: 'The model service did not answer.',
    modelCalls: 1,
    toolCalls: 0,
    maxPromptTokens: null,
    totalTokens: null,
    toolResultChars: 0,
    sections: null,
    records: null,
    returnedRecords: [],
    expectedRecords: [],
    sessionId: null,
    turns: 0,
  },
}

const message = (id: string, role: string, content: string, metadata: object | null = null) => ({
  id,
  sessionId: 's7',
  role,
  content,
  metadata,
  createdAt: `2026-12-09T04:00:0${id.slice(1)}`,
  updatedAt: `2026-12-09T04:00:0${id.slice(1)}`,
})
const evaluationSession = {
  id: 's7',
  agentId: 'a1',
  title: 'q-0001',
  evalRunId: 'r1',
  createdAt: '2026-12-09T04:00:00',
  updatedAt: '2026-12-09T04:00:00',
}

function backend(routes: Record<string, Route> = {}) {
  return fakeApi({
    'GET /agents': [plain, support, second],
    'GET /rag-modes': RAG_MODES,
    'GET /knowledge-bases': [
      {
        id: 'k1',
        name: 'handbook',
        description: null,
        createdAt: '2026-11-01T03:00:00',
        updatedAt: '2026-11-01T03:00:00',
      },
    ],
    'GET /chat-sessions': [],
    'GET /chat-sessions/s7': evaluationSession,
    'GET /chat-messages/session/s7': [
      message('m1', 'user', 'Where is my order?'),
      message('m2', 'assistant', 'I will look it up.', {
        toolCalls: [{ id: 't1', type: 'function', name: 'findOrder', arguments: '{}' }],
      }),
      message('m3', 'tool', '{"order":1}', {
        toolResponse: { id: 't1', name: 'findOrder', responseData: '{"order":1}', failure: null },
      }),
      message('m4', 'assistant', 'It arrives tomorrow.'),
    ],
    'GET /eval/datasets': [fixtureDataset],
    'GET /eval/datasets/d1/cases': fixtureCases,
    'GET /eval/runs?datasetId=d1': [agenticRun],
    'GET /eval/strategies': ['naive', 'hybrid'],
    'GET /eval/runs/r1': agenticRun,
    'GET /eval/runs/r1/report': report,
    'GET /eval/runs/r1/results?strategy=agentic&k=3&missesOnly=false': {
      runId: 'r1',
      strategy: 'agentic',
      k: 3,
      missesOnly: false,
      cases: [answered, failedCase],
    },
    ...routes,
  })
}

const form = () => screen.getByRole('form', { name: 'New run' })
async function openAgenticForm() {
  renderApp('/evaluation/d1')
  await screen.findByRole('heading', { level: 1, name: 'fixture-2026.1' })
  await screen.findByRole('checkbox', { name: 'naive' })
  await userEvent.click(within(form()).getByRole('radio', { name: 'Agent' }))
}

describe('starting an agent run', () => {
  // Scenario: A run is started from a dataset's page, with an agent of any mode
  it('offers every agent grouped by mode, with what the chosen one uses', async () => {
    backend()
    await openAgenticForm()

    const select = await within(form()).findByRole('combobox', { name: 'Agent' })
    await waitFor(() =>
      expect(
        within(select)
          .getAllByRole('group')
          .map((group) => group.getAttribute('label')),
      ).toEqual(['Hybrid', 'Agentic']),
    )
    expect(
      within(select)
        .getAllByRole('option')
        .map((option) => option.textContent),
    ).toEqual(['Plain agent', 'Support agent', 'Second agent'])
    await waitFor(() =>
      expect(select).toHaveAccessibleDescription(
        'Hybrid mode; deepseek-flash; tool packs: none; knowledge bases: handbook',
      ),
    )
    expect(within(form()).queryByRole('checkbox', { name: 'naive' })).toBeNull()

    await userEvent.selectOptions(select, 'Support agent')
    expect(select).toHaveAccessibleDescription(
      'Agentic mode; deepseek-flash; tool packs: orders; knowledge bases: handbook',
    )
    await userEvent.selectOptions(select, 'Second agent')
    expect(select).toHaveAccessibleDescription(
      'Agentic mode; qwen3.8-flash; tool packs: none; knowledge bases: none',
    )
  })

  it('sends the agent without strategies or k values, and the case filters', async () => {
    const { calls } = backend({
      'GET /eval/datasets/d1/cases?splits=DEV': fixtureCases.filter((c) => c.split === 'DEV'),
      'POST /eval/runs': agenticRun,
    })
    await openAgenticForm()
    await userEvent.selectOptions(
      await within(form()).findByRole('combobox', { name: 'Agent' }),
      'Second agent',
    )
    await userEvent.click(await screen.findByRole('checkbox', { name: 'Dev 2' }))
    await userEvent.click(
      await within(form()).findByRole('radio', { name: 'The 2 the case filters show' }),
    )
    await userEvent.click(within(form()).getByRole('button', { name: 'Start run' }))

    await screen.findByRole('heading', { level: 1, name: 'Run of fixture-2026.1' })
    expect(calls.find((call) => call.method === 'POST')?.body).toEqual({
      datasetId: 'd1',
      agentId: 'a2',
      splits: ['DEV'],
    })
  })

  // Scenario: An agent over other knowledge bases
  it("shows the backend's reason and keeps the agent when the run is refused", async () => {
    backend({
      'POST /eval/runs': () => {
        throw { code: 400, message: "agentId: its knowledge bases are not the dataset's" }
      },
    })
    await openAgenticForm()
    const select = await within(form()).findByRole('combobox', { name: 'Agent' })
    await userEvent.selectOptions(select, 'Second agent')

    await userEvent.click(within(form()).getByRole('button', { name: 'Start run' }))

    expect(await within(form()).findByRole('alert')).toHaveTextContent(
      "Couldn't start the run. agentId: its knowledge bases are not the dataset's",
    )
    expect(within(form()).getByRole('radio', { name: 'Agent' })).toBeChecked()
    expect(select).toHaveValue('a2')
  })

  it('says that the agents could not be loaded, and loads them again', async () => {
    let fails = true
    backend({
      'GET /agents': () => {
        if (fails) throw { code: 500, message: 'Internal server error' }
        return [support]
      },
    })
    await openAgenticForm()

    const alert = await within(form()).findByRole('alert')
    expect(alert).toHaveTextContent("Couldn't load agents.")
    expect(within(form()).queryByText(/There is no agent yet/)).toBeNull()
    fails = false
    await userEvent.click(within(alert).getByRole('button', { name: 'Try again' }))

    expect(await within(form()).findByRole('combobox', { name: 'Agent' })).toHaveValue('a1')
  })

  it('cannot start without an agent, and says so', async () => {
    backend({ 'GET /agents': [] })
    await openAgenticForm()

    expect(await within(form()).findByText(/There is no agent yet/)).toBeInTheDocument()
    expect(within(form()).getByRole('link', { name: 'Go to agents' })).toHaveAttribute(
      'href',
      '/agent',
    )
    expect(within(form()).getByRole('button', { name: 'Start run' })).toBeDisabled()
  })
})

async function openRun() {
  renderApp('/evaluation/run/r1')
  await screen.findByRole('heading', { level: 1, name: 'Run of fixture-2026.1' })
}
const figures = () => within(screen.getByRole('region', { name: 'How the cases ran' }))
const cells = (label: string) =>
  within(figures().getByRole('rowheader', { name: label }).closest('tr')!)
    .getAllByRole('cell')
    .map((cell) => cell.textContent)
/** The width of a row's bar in the figures. */
const bar = (label: string) =>
  figures()
    .getByRole('rowheader', { name: label })
    .closest('tr')!
    .querySelector<HTMLElement>('[style]')!.style.width

describe("an Agentic run's page", () => {
  // Scenario: An Agentic run in the list
  it("is listed by its agent's name and mode", async () => {
    backend()
    renderApp('/evaluation/d1')

    const row = (
      await within(await screen.findByRole('region', { name: 'Runs' })).findAllByRole('row')
    )[1]
    expect(
      await within(row).findByRole('cell', { name: 'Support agent, Agentic' }),
    ).toBeInTheDocument()
    expect(within(row).queryByText('agentic')).toBeNull()
  })

  // Scenario: An Agentic run names its agent
  it('shows the mode, agent, model, packs, and limits the run started with', async () => {
    backend()
    await openRun()

    const fact = (label: string) => screen.getByText(label, { selector: 'dt' }).nextElementSibling
    await waitFor(() => expect(fact('Mode')).toHaveTextContent('Agentic'))
    expect(fact('Agent')).toHaveTextContent('Support agent')
    expect(fact('Model')).toHaveTextContent('deepseek-flash')
    expect(fact('Tool packs')).toHaveTextContent('orders')
    expect(fact('Model calls a turn')).toHaveTextContent('at most 12')
    expect(fact('Tool calls a turn')).toHaveTextContent('at most 20')
    // The facts wrap between each other, not in fixed columns that break words (ADR 106).
    expect(fact('Mode')?.closest('dl')).toHaveClass('flex', 'flex-wrap')
    expect(fact('Mode')?.closest('dl')?.className).not.toMatch(/grid/)
    expect(fact('Tool packs')).toHaveClass('break-words')
    // A flex item never shrinks below its longest word unless it may, so a long name breaks inside the card.
    expect(fact('Tool packs')?.parentElement).toHaveClass('min-w-0', 'max-w-full')
    expect(screen.getByText(/^Release/)).toHaveTextContent('at k 3, 5, 10; filters: none.')
  })

  // A fixed pipeline has no limits on calls (ADR 100)
  it("says a Hybrid agent's run has no call limits", async () => {
    const hybrid = {
      ...agenticRun.agent!,
      ragMode: 'HYBRID',
      toolPacks: [],
      maxModelCalls: null,
      maxToolCalls: null,
    }
    backend({ 'GET /eval/runs/r1': { ...agenticRun, agent: hybrid } })
    await openRun()

    const fact = (label: string) => screen.getByText(label, { selector: 'dt' }).nextElementSibling
    await waitFor(() => expect(fact('Mode')).toHaveTextContent('Hybrid'))
    expect(fact('Model calls a turn')).toHaveTextContent('No limit')
    expect(fact('Tool calls a turn')).toHaveTextContent('No limit')
    expect(fact('Tool packs')).toHaveTextContent('None')
  })

  // Scenario: A run with a failed case
  it('shows how the cases ended, what they cost, and what they found', async () => {
    backend()
    await openRun()

    await screen.findByRole('region', { name: 'How the cases ran' })
    expect(cells('All cases')).toEqual(['3', '1', '1', '0', '1', '0', '0'])
    expect(cells('Multi-hop')).toEqual(['1', '1', '0', '0', '0', '0', '0'])

    await userEvent.click(figures().getByRole('button', { name: 'Cost' }))
    expect(figures().getAllByRole('columnheader')[1]).toHaveTextContent('Turns')
    expect(cells('All cases')).toEqual(['1.50', '2.50', '3.00', '1,900', '13,419', '812'])
    expect(cells('Multi-hop')).toEqual(['–', '–', '–', '–', '–', '–'])
    expect(figures().getByText(/^Means per case, without the failed case\./)).toBeInTheDocument()

    await userEvent.click(figures().getByRole('button', { name: 'Evidence' }))
    expect(cells('All cases')).toEqual(['2', '0.75', '0.20', '1', '0.50', '1.00'])
    expect(cells('Multi-hop')).toEqual(['0', '–', '–', '0', '–', '–'])
  })

  it('moves the bars to the chosen heading, and each view keeps its own', async () => {
    backend()
    await openRun()
    await screen.findByRole('region', { name: 'How the cases ran' })
    const pressed = (name: string) => figures().getByRole('button', { name, pressed: true })

    expect(pressed('Answered')).toBeInTheDocument()
    expect(bar('Simple retrieval')).toBe('50%')
    await userEvent.click(figures().getByRole('button', { name: 'Failed' }))
    expect(bar('Multi-hop')).toBe('100%')

    await userEvent.click(figures().getByRole('button', { name: 'Cost' }))
    expect(pressed('Total tokens')).toBeInTheDocument()
    expect(bar('Simple retrieval')).toBe('100%')
    expect(bar('All cases')).toBe('50%')
    await userEvent.click(figures().getByRole('button', { name: 'Tool calls' }))

    await userEvent.click(figures().getByRole('button', { name: 'Evidence' }))
    expect(pressed('Section recall')).toBeInTheDocument()
    expect(bar('All cases')).toBe('75%')

    await userEvent.click(figures().getByRole('button', { name: 'Outcomes' }))
    expect(pressed('Failed')).toBeInTheDocument()
  })

  it('says how many failed cases the means leave out', async () => {
    const overall = { ...report.agentic!.overall, failed: 2, outcomes: outcomes(1, 0) }
    backend({
      'GET /eval/runs/r1/report': { ...report, agentic: { overall, byQuestionType: [] } },
    })
    await openRun()
    await screen.findByRole('region', { name: 'How the cases ran' })

    await userEvent.click(figures().getByRole('button', { name: 'Cost' }))

    expect(figures().getByText(/^Means per case, without the 2 failed cases\./)).toBeInTheDocument()
  })

  it('draws no bar for a run stopped before its first case ended', async () => {
    const overall = { ...report.agentic!.overall, cases: 0, failed: 0, outcomes: outcomes(0, 0) }
    backend({
      'GET /eval/runs/r1/report': { ...report, agentic: { overall, byQuestionType: [] } },
    })
    await openRun()
    await screen.findByRole('region', { name: 'How the cases ran' })

    expect(cells('All cases')[2]).toBe('0')
    expect(bar('All cases')).toBe('0%')
  })

  it('says how its sections are ranked and offers no strategy to choose', async () => {
    backend()
    await openRun()

    expect(
      await screen.findByText('Sections are ranked in the order the agent first retrieved them.'),
    ).toBeInTheDocument()
    expect(screen.queryByRole('combobox', { name: 'Strategy' })).toBeNull()
  })

  it('leaves a retrieval run as it was', async () => {
    backend({
      'GET /eval/runs/r1': { ...completedRun, strategies: ['agentic'] },
      'GET /eval/runs/r1/report': { ...report, agentic: null },
    })
    await openRun()

    await screen.findByRole('rowheader', { name: 'All cases' })
    expect(screen.queryByRole('region', { name: 'How the cases ran' })).toBeNull()
    expect(screen.queryByText(/^Sections are ranked in the order/)).toBeNull()
    expect(screen.getByRole('combobox', { name: 'Strategy' })).toBeInTheDocument()
  })
})

describe("an Agentic run's cases", () => {
  it("shows an opened case's figures, records, ranking, and trace link", async () => {
    backend()
    await openRun()
    await userEvent.click(await screen.findByRole('button', { name: 'Where is my order?' }))

    const strip = screen.getByLabelText("The agent's run")
    expect(
      within(strip)
        .getAllByRole('definition')
        .map((value) => value.textContent),
    ).toEqual(['Answered', '5', '6', '21,340', '6,020', '1.00 / 0.25', '0.50 / 0.50'])
    expect(
      within(screen.getByRole('list', { name: 'Records' }))
        .getAllByRole('listitem')
        .map((item) => item.textContent),
    ).toEqual(['order:1Expected', 'order:2', 'order:3Expected, not returned'])
    expect(screen.getByText('9,412 characters of tool results')).toBeInTheDocument()
    expect(screen.getByRole('list', { name: 'Top 3' })).toHaveTextContent('Tracking')
    expect(screen.getByRole('link', { name: 'Open its trace' })).toHaveAttribute('href', '/chat/s7')
  })

  // Scenario: An agent case links to its trace, after turns with the simulated user
  it('says after how many turns with the simulated user a case ended', async () => {
    const results = (turns: number) => ({
      runId: 'r1',
      strategy: 'agentic',
      k: 3,
      missesOnly: false,
      cases: [{ ...answered, agentic: { ...answered.agentic!, turns } }],
    })
    const ended = () =>
      within(screen.getByLabelText("The agent's run")).getAllByRole('definition')[0]
    for (const [turns, text] of [
      [2, 'Answered after 2 turns'],
      [1, 'Answered after 1 turn'],
      [0, 'Answered'],
    ] as const) {
      backend({
        'GET /eval/runs/r1/results?strategy=agentic&k=3&missesOnly=false': results(turns),
      })
      const { unmount } = renderApp('/evaluation/run/r1')
      await userEvent.click(await screen.findByRole('button', { name: 'Where is my order?' }))
      expect(ended()).toHaveTextContent(new RegExp(`^${text}$`))
      unmount()
    }
  })

  it('says when a case ended without retrieving a section', async () => {
    const asked: EvalCaseResult = {
      ...answered,
      metrics: { recall: 0, precision: 0, mrr: 0, ndcg: 0 },
      ranked: [],
      agentic: { ...answered.agentic!, outcome: 'ASKED_USER' },
    }
    backend({
      'GET /eval/runs/r1/results?strategy=agentic&k=3&missesOnly=false': {
        runId: 'r1',
        strategy: 'agentic',
        k: 3,
        missesOnly: false,
        cases: [asked],
      },
    })
    await openRun()
    await userEvent.click(await screen.findByRole('button', { name: 'Where is my order?' }))

    expect(screen.getByText('No sections were retrieved.')).toBeInTheDocument()
  })

  it('marks a failed case in the list and gives its reason when opened', async () => {
    backend()
    await openRun()
    const button = await screen.findByRole('button', { name: 'Which limit applies?' })
    expect(within(button.closest('td')!).getByText('Failed')).toBeInTheDocument()

    await userEvent.click(button)

    expect(
      screen.getByText('The case failed: The model service did not answer.'),
    ).toBeInTheDocument()
    expect(screen.getByText('No ranking: a failed case is not measured.')).toBeInTheDocument()
    expect(screen.queryByText(/none of this case's evidence aligned/)).toBeNull()
    expect(screen.getByText('Its trace is no longer stored.')).toBeInTheDocument()
  })
})

describe("an evaluation run's session in the chat page", () => {
  // Scenarios: Opening a case's trace; No message box
  it('shows its trace, without a message box, with a link to its run', async () => {
    backend()
    await openRun()
    await userEvent.click(await screen.findByRole('button', { name: 'Where is my order?' }))
    await userEvent.click(screen.getByRole('link', { name: 'Open its trace' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'q-0001' })).toBeInTheDocument()
    const messages = screen.getByRole('region', { name: 'Messages' })
    expect(await within(messages).findByText('Where is my order?')).toBeInTheDocument()
    expect(within(messages).getByText('It arrives tomorrow.')).toBeInTheDocument()
    expect(within(messages).getAllByText(/findOrder/).length).toBeGreaterThan(0)
    expect(screen.queryByRole('textbox', { name: 'Message' })).toBeNull()
    expect(screen.getByText('This chat belongs to an evaluation run.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Open the run' })).toHaveAttribute(
      'href',
      '/evaluation/run/r1',
    )
    expect(FakeEventSource.instances).toHaveLength(0)
  })

  it('does not offer a new chat when its agent was deleted since', async () => {
    backend({ 'GET /chat-sessions/s7': { ...evaluationSession, agentId: null } })
    renderApp('/chat/s7')

    expect(await screen.findByText('It arrives tomorrow.')).toBeInTheDocument()
    expect(screen.queryByText(/Its agent was deleted/)).toBeNull()
  })

  it('offers no second try for a case that ended on a notice', async () => {
    backend({
      'GET /chat-messages/session/s7': [
        message('m1', 'user', 'Where is my order?'),
        message('m2', 'assistant', 'The agent could not finish this request: the model is down.'),
      ],
    })
    renderApp('/chat/s7')

    expect(await screen.findByText(/the model is down/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Try again' })).toBeNull()
  })

  it('does not wait for a case that was cut off', async () => {
    const at = new Date().toISOString().slice(0, 19)
    backend({
      'GET /chat-messages/session/s7': [{ ...message('m1', 'user', 'Cut off?'), createdAt: at }],
    })
    renderApp('/chat/s7')

    expect(await screen.findByText('Cut off?')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /^Stop/ })).toBeNull()
    expect(screen.queryByText(/Support agent.*working/i)).toBeNull()
  })

  it('still says "Chat not found" for a chat that is in no list and in no run', async () => {
    backend({ 'GET /chat-sessions/s7': { ...evaluationSession, evalRunId: null } })
    renderApp('/chat/s7')

    expect(await screen.findByRole('heading', { name: 'Chat not found' })).toBeInTheDocument()
  })

  it('offers to try again when the session could not be read', async () => {
    backend({
      'GET /chat-sessions/s7': () => {
        throw { code: 500, message: 'Internal server error' }
      },
    })
    renderApp('/chat/s7')

    expect(await screen.findByRole('button', { name: 'Try again' })).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Chat not found' })).toBeNull()
  })
})
