import { useState } from 'react'
import type { EvalRunReport } from '../../api/api'
import { cx } from '../../utils/cx'
import BarTable, { type BarColumn, type BarRow } from './BarTable'
import { OUTCOMES, QUESTION_TYPES, formatCount, formatMetric } from './evaluation'

type Report = NonNullable<EvalRunReport['agentic']>
type Figures = Report['overall']
type Row = BarRow & { figures: Figures }
type Column = BarColumn<Row>

const VIEWS = ['Outcomes', 'Cost', 'Evidence'] as const
type View = (typeof VIEWS)[number]

/** The column each view shows as bars at first. */
const FIRST_BARRED: Record<View, string> = {
  Outcomes: 'Answered',
  Cost: 'Total tokens',
  Evidence: 'Section recall',
}

/**
 * How an agent run's cases ended, what they cost, and what they found (ADR 097, 100), one view at a
 * time; each view keeps its own column of bars. Cost starts with the mean turns played with the
 * simulated user (element 2 A). None of it depends on k.
 */
export default function AgenticReport({ report }: { report: Report }) {
  const [view, setView] = useState<View>('Outcomes')
  const [barred, setBarred] = useState(FIRST_BARRED)
  const rows: Row[] = [
    { label: 'All cases', figures: report.overall, overall: true },
    ...report.byQuestionType.map((type) => ({
      label: QUESTION_TYPES[type.questionType],
      figures: type.figures,
    })),
  ]
  const { failed } = report.overall
  const columns = { Outcomes: OUTCOME_COLUMNS, Cost: costColumns(rows), Evidence: EVIDENCE_COLUMNS }
  const without =
    failed === 0 ? '' : `, without the ${failed === 1 ? 'failed case' : `${failed} failed cases`}`
  const notes: Record<View, string> = {
    Outcomes: "Bars show the share of the row's cases.",
    Cost: `Means per case${without}. Bars are relative to the column's largest value.`,
    Evidence:
      'Means over the measured cases: those that expect sections, or records. Bars run from 0 to 1.',
  }

  return (
    <section aria-labelledby="agentic-heading" className="flex flex-col gap-2.5">
      <div className="flex items-center justify-between">
        <h2 id="agentic-heading" className="m-0 text-lg font-semibold">
          How the cases ran
        </h2>
        <div
          role="group"
          aria-label="Figures"
          className="inline-flex overflow-hidden rounded-ui border border-line bg-surface"
        >
          {VIEWS.map((name) => (
            <button
              key={name}
              type="button"
              aria-pressed={name === view}
              onClick={() => setView(name)}
              className={cx(
                'cursor-pointer border-0 px-3 py-1.5 text-sm',
                name === view ? 'bg-ink text-white' : 'bg-surface text-ink',
              )}
            >
              {name}
            </button>
          ))}
        </div>
      </div>
      <BarTable
        rows={rows}
        columns={columns[view]}
        barred={barred[view]}
        onBar={(label) => setBarred({ ...barred, [view]: label })}
      />
      <p className="m-0 text-xs text-muted">{notes[view]}</p>
    </section>
  )
}

/** A count of the row's cases, its bar their share of them. */
function caseCount(label: string, count: (figures: Figures) => number): Column {
  return {
    label,
    text: ({ figures }) => String(count(figures)),
    bar: ({ figures }) => (figures.cases === 0 ? null : count(figures) / figures.cases),
  }
}

const OUTCOME_COLUMNS: Column[] = [
  { label: 'Cases', text: ({ figures }) => String(figures.cases) },
  caseCount(OUTCOMES.FAILED, (figures) => figures.failed),
  ...(['ANSWERED', 'TERMINATED', 'ASKED_USER', 'MAX_STEPS', 'MODEL_CALLS'] as const).map(
    (outcome) =>
      caseCount(
        OUTCOMES[outcome],
        (figures) => figures.outcomes.find((o) => o.outcome === outcome)?.cases ?? 0,
      ),
  ),
]

const COSTS = [
  { name: 'turns', label: 'Turns', digits: 1 },
  { name: 'modelCalls', label: 'Model calls', digits: 1 },
  { name: 'toolCalls', label: 'Tool calls', digits: 1 },
  { name: 'maxPromptTokens', label: 'Largest prompt', digits: 0 },
  { name: 'totalTokens', label: 'Total tokens', digits: 0 },
  { name: 'toolResultChars', label: 'Characters', digits: 0 },
] as const

function costColumns(rows: Row[]): Column[] {
  return COSTS.map(({ name, label, digits }) => {
    const largest = Math.max(...rows.map(({ figures }) => figures[name] ?? 0))
    return {
      label,
      text: ({ figures }) => formatCount(figures[name], digits),
      bar: ({ figures }) => {
        const value = figures[name]
        return value === null ? null : largest === 0 ? 0 : value / largest
      },
    }
  })
}

const EVIDENCE_COLUMNS: Column[] = (
  [
    ['sections', 'Section'],
    ['records', 'Record'],
  ] as const
).flatMap(([part, name]) => [
  { label: `${name}s measured`, text: ({ figures }: Row) => String(figures[part].measured) },
  ...(['recall', 'precision'] as const).map((metric) => ({
    label: `${name} ${metric}`,
    text: ({ figures }: Row) => formatMetric(figures[part][metric] ?? undefined, 4),
    bar: ({ figures }: Row) => figures[part][metric],
  })),
])
