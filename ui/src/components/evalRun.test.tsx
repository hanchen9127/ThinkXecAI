import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { EvalCaseResult, EvalRun, EvalRunReport } from '../api/api'
import { completedRun, fixtureDataset } from '../test/evaluation'
import { type Route, deferred, fakeApi } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'

const runningRun: EvalRun = {
  ...completedRun,
  status: 'RUNNING',
  casesDone: 3,
  finishedAt: null,
  embeddingIdentity: { provider: 'ollama', model: 'bge-m3', dimensions: 1024 },
  knowledgeBases: [{ kbId: 'k1', kbName: 'fixture-2026.1 · handbook', chunks: 42 }],
}

const means = (recall: number | null, measured = 6, notMeasured = 0) => ({
  measured,
  notMeasured,
  metrics:
    recall === null ? null : { recall, precision: recall / 4, mrr: recall / 2, ndcg: recall / 3 },
  sd: null,
})

const report: EvalRunReport = {
  runId: 'r1',
  status: 'COMPLETED',
  agentic: null,
  strategies: [
    {
      strategy: 'naive',
      byK: [3, 5, 10].map((k) => ({
        k,
        overall: means(k / 10, 6, 2),
        byQuestionType: [
          { questionType: 'SIMPLE_RETRIEVAL' as const, ...means(k / 20, 6) },
          { questionType: 'MULTI_HOP' as const, ...means(null, 0, 2) },
        ],
      })),
    },
  ],
}

const chunk = (id: string, title: string | null, documentName: string | null = 'Guide') => ({
  chunkId: id,
  title,
  documentName,
  kbName: documentName === null ? null : 'handbook',
})

const found: EvalCaseResult = {
  caseId: 'c1',
  repeat: 1,
  externalId: 'q-0001',
  question: 'Where are API keys rotated?',
  questionType: 'SIMPLE_RETRIEVAL',
  difficulty: 2,
  split: 'TEST',
  measured: true,
  agentic: null,
  metrics: { recall: 1, precision: 0.33, mrr: 0.5, ndcg: 0.63 },
  relevant: [{ chunk: chunk('a2', 'Keys > Rotation'), rank: 2 }],
  ranked: [
    { rank: 1, chunk: chunk('a1', 'Keys > Overview'), relevant: false },
    { rank: 2, chunk: chunk('a2', 'Keys > Rotation'), relevant: true },
    { rank: 3, chunk: chunk('gone', null, null), relevant: false },
  ],
}

const beyondK: EvalCaseResult = {
  ...found,
  caseId: 'c2',
  externalId: 'q-0002',
  question: 'Which plan includes audit export?',
  metrics: { recall: 0, precision: 0, mrr: 0, ndcg: 0 },
  relevant: [{ chunk: chunk('b4', 'Plans > Audit export'), rank: null }],
  ranked: [
    { rank: 1, chunk: chunk('b1', 'Plans > Overview'), relevant: false },
    { rank: 2, chunk: chunk('b2', 'Pricing > Seats'), relevant: false },
    { rank: 3, chunk: chunk('b3', 'Plans > Limits'), relevant: false },
  ],
}

const notMeasured: EvalCaseResult = {
  ...found,
  caseId: 'c3',
  externalId: 'q-0003',
  question: 'What changed in the payload?',
  questionType: 'MULTI_HOP',
  measured: false,
  metrics: null,
  relevant: [],
}

const results = (k: number, missesOnly: boolean, cases: EvalCaseResult[]) => ({
  runId: 'r1',
  strategy: 'naive',
  k,
  missesOnly,
  cases,
})

function backend(routes: Record<string, Route> = {}) {
  return fakeApi({
    'GET /agents': [],
    'GET /knowledge-bases': [],
    'GET /chat-sessions': [],
    'GET /eval/datasets': [fixtureDataset],
    'GET /eval/runs/r1': completedRun,
    'GET /eval/runs/r1/report': report,
    'GET /eval/runs/r1/results?strategy=naive&k=3&missesOnly=false': results(3, false, [
      found,
      beyondK,
      notMeasured,
    ]),
    'GET /eval/runs/r1/results?strategy=naive&k=3&missesOnly=true': results(3, true, [beyondK]),
    'GET /eval/runs/r1/results?strategy=naive&k=5&missesOnly=false': results(5, false, [found]),
    ...routes,
  })
}

async function openRun() {
  renderApp('/evaluation/run/r1')
  await screen.findByRole('heading', { level: 1, name: 'Run of fixture-2026.1' })
}

const reportTable = () =>
  within(screen.getByRole('region', { name: /^By question type/ })).getByRole('table')
const rowCells = (table: HTMLElement, label: string) =>
  within(within(table).getByRole('rowheader', { name: label }).closest('tr')!)
    .getAllByRole('cell')
    .map((cell) => cell.textContent)
const caseTable = () => within(screen.getByRole('region', { name: /^Cases at k/ }))

afterEach(() => {
  vi.useRealTimers()
})

describe("a run's page", () => {
  it('shows what the run measured and its progress while it runs', async () => {
    backend({ 'GET /eval/runs/r1': runningRun })
    await openRun()

    expect(screen.getByText(/^Running, started/)).toBeInTheDocument()
    expect(screen.getByRole('progressbar', { name: 'Cases done' })).toHaveAttribute('value', '3')
    expect(screen.getByText('3 of 8 cases')).toBeInTheDocument()
    expect(screen.getByText(/^Release/)).toHaveTextContent(
      'Release fixture-2026.1. Strategy naive at k 3, 5, 10; filters: none. Embedded with ollama / bge-m3 / 1024, over fixture-2026.1 · handbook (42 chunks).',
    )
    expect(screen.getByRole('button', { name: 'Stop' })).toBeInTheDocument()
    expect(screen.queryByRole('region', { name: /^By question type/ })).toBeNull()
  })

  it("names each strategy's settings after it", async () => {
    backend({
      'GET /eval/runs/r1': {
        ...runningRun,
        strategies: ['naive', 'hybrid'],
        strategySettings: { naive: {}, hybrid: { candidates: 50, rerankCandidates: 30 } },
      },
    })
    await openRun()

    expect(screen.getByText(/^Release/)).toHaveTextContent(
      'Strategies naive, hybrid (candidates 50, rerankCandidates 30) at k 3, 5, 10;',
    )
  })

  it('shows only the strategies of a run from before settings were recorded', async () => {
    backend({
      'GET /eval/runs/r1': {
        ...runningRun,
        strategies: ['naive', 'hybrid'],
        strategySettings: null,
      },
    })
    await openRun()

    expect(screen.getByText(/^Release/)).toHaveTextContent(
      'Strategies naive, hybrid at k 3, 5, 10;',
    )
  })

  it('stops a run and then shows the report of the cases it finished', async () => {
    const { calls } = backend({
      'GET /eval/runs/r1': runningRun,
      'POST /eval/runs/r1/stop': {
        ...runningRun,
        status: 'STOPPED',
        finishedAt: '2026-12-09T04:01:00',
      },
    })
    await openRun()

    await userEvent.click(screen.getByRole('button', { name: 'Stop' }))

    expect(
      await screen.findByRole('region', { name: 'By question type at k 3' }),
    ).toBeInTheDocument()
    expect(screen.getByText(/^Stopped, started/)).toHaveTextContent('3 of 8 cases.')
    expect(screen.queryByRole('button', { name: 'Stop' })).toBeNull()
    expect(calls.some((call) => call.method === 'POST' && call.path === '/eval/runs/r1/stop')).toBe(
      true,
    )
  })

  it('reads a running run every 2 seconds and stops reading once it has ended', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    let state: EvalRun = runningRun
    let reads = 0
    backend({
      'GET /eval/runs/r1': () => {
        reads++
        return state
      },
    })
    await openRun()
    const readsAtOpen = reads

    state = { ...runningRun, casesDone: 6 }
    await act(() => vi.advanceTimersByTimeAsync(2000))
    expect(await screen.findByText('6 of 8 cases')).toBeInTheDocument()

    state = completedRun
    await act(() => vi.advanceTimersByTimeAsync(2000))
    expect(
      await screen.findByRole('region', { name: 'By question type at k 3' }),
    ).toBeInTheDocument()

    const readsWhenDone = reads
    expect(readsWhenDone).toBeGreaterThan(readsAtOpen)
    await act(() => vi.advanceTimersByTimeAsync(6000))
    expect(reads).toBe(readsWhenDone)
  })

  it('does not read the run again while a read is unanswered', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const held = deferred<EvalRun>()
    let hold = false
    let reads = 0
    backend({
      'GET /eval/runs/r1': () => {
        if (!hold) return runningRun
        reads++
        return held.promise
      },
    })
    await openRun()
    hold = true

    await act(() => vi.advanceTimersByTimeAsync(6000))
    expect(reads).toBe(1)

    held.resolve({ ...runningRun, casesDone: 6 })
    expect(await screen.findByText('6 of 8 cases')).toBeInTheDocument()
    hold = false
    await act(() => vi.advanceTimersByTimeAsync(2000))
    expect(screen.getByText('3 of 8 cases')).toBeInTheDocument()
  })

  it('keeps a stopped run stopped when an older read answers after the stop', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const held = deferred<EvalRun>()
    let hold = false
    let reads = 0
    backend({
      'GET /eval/runs/r1': () => {
        if (!hold) return runningRun
        reads++
        return held.promise
      },
      'POST /eval/runs/r1/stop': {
        ...runningRun,
        status: 'STOPPED',
        finishedAt: '2026-12-09T04:01:00',
      },
    })
    await openRun()
    hold = true
    await act(() => vi.advanceTimersByTimeAsync(2000))
    expect(reads).toBe(1)

    await userEvent.click(screen.getByRole('button', { name: 'Stop' }))
    expect(await screen.findByText(/^Stopped, started/)).toBeInTheDocument()
    await act(async () => held.resolve(runningRun))

    expect(screen.getByText(/^Stopped, started/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Stop' })).toBeNull()
  })

  it('shows why a run failed', async () => {
    backend({
      'GET /eval/runs/r1': {
        ...runningRun,
        status: 'FAILED',
        reason: 'Case q-0004: the embedding service did not answer.',
      },
    })
    await openRun()

    expect(screen.getByRole('region', { name: 'Why the run failed' })).toHaveTextContent(
      'Case q-0004: the embedding service did not answer.',
    )
  })
})

describe("a run's report", () => {
  it('shows every mean at the first k, and a dash for a type with no measured case', async () => {
    backend()
    await openRun()

    const table = await waitFor(reportTable)
    expect(rowCells(table, 'All cases')).toEqual(['6', '2', '0.3000', '0.0750', '0.1500', '0.1000'])
    expect(rowCells(table, 'Multi-hop')).toEqual(['0', '2', '–', '–', '–', '–'])
    expect(
      screen.getByText('2 cases were not measured: none of their evidence aligned.'),
    ).toBeInTheDocument()
  })

  it("shows the report's means at k 5 once k 5 is chosen, and the cases at k 5", async () => {
    backend()
    await openRun()
    await waitFor(reportTable)

    await userEvent.click(screen.getByRole('button', { name: '5', pressed: false }))

    expect(screen.getByRole('heading', { name: 'By question type at k 5' })).toBeInTheDocument()
    expect(rowCells(reportTable(), 'All cases')).toEqual([
      '6',
      '2',
      '0.5000',
      '0.1250',
      '0.2500',
      '0.1667',
    ])
    expect(rowCells(reportTable(), 'Simple retrieval')[2]).toBe('0.2500')
    await waitFor(() => expect(caseTable().getAllByRole('row')).toHaveLength(2))
  })

  it("shows the chosen strategy's means and asks for its cases", async () => {
    const twoStrategies: EvalRunReport = {
      ...report,
      strategies: [
        ...report.strategies,
        {
          strategy: 'hybrid',
          byK: [3, 5, 10].map((k) => ({ k, overall: means(0.9, 8), byQuestionType: [] })),
        },
      ],
    }
    const { calls } = backend({
      'GET /eval/runs/r1': { ...completedRun, strategies: ['naive', 'hybrid'] },
      'GET /eval/runs/r1/report': twoStrategies,
      'GET /eval/runs/r1/results?strategy=hybrid&k=3&missesOnly=false': {
        ...results(3, false, [found]),
        strategy: 'hybrid',
      },
    })
    await openRun()
    await waitFor(reportTable)

    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Strategy' }), 'hybrid')

    expect(rowCells(reportTable(), 'All cases')).toEqual([
      '8',
      '0',
      '0.9000',
      '0.2250',
      '0.4500',
      '0.3000',
    ])
    await waitFor(() => expect(caseTable().getAllByRole('row')).toHaveLength(2))
    expect(calls.map((call) => call.path)).toContain(
      '/eval/runs/r1/results?strategy=hybrid&k=3&missesOnly=false',
    )
  })

  it('moves the bars to the metric whose heading is chosen', async () => {
    backend()
    await openRun()
    await waitFor(reportTable)

    const mrr = within(reportTable()).getByRole('button', { name: 'MRR' })
    await userEvent.click(mrr)

    expect(mrr).toHaveAttribute('aria-pressed', 'true')
    expect(within(reportTable()).getByRole('button', { name: 'Recall' })).toHaveAttribute(
      'aria-pressed',
      'false',
    )
  })
})

describe("a run's cases", () => {
  it("lists each case's metrics, n/a for one not measured", async () => {
    backend()
    await openRun()

    const rows = await waitFor(() => {
      const found = caseTable().getAllByRole('row').slice(1)
      expect(found).toHaveLength(3)
      return found
    })
    expect(
      within(rows[0])
        .getAllByRole('cell')
        .map((cell) => cell.textContent),
    ).toEqual([
      'q-0001',
      'Where are API keys rotated?',
      'Simple retrieval',
      '1.00',
      '0.33',
      '0.50',
      '0.63',
    ])
    expect(
      within(rows[2])
        .getAllByRole('cell')
        .slice(3)
        .map((cell) => cell.textContent),
    ).toEqual(['n/a', 'n/a', 'n/a', 'n/a'])
  })

  it('marks no ranked section relevant when the relevant one ranked beyond k, and says so', async () => {
    backend()
    await openRun()

    await userEvent.click(
      await caseTable().findByRole('button', { name: 'Which plan includes audit export?' }),
    )

    const ranking = screen.getByRole('region', { name: 'Ranking of q-0002' })
    const top = within(ranking).getByRole('list', { name: 'Top 3' })
    expect(within(top).getAllByRole('listitem')).toHaveLength(3)
    expect(within(top).queryByText('Relevant')).toBeNull()
    expect(within(ranking).getByRole('list', { name: 'Relevant, not found' })).toHaveTextContent(
      'Plans > Audit export in Guide, handbook',
    )
    expect(within(ranking).getByText('Relevant, not in the top 3')).toBeInTheDocument()
  })

  it('shows the sections in rank order, the relevant one marked, and one no longer stored', async () => {
    backend()
    await openRun()

    await userEvent.click(
      await caseTable().findByRole('button', { name: 'Where are API keys rotated?' }),
    )

    const items = within(screen.getByRole('list', { name: 'Top 3' })).getAllByRole('listitem')
    expect(items.map((item) => item.textContent)).toEqual([
      '1Keys > Overview in Guide, handbook',
      '2Keys > Rotation in Guide, handbook' + 'Relevant',
      '3A section no longer stored',
    ])
  })

  it('lists only the misses when Misses only is on, and says how many', async () => {
    const { calls } = backend()
    await openRun()
    await waitFor(() => expect(caseTable().getAllByRole('row')).toHaveLength(4))
    expect(caseTable().getByRole('checkbox', { name: 'Misses only (1)' })).not.toBeChecked()

    await userEvent.click(caseTable().getByRole('checkbox', { name: /Misses only/ }))

    await waitFor(() => expect(caseTable().getAllByRole('row')).toHaveLength(2))
    expect(caseTable().getByRole('cell', { name: 'q-0002' })).toBeInTheDocument()
    expect(calls.map((call) => call.path)).toContain(
      '/eval/runs/r1/results?strategy=naive&k=3&missesOnly=true',
    )
  })
})
