import { useState } from 'react'
import type { EvalScoringReport } from '../../api/api'
import { cx } from '../../utils/cx'
import BarTable, { type BarColumn, type BarRow } from './BarTable'
import { QUESTION_TYPES, formatMetric } from './evaluation'

type Figures = EvalScoringReport['overall']
type Row = BarRow & { figures: Figures }
type Column = BarColumn<Row>

const VIEWS = ['Answers', 'Quality', 'Tool use'] as const
type View = (typeof VIEWS)[number]

const FIRST_BARRED: Record<View, string> = {
  Answers: 'Pass rate',
  Quality: 'Faithfulness',
  'Tool use': 'Steps',
}

const NOTES: Record<View, string> = {
  Answers:
    "Pass rate is over the judged answers; of all cases, over every case. Overlap agreed is how often word overlap matched the final verdict on a required statement. A count's bar is its share of the row's cases.",
  Quality: "Means of each judged answer's share of its claims. Bars run from 0 to 1.",
  'Tool use':
    'Means over the answers that have them; the trajectory of a Naive or Hybrid run is not measured, so it shows a dash.',
}

/**
 * A completed scoring's figures for all cases, each question type and each difficulty (element 2 A,
 * ADR 099; difficulties under a rule, element 4 B, ADR 101), one view at a time like a run's figures;
 * each view keeps its own column of bars. A share not measured shows a dash.
 */
export default function ScoringReport({ report }: { report: EvalScoringReport }) {
  const [view, setView] = useState<View>('Answers')
  const [barred, setBarred] = useState(FIRST_BARRED)
  const rows: Row[] = [
    { label: 'All cases', figures: report.overall, overall: true },
    ...report.byQuestionType.map((type) => ({
      label: QUESTION_TYPES[type.questionType],
      figures: type.figures,
    })),
    ...report.byDifficulty.map((level, index) => ({
      label: `Difficulty ${level.difficulty}`,
      figures: level.figures,
      rule: index === 0,
    })),
  ]
  const columns: Record<View, Column[]> = {
    Answers: ANSWER_COLUMNS,
    Quality: [share('Faithfulness', (f) => f.faithfulness), share('Relevancy', (f) => f.relevancy)],
    'Tool use': [
      share('Tools used', (f) => f.toolsUsed),
      share('Steps', (f) => f.steps),
      share('Wasted calls', (f) => f.callsWasted),
      share('Only support cases', (f) => f.onlySupportCases),
    ],
  }

  return (
    <section aria-labelledby="scoring-report-heading" className="flex flex-col gap-2.5">
      <div className="flex items-center justify-between">
        <h2 id="scoring-report-heading" className="m-0 text-lg font-semibold">
          How the answers scored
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
      <p className="m-0 text-xs text-muted">{NOTES[view]}</p>
    </section>
  )
}

function count(label: string, value: (figures: Figures) => number): Column {
  return {
    label,
    text: ({ figures }) => String(value(figures)),
    bar: ({ figures }) => (figures.cases === 0 ? null : value(figures) / figures.cases),
  }
}

function share(label: string, value: (figures: Figures) => number | null): Column {
  return {
    label,
    text: ({ figures }) => formatMetric(value(figures) ?? undefined),
    bar: ({ figures }) => value(figures),
  }
}

const ANSWER_COLUMNS: Column[] = [
  { label: 'Cases', text: ({ figures }) => String(figures.cases) },
  count('Answered', (f) => f.answered),
  count('Judged', (f) => f.judged),
  count('Passed', (f) => f.passed),
  count('Waiting', (f) => f.waiting),
  share('Pass rate', (f) => f.passRate),
  share('Of all cases', (f) => f.passRateAllCases),
  share('Overlap agreed', (f) => f.overlapAgreement),
]
