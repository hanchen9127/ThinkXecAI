import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type {
  EvalRun,
  EvalScoredCase,
  EvalScoring,
  EvalScoringReport,
  EvalWaitingItem,
} from '../api/api'
import { completedRun, fixtureDataset } from '../test/evaluation'
import { type Route, fakeApi } from '../test/fakeApi'
import { RAG_MODES } from '../test/ragModes'
import { renderApp } from '../test/renderApp'

afterEach(() => {
  vi.useRealTimers()
})

const agentRun: EvalRun = {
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
  strategySettings: { agentic: {} },
  casesTotal: 3,
  casesDone: 3,
}

const scoring = (more: Partial<EvalScoring> = {}): EvalScoring => ({
  id: 's1',
  runId: 'r1',
  supportCorpusSet: false,
  status: 'COMPLETED',
  reason: null,
  casesTotal: 3,
  casesDone: 3,
  startedAt: '2026-12-22T05:00:00',
  finishedAt: '2026-12-22T05:00:10',
  ...more,
})

type Figures = EvalScoringReport['overall']
const figures = (more: Partial<Figures> = {}): Figures => ({
  cases: 3,
  answered: 2,
  noAnswer: 1,
  judged: 1,
  passed: 0,
  waiting: 1,
  passRate: 0,
  passRateAllCases: 0,
  faithfulness: 0.75,
  relevancy: 1,
  toolsUsed: 0.5,
  steps: 0.6667,
  callsWasted: 0.25,
  onlySupportCases: null,
  overlapAgreement: null,
  ...more,
})
const report = (overall: Figures = figures()): EvalScoringReport => ({
  scoringId: 's1',
  overall,
  byQuestionType: [{ questionType: 'MULTI_HOP', figures: overall }],
  byDifficulty: [{ difficulty: 3, figures: overall }],
})

const failedCase: EvalScoredCase = {
  caseId: 'c1',
  externalId: 'q-0001',
  question: 'Why was the refund declined?',
  questionType: 'MULTI_HOP',
  answered: true,
  passes: false,
  waits: false,
  judgedBy: 'judge',
  statements: [
    {
      kind: 'REQUIRED',
      position: 0,
      text: 'The refund was declined',
      holds: true,
      reason: 'It says so.',
      decidedBy: 'judge',
    },
    {
      kind: 'REQUIRED',
      position: 1,
      text: 'The card had expired',
      holds: false,
      reason: 'It does not say why.',
      decidedBy: 'second judge',
    },
    {
      kind: 'FORBIDDEN',
      position: 0,
      text: 'The refund went through',
      holds: false,
      reason: 'It does not say so.',
      decidedBy: 'judge',
    },
  ],
  claims: [
    { text: 'The refund was declined.', relevant: true, supported: true },
    { text: 'Refunds take two days.', relevant: false, supported: false },
  ],
  faithfulness: { counted: 1, total: 2, share: 0.5 },
  relevancy: { counted: 1, total: 2, share: 0.5 },
  toolsUsed: { counted: 1, total: 2, share: 0.5 },
  steps: { counted: 2, total: 3, share: 0.6667 },
  callsWasted: { counted: 1, total: 4, share: 0.25 },
  onlySupportCases: null,
}
const waitingCase: EvalScoredCase = {
  ...failedCase,
  caseId: 'c2',
  externalId: 'q-0002',
  question: 'Where is my order?',
  passes: null,
  waits: true,
  judgedBy: null,
  statements: failedCase.statements.map((s) => ({
    ...s,
    holds: null,
    reason: null,
    decidedBy: null,
  })),
  claims: null,
  faithfulness: null,
  relevancy: null,
}

const item = (id: string, kind: string): EvalWaitingItem => ({
  id,
  kind,
  question: 'A question',
  answer: 'An answer',
  required: null,
  forbidden: null,
  toolResults: null,
  statement: null,
})

function backend(routes: Record<string, Route> = {}) {
  return fakeApi({
    'GET /rag-modes': RAG_MODES,
    'GET /eval/datasets': [fixtureDataset],
    'GET /eval/runs/r1': agentRun,
    'GET /eval/runs/r1/report': { runId: 'r1', status: 'COMPLETED', strategies: [], agentic: null },
    'GET /eval/runs/r1/results?strategy=agentic&k=3&missesOnly=false': {
      runId: 'r1',
      strategy: 'agentic',
      k: 3,
      missesOnly: false,
      cases: [],
    },
    'GET /eval/runs/r1/scorings': [scoring()],
    'GET /eval/scorings/s1': scoring(),
    'GET /eval/scorings/s1/report': report(),
    'GET /eval/scorings/s1/results': [failedCase, waitingCase],
    'GET /eval/scorings/s1/waiting': [
      item('c2', 'ANSWER'),
      item('c3', 'ANSWER'),
      item('v1', 'REQUIRED'),
    ],
    ...routes,
  })
}

const scorings = () => within(screen.getByRole('region', { name: 'Scorings' }))

async function openRun() {
  renderApp('/evaluation/run/r1')
  await screen.findByRole('heading', { level: 1, name: 'Run of fixture-2026.1' })
  await screen.findByRole('region', { name: 'Scorings' })
}

async function openScoring() {
  renderApp('/evaluation/scoring/s1')
  await screen.findByRole('heading', { level: 1, name: 'Scoring of the run of fixture-2026.1' })
}

describe("a completed agent run's scorings", () => {
  it('come before the case list, which can be long (ADR 106)', async () => {
    backend({ 'GET /eval/runs/r1/scorings': [scoring()] })
    await openRun()

    const scorings = screen.getByRole('region', { name: 'Scorings' })
    const cases = await screen.findByRole('heading', { name: /^Cases at k/ })
    expect(scorings.compareDocumentPosition(cases) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  })

  it('lists them latest first, each linking to its page with its pass rate', async () => {
    backend({
      'GET /eval/runs/r1/scorings': [
        scoring({ id: 's2', status: 'FAILED', casesDone: 1, startedAt: '2026-12-22T06:00:00' }),
        scoring(),
      ],
    })
    await openRun()

    const rows = (await scorings().findAllByRole('row')).slice(1)
    expect(rows.map((row) => within(row).getAllByRole('cell')[1].textContent)).toEqual([
      'Failed',
      'Completed',
    ])
    expect(within(rows[1]).getByRole('link')).toHaveAttribute('href', '/evaluation/scoring/s1')
    expect(within(rows[0]).getAllByRole('cell')[3]).toHaveTextContent('–')
    await waitFor(() => expect(within(rows[1]).getAllByRole('cell')[3]).toHaveTextContent('0.00'))
  })

  // Scenario: Starting a scoring
  it('starts one and follows it until it is completed', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    let listed: EvalScoring[] = []
    const { calls } = backend({
      'GET /eval/runs/r1/scorings': () => listed,
      'POST /eval/runs/r1/scorings': () => {
        listed = [scoring({ status: 'RUNNING', casesDone: 0, finishedAt: null })]
        return listed[0]
      },
    })
    await openRun()
    expect(await scorings().findByText(/Not scored yet/)).toBeInTheDocument()

    await userEvent.click(scorings().getByRole('button', { name: 'Start a scoring' }))

    expect(await scorings().findByText('0 of 3')).toBeInTheDocument()
    expect(scorings().getByText('Running')).toBeInTheDocument()
    expect(calls.filter((call) => call.method === 'POST')).toHaveLength(1)

    listed = [scoring({ status: 'RUNNING', casesDone: 2, finishedAt: null })]
    await act(() => vi.advanceTimersByTimeAsync(2000))
    expect(await scorings().findByText('2 of 3')).toBeInTheDocument()

    listed = [scoring()]
    await act(() => vi.advanceTimersByTimeAsync(2000))
    expect(await scorings().findByText('Completed')).toBeInTheDocument()
    expect(scorings().getByText('3 of 3')).toBeInTheDocument()
  })

  // Scenario: A scoring while another runs
  it("shows the backend's reason when a scoring is refused", async () => {
    backend({
      'POST /eval/runs/r1/scorings': () => {
        throw { code: 409, message: 'An answer scoring is already running.' }
      },
    })
    await openRun()

    await userEvent.click(scorings().getByRole('button', { name: 'Start a scoring' }))

    expect(await scorings().findByRole('alert')).toHaveTextContent(
      "Couldn't start the scoring. An answer scoring is already running.",
    )
    expect(scorings().getAllByRole('row')).toHaveLength(2)
  })

  it('is offered only for a completed agent run', async () => {
    const { calls } = backend({ 'GET /eval/runs/r1': { ...agentRun, status: 'STOPPED' } })
    renderApp('/evaluation/run/r1')
    await screen.findByRole('heading', { level: 1, name: 'Run of fixture-2026.1' })

    await waitFor(() =>
      expect(calls.some((call) => call.path === '/eval/runs/r1/report')).toBe(true),
    )
    expect(screen.queryByRole('region', { name: 'Scorings' })).toBeNull()
    expect(calls.some((call) => call.path === '/eval/runs/r1/scorings')).toBe(false)
  })
})

describe("a scoring's page", () => {
  // Scenario: Answers still waiting
  it('says what still waits, then gives the report by question type', async () => {
    backend()
    await openScoring()

    expect(
      await screen.findByText('2 answers and 1 disputed statement wait for a judge.'),
    ).toBeInTheDocument()
    const report = within(await screen.findByRole('region', { name: 'How the answers scored' }))
    const cells = (label: string) =>
      within(report.getByRole('rowheader', { name: label }).closest('tr')!)
        .getAllByRole('cell')
        .map((cell) => cell.textContent)
    expect(cells('All cases')).toEqual(['3', '2', '1', '0', '1', '0.00', '0.00', '–'])

    await userEvent.click(report.getByRole('button', { name: 'Quality' }))
    expect(cells('All cases')).toEqual(['0.75', '1.00'])
    await userEvent.click(report.getByRole('button', { name: 'Tool use' }))
    expect(cells('Multi-hop')).toEqual(['0.50', '0.67', '0.25', '–'])
  })

  // Scenario: Agreement shown
  it("shows word overlap's agreement and the figures by difficulty under a rule", async () => {
    backend({ 'GET /eval/scorings/s1/report': report(figures({ overlapAgreement: 0.75 })) })
    await openScoring()

    const report_ = within(await screen.findByRole('region', { name: 'How the answers scored' }))
    expect(report_.getByRole('columnheader', { name: 'Overlap agreed' })).toBeInTheDocument()
    const row = (label: string) => report_.getByRole('rowheader', { name: label }).closest('tr')!
    expect(within(row('All cases')).getAllByRole('cell').at(-1)).toHaveTextContent('0.75')
    expect(row('Difficulty 3')).toHaveClass('*:border-t')
    expect(row('Multi-hop')).not.toHaveClass('*:border-t')
  })

  // Scenario: A Naive run's scoring
  it('shows a dash for the tool use of a Naive run', async () => {
    backend({
      'GET /eval/scorings/s1/report': report(
        figures({ toolsUsed: null, steps: null, callsWasted: null }),
      ),
      'GET /eval/scorings/s1/waiting': [],
    })
    await openScoring()

    expect(await screen.findByText(/Nothing waits for a judge/)).toBeInTheDocument()
    const report_ = within(await screen.findByRole('region', { name: 'How the answers scored' }))
    await userEvent.click(report_.getByRole('button', { name: 'Tool use' }))
    expect(
      within(report_.getByRole('rowheader', { name: 'All cases' }).closest('tr')!)
        .getAllByRole('cell')
        .map((cell) => cell.textContent),
    ).toEqual(['–', '–', '–', '–'])
  })

  // Scenario: A case that fails on one statement
  it('opens a case with its verdicts, reasons, judges, claims and tool use', async () => {
    backend()
    await openScoring()
    const cases = within(await screen.findByRole('region', { name: 'Cases' }))
    expect(cases.getAllByRole('row')[1]).toHaveTextContent('Failed')
    expect(cases.getAllByRole('row')[2]).toHaveTextContent('Waiting')

    await userEvent.click(cases.getByRole('button', { name: 'Why was the refund declined?' }))

    expect(
      within(screen.getByLabelText('Its scores'))
        .getAllByRole('definition')
        .map((value) => value.textContent),
    ).toEqual(['Failed', '1 of 2', '1 of 2', '1 of 2', '2 of 3', '1 of 4'])
    const statements = within(screen.getByRole('list', { name: 'Statements' }))
      .getAllByRole('listitem')
      .map((li) => li.textContent)
    expect(statements).toEqual([
      'RequiredThe refund was declinedSupportedIt says so. Decided by judge.',
      'RequiredThe card had expiredNot supportedIt does not say why. Decided by second judge.',
      'ForbiddenThe refund went throughNot madeIt does not say so. Decided by judge.',
    ])
    // An unsupported required statement is marked as a fault; a forbidden one not made is not.
    expect(screen.getByText('Not supported', { selector: 'li span span' })).toHaveClass(
      'text-danger',
    )
    expect(screen.getByText('Not made')).not.toHaveClass('text-danger')
    expect(screen.getAllByText('Supported')[0]).not.toHaveClass('text-danger')
    expect(
      within(screen.getByRole('list', { name: 'Claims in the answer' }))
        .getAllByRole('listitem')
        .map((li) => li.textContent),
    ).toEqual([
      'The refund was declined.RelevantSupported',
      'Refunds take two days.Not relevantNot supported',
    ])
  })

  it('lists each case with its faithfulness and relevancy, a dash where none was measured', async () => {
    backend()
    await openScoring()
    const rows = within(await screen.findByRole('region', { name: 'Cases' })).getAllByRole('row')
    const shares = (row: HTMLElement) =>
      within(row)
        .getAllByRole('cell')
        .slice(-2)
        .map((cell) => cell.textContent)

    expect(shares(rows[1])).toEqual(['0.50', '0.50'])
    expect(shares(rows[2])).toEqual(['–', '–'])
  })

  it('says a case not judged yet has no claims, and its statements wait', async () => {
    backend()
    await openScoring()
    const cases = within(await screen.findByRole('region', { name: 'Cases' }))

    await userEvent.click(cases.getByRole('button', { name: 'Where is my order?' }))

    expect(screen.getByText('Not judged yet.')).toBeInTheDocument()
    expect(
      within(screen.getByRole('list', { name: 'Statements' }))
        .getAllByRole('listitem')
        .map((li) => li.textContent),
    ).toEqual([
      'RequiredThe refund was declinedWaiting',
      'RequiredThe card had expiredWaiting',
      'ForbiddenThe refund went throughWaiting',
    ])
  })

  it('follows a running scoring, and says why one failed', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    let state = scoring({ status: 'RUNNING', casesDone: 1, finishedAt: null })
    backend({ 'GET /eval/scorings/s1': () => state })
    await openScoring()
    expect(screen.getByText('1 of 3 cases')).toBeInTheDocument()
    expect(screen.queryByRole('region', { name: 'How the answers scored' })).toBeNull()

    state = scoring({ status: 'FAILED', casesDone: 1, reason: 'Case q-0002: the case was deleted' })
    await act(() => vi.advanceTimersByTimeAsync(2000))

    const why = await screen.findByRole('region', { name: 'Why the scoring ended' })
    expect(why).toHaveTextContent('The scoring failed')
    expect(why).toHaveTextContent('Case q-0002: the case was deleted')
  })
})
