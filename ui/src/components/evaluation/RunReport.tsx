import { useState } from 'react'
import type { EvalMeans, EvalRunReport } from '../../api/api'
import BarTable, { type BarColumn, type BarRow } from './BarTable'
import { METRICS, QUESTION_TYPES, formatMetric } from './evaluation'

type KReport = EvalRunReport['strategies'][number]['byK'][number]
type Row = BarRow & { means: EvalMeans }

const COLUMNS: BarColumn<Row>[] = [
  { label: 'Measured', text: ({ means }) => String(means.measured) },
  { label: 'Not measured', text: ({ means }) => String(means.notMeasured) },
  ...METRICS.map(({ name, label }) => ({
    label,
    text: ({ means }: Row) => formatMetric(means.metrics?.[name]),
    bar: ({ means }: Row) => means.metrics?.[name] ?? null,
  })),
]

/**
 * The means by question type at one strategy and k (element 12 D): one table with every metric, and
 * bars in the column of the metric whose heading is chosen (recall at first).
 */
export default function RunReport({ report, agentic }: { report: KReport; agentic: boolean }) {
  const [barred, setBarred] = useState('Recall')
  const rows: Row[] = [
    { label: 'All cases', means: report.overall, overall: true },
    ...report.byQuestionType.map((type) => ({
      label: QUESTION_TYPES[type.questionType],
      means: type,
    })),
  ]
  const notMeasured = report.overall.notMeasured

  return (
    <div className="flex flex-col gap-2">
      <BarTable rows={rows} columns={COLUMNS} barred={barred} onBar={setBarred} />
      {agentic && (
        <p className="m-0 text-xs text-muted">
          Sections are ranked in the order the agent first retrieved them.
        </p>
      )}
      {notMeasured > 0 && (
        <p className="m-0 text-xs text-muted">
          {notMeasured === 1
            ? '1 case was not measured: none of its evidence aligned.'
            : `${notMeasured} cases were not measured: none of their evidence aligned.`}
        </p>
      )}
    </div>
  )
}
