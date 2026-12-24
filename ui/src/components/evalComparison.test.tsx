import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type {
  ComparedFigures,
  ComparedScoring,
  EvalComparison,
  EvalRun,
  EvalScoring,
  EvalScoringReport,
} from '../api/api'
import { completedRun, fixtureCases, fixtureDataset } from '../test/evaluation'
import { type Route, fakeApi } from '../test/fakeApi'
import { RAG_MODES } from '../test/ragModes'
import { renderApp } from '../test/renderApp'

const agentRun = (id: string, name: string, ragMode: string): EvalRun => ({
  ...completedRun,
  id,
  kind: 'AGENT',
  agent: {
    id: `a-${id}`,
    name,
    ragMode,
    model: 'deepseek-flash',
    toolPacks: [],
    maxModelCalls: null,
    maxToolCalls: null,
  },
  strategies: [ragMode.toLowerCase()],
  strategySettings: { [ragMode.toLowerCase()]: {} },
})

const scoring = (id: string, runId: string, startedAt: string): EvalScoring => ({
  id,
  runId,
  supportCorpusSet: false,
  status: 'COMPLETED',
  reason: null,
  casesTotal: 3,
  casesDone: 3,
  startedAt,
  finishedAt: startedAt,
})

type Answers = ComparedFigures['answers']
const answers = (more: Partial<Answers> = {}): Answers => ({
  cases: 3,
  answered: 3,
  noAnswer: 0,
  judged: 3,
  passed: 1,
  waiting: 0,
  passRate: 0.3333,
  passRateAllCases: 0.3333,
  faithfulness: 0.8,
  relevancy: 0.9,
  toolsUsed: null,
  steps: null,
  callsWasted: null,
  onlySupportCases: null,
  overlapAgreement: 0.75,
  ...more,
})
const figures = (more: Partial<Answers> = {}, modelCalls = 1): ComparedFigures => ({
  answers: answers(more),
  run: {
    cases: 3,
    failed: 0,
    modelCalls,
    toolCalls: 0,
    totalTokens: 4012,
    maxPromptTokens: 3000,
    toolResultChars: null,
    turns: 0,
    outcomes: [],
    sections: { measured: 3, recall: 0.6, precision: 0.4 },
    records: { measured: 0, recall: null, precision: null },
  },
})
const compared = (
  scoringId: string,
  runId: string,
  agentName: string,
  ragMode: string,
  overall: ComparedFigures,
): ComparedScoring => ({
  scoringId,
  runId,
  agentName,
  ragMode,
  model: 'deepseek-flash',
  overall,
  byQuestionType: [{ questionType: 'MULTI_HOP', figures: overall }],
  byDifficulty: [
    { difficulty: 2, figures: overall },
    { difficulty: 4, figures: overall },
  ],
})

const comparison: EvalComparison = {
  datasetId: 'd1',
  sharedCases: 3,
  scorings: [
    compared('s1', 'r1', 'Support desk', 'NAIVE', figures({ passRate: 0.3 })),
    compared('s2', 'r2', 'Support desk', 'HYBRID', figures({ passRate: 0.3667 })),
    compared(
      's3',
      'r3',
      'Support desk',
      'AGENTIC',
      figures({ passRate: 0.76, toolsUsed: 0.947, steps: 0.989, callsWasted: 0.068 }, 6.4),
    ),
  ],
}

const report = (passRateAllCases: number): EvalScoringReport => ({
  scoringId: 's',
  overall: answers({ passRateAllCases }),
  byQuestionType: [],
  byDifficulty: [],
})

function backend(routes: Record<string, Route> = {}) {
  return fakeApi({
    'GET /agents': [],
    'GET /knowledge-bases': [],
    'GET /chat-sessions': [],
    'GET /rag-modes': RAG_MODES,
    'GET /eval/datasets': [fixtureDataset],
    'GET /eval/datasets/d1/cases': fixtureCases,
    'GET /eval/strategies': ['naive', 'hybrid'],
    'GET /eval/runs?datasetId=d1': [
      agentRun('r1', 'Support desk', 'NAIVE'),
      agentRun('r2', 'Support desk', 'HYBRID'),
      agentRun('r3', 'Support desk', 'AGENTIC'),
      { ...agentRun('r5', 'Support desk', 'AGENTIC'), status: 'RUNNING' },
      completedRun,
    ],
    'GET /eval/runs/r1/scorings': [scoring('s1', 'r1', '2026-12-23T01:00:00')],
    'GET /eval/runs/r2/scorings': [
      scoring('s2', 'r2', '2026-12-23T02:00:00'),
      scoring('s5', 'r2', '2026-12-22T02:00:00'),
    ],
    // A run still running has no scoring to compare; this one would show if it were asked.
    'GET /eval/runs/r5/scorings': [scoring('s9', 'r5', '2026-12-23T05:00:00')],
    'GET /eval/runs/r3/scorings': [
      scoring('s3', 'r3', '2026-12-23T03:00:00'),
      { ...scoring('s4', 'r3', '2026-12-23T04:00:00'), status: 'RUNNING' },
    ],
    'GET /eval/scorings/s1/report': report(0.3),
    'GET /eval/scorings/s2/report': report(0.3667),
    'GET /eval/scorings/s3/report': report(0.6333),
    'GET /eval/scorings/s5/report': report(0.25),
    'GET /eval/scorings/s9/report': report(0.9),
    'GET /eval/comparisons?scorings=s1&scorings=s2&scorings=s3': comparison,
    ...routes,
  })
}

const compare = () => within(screen.getByRole('region', { name: 'Compare scorings' }))

describe("a dataset's page", () => {
  // Scenario: Too few chosen
  it('lists the completed scorings and opens the comparison once two or three are picked', async () => {
    backend()
    renderApp('/evaluation/d1')
    await screen.findByRole('region', { name: 'Compare scorings' })

    const rows = (await compare().findAllByRole('row')).slice(1)
    expect(rows.map((row) => within(row).getAllByRole('cell')[2].textContent)).toEqual([
      'Agentic',
      'Hybrid',
      'Naive',
      'Hybrid',
    ])
    await waitFor(() => expect(within(rows[0]).getAllByRole('cell')[4]).toHaveTextContent('0.63'))

    const button = compare().getByRole('button', { name: 'Compare' })
    expect(button).toBeDisabled()
    expect(compare().getByText('Pick two or three scorings to compare.')).toBeInTheDocument()
    await userEvent.click(within(rows[2]).getByRole('checkbox'))
    expect(compare().getByRole('button', { name: 'Compare' })).toBeDisabled()
    expect(compare().getByText('Pick two or three scorings to compare.')).toBeInTheDocument()

    await userEvent.click(within(rows[1]).getByRole('checkbox'))
    await userEvent.click(within(rows[0]).getByRole('checkbox'))
    await userEvent.click(within(rows[3]).getByRole('checkbox'))
    expect(compare().getByRole('button', { name: 'Compare' })).toBeDisabled()
    expect(compare().getByText('Pick at most three scorings.')).toBeInTheDocument()

    await userEvent.click(within(rows[3]).getByRole('checkbox'))
    expect(compare().queryByText(/^Pick (two|at most)/)).toBeNull()
    await userEvent.click(compare().getByRole('button', { name: 'Compare 3 scorings' }))

    expect(
      await screen.findByRole('heading', {
        level: 1,
        name: 'Comparing 3 scorings of fixture-2026.1',
      }),
    ).toBeInTheDocument()
  })
})

describe('the comparison page', () => {
  // Scenario: Comparing three scorings
  it('shows the scorings side by side with the shared cases, and the trajectories not measured', async () => {
    backend()
    renderApp('/evaluation/compare?scorings=s1,s2,s3')
    await screen.findByRole('heading', { level: 1, name: 'Comparing 3 scorings of fixture-2026.1' })

    const shared = screen.getByText('Shared cases', { selector: 'dt' }).nextElementSibling
    expect(shared).toHaveTextContent('3')
    const table = within(screen.getByRole('region', { name: 'All shared cases' }))
    expect(table.getAllByRole('columnheader').map((header) => header.textContent)).toEqual([
      'Figure',
      'Support desk, Naive',
      'Support desk, Hybrid',
      'Support desk, Agentic',
    ])
    const cells = (label: string) =>
      within(table.getByRole('rowheader', { name: label }).closest('tr')!)
        .getAllByRole('cell')
        .map((cell) => cell.textContent)
    expect(cells('Pass rate')).toEqual(['0.30', '0.37', '0.76'])
    expect(cells('Steps')).toEqual(['not measured', 'not measured', '0.99'])
    expect(cells('Model calls')).toEqual(['1.00', '1.00', '6.40'])
    expect(cells('Tokens')).toEqual(['4,012', '4,012', '4,012'])

    const bold = (label: string) =>
      within(table.getByRole('rowheader', { name: label }).closest('tr')!)
        .getAllByRole('cell')
        .map((cell) => cell.classList.contains('font-semibold'))
    expect(bold('Pass rate')).toEqual([false, false, true])
    expect(bold('Model calls')).toEqual([true, true, false])
    expect(bold('Tokens')).toEqual([false, false, false])

    await userEvent.click(table.getByRole('button', { name: '▾ Trajectory' }))
    expect(table.queryByRole('rowheader', { name: 'Steps' })).toBeNull()

    const bars = within(screen.getByRole('region', { name: 'By question type and difficulty' }))
    expect(bars.getByRole('group', { name: 'Multi-hop' })).toHaveTextContent('0.76')
    await userEvent.click(bars.getByRole('button', { name: 'By difficulty' }))
    expect(
      bars
        .getAllByRole('group', { name: /^Difficulty/ })
        .map((group) => group.getAttribute('aria-label')),
    ).toEqual(['Difficulty 2', 'Difficulty 4'])
    await userEvent.selectOptions(bars.getByRole('combobox', { name: 'Figure' }), 'Steps')
    expect(bars.getByRole('group', { name: 'Difficulty 2' })).toHaveTextContent(
      /not measured.*not measured.*0\.99/,
    )
  })

  it('reads a missing Agentic figure as a dash, and tells scorings of one agent and mode apart', async () => {
    const waiting = compared('s3', 'r3', 'Support desk', 'AGENTIC', figures({ passRate: 0.5 }))
    const rerun = compared('s6', 'r6', 'Support desk', 'AGENTIC', figures({ passRate: 0.6 }))
    backend({
      'GET /eval/comparisons?scorings=s3&scorings=s6': {
        datasetId: 'd1',
        sharedCases: 3,
        scorings: [waiting, { ...rerun, model: 'qwen3.8-flash' }],
      },
    })
    renderApp('/evaluation/compare?scorings=s3,s6')
    await screen.findByRole('heading', { level: 1, name: /Comparing 2 scorings/ })

    const table = within(screen.getByRole('region', { name: 'All shared cases' }))
    expect(table.getAllByRole('columnheader').map((header) => header.textContent)).toEqual([
      'Figure',
      'Support desk, Agentic, deepseek-flash',
      'Support desk, Agentic, qwen3.8-flash',
    ])
    expect(
      within(table.getByRole('rowheader', { name: 'Steps' }).closest('tr')!)
        .getAllByRole('cell')
        .map((cell) => cell.textContent),
    ).toEqual(['–', '–'])
  })

  it('numbers two scorings that share agent, mode and model', async () => {
    const one = compared('s3', 'r3', 'Support desk', 'AGENTIC', figures())
    backend({
      'GET /eval/comparisons?scorings=s3&scorings=s7': {
        datasetId: 'd1',
        sharedCases: 3,
        scorings: [one, { ...one, scoringId: 's7', runId: 'r7' }],
      },
    })
    renderApp('/evaluation/compare?scorings=s3,s7')
    const table = within(await screen.findByRole('region', { name: 'All shared cases' }))

    expect(table.getAllByRole('columnheader').map((header) => header.textContent)).toEqual([
      'Figure',
      'Support desk, Agentic, deepseek-flash, scoring 1',
      'Support desk, Agentic, deepseek-flash, scoring 2',
    ])
  })

  // Scenario: A comparison that is refused
  it("shows the refusal's message, with nothing to try again", async () => {
    backend({
      'GET /eval/comparisons?scorings=s1&scorings=s9': () => {
        throw { code: 400, message: 'The scorings are of different datasets.' }
      },
    })
    renderApp('/evaluation/compare?scorings=s1,s9')

    expect(await screen.findByRole('alert')).toHaveTextContent(
      "Couldn't load the comparison. The scorings are of different datasets.",
    )
    expect(screen.queryByRole('button', { name: 'Try again' })).toBeNull()
  })

  it('offers to try again for a scoring not completed yet', async () => {
    backend({
      'GET /eval/comparisons?scorings=s1&scorings=s2': () => {
        throw {
          code: 409,
          message: 'The scoring s2 is running; only completed scorings are compared.',
        }
      },
    })
    renderApp('/evaluation/compare?scorings=s1,s2')

    expect(await screen.findByRole('button', { name: 'Try again' })).toBeInTheDocument()
  })

  it('bolds values that tie as they are shown', async () => {
    backend({
      'GET /eval/comparisons?scorings=s1&scorings=s2': {
        datasetId: 'd1',
        sharedCases: 3,
        scorings: [
          compared('s1', 'r1', 'Support desk', 'NAIVE', figures({ passRate: 0.8333 })),
          compared('s2', 'r2', 'Support desk', 'HYBRID', figures({ passRate: 0.8334 })),
        ],
      },
    })
    renderApp('/evaluation/compare?scorings=s1,s2')
    const table = within(await screen.findByRole('region', { name: 'All shared cases' }))

    const row = within(table.getByRole('rowheader', { name: 'Pass rate' }).closest('tr')!)
    expect(row.getAllByRole('cell').map((cell) => cell.textContent)).toEqual(['0.83', '0.83'])
    expect(
      row.getAllByRole('cell').map((cell) => cell.classList.contains('font-semibold')),
    ).toEqual([false, false])
  })

  it('judges ties on the shown text, for whole counts and for halves', async () => {
    const run = figures().run
    backend({
      'GET /eval/comparisons?scorings=s1&scorings=s2': {
        datasetId: 'd1',
        sharedCases: 3,
        scorings: [
          compared('s1', 'r1', 'Support desk', 'NAIVE', {
            ...figures({ passRate: 0.835 }),
            run: { ...run, totalTokens: 3650.4 },
          }),
          compared('s2', 'r2', 'Support desk', 'HYBRID', {
            ...figures({ passRate: 0.83 }),
            run: { ...run, totalTokens: 3650.3 },
          }),
        ],
      },
    })
    renderApp('/evaluation/compare?scorings=s1,s2')
    const table = within(await screen.findByRole('region', { name: 'All shared cases' }))
    const cells = (label: string) =>
      within(table.getByRole('rowheader', { name: label }).closest('tr')!).getAllByRole('cell')

    expect(cells('Pass rate').map((cell) => cell.textContent)).toEqual(['0.83', '0.83'])
    expect(cells('Tokens').map((cell) => cell.textContent)).toEqual(['3,650', '3,650'])
    for (const label of ['Pass rate', 'Tokens']) {
      expect(cells(label).map((cell) => cell.classList.contains('font-semibold'))).toEqual([
        false,
        false,
      ])
    }
  })

  it('bolds the lower of two counts over a thousand', async () => {
    const run = figures().run
    backend({
      'GET /eval/comparisons?scorings=s1&scorings=s2': {
        datasetId: 'd1',
        sharedCases: 3,
        scorings: [
          compared('s1', 'r1', 'Support desk', 'NAIVE', {
            ...figures(),
            run: { ...run, totalTokens: 3650 },
          }),
          compared('s2', 'r2', 'Support desk', 'AGENTIC', {
            ...figures(),
            run: { ...run, totalTokens: 1147375 },
          }),
        ],
      },
    })
    renderApp('/evaluation/compare?scorings=s1,s2')
    const table = within(await screen.findByRole('region', { name: 'All shared cases' }))
    const cells = within(
      table.getByRole('rowheader', { name: 'Tokens' }).closest('tr')!,
    ).getAllByRole('cell')

    expect(cells.map((cell) => cell.textContent)).toEqual(['3,650', '1,147,375'])
    expect(cells.map((cell) => cell.classList.contains('font-semibold'))).toEqual([true, false])
  })

  it('offers to try again when the server could not answer', async () => {
    backend({
      'GET /eval/comparisons?scorings=s1&scorings=s2': () => {
        throw { code: 500, message: 'Boom' }
      },
    })
    renderApp('/evaluation/compare?scorings=s1,s2')

    expect(await screen.findByRole('button', { name: 'Try again' })).toBeInTheDocument()
  })
})
