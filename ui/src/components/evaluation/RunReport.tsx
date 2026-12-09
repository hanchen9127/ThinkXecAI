import { useState } from 'react'
import type { EvalMeans, EvalRunReport } from '../../api/api'
import { cx } from '../../utils/cx'
import { METRICS, type MetricName, QUESTION_TYPES, formatMetric } from './evaluation'

type KReport = EvalRunReport['strategies'][number]['byK'][number]

const HEAD = 'border-b border-line px-3 py-2 font-medium'
const CELL = 'border-b border-hairline px-3 py-2.5 text-right font-mono text-xs'

/**
 * The means by question type at one strategy and k (element 12 D): one table with every metric, and
 * bars in the column of the metric whose heading is chosen (recall at first).
 */
export default function RunReport({ report }: { report: KReport }) {
  const [barred, setBarred] = useState<MetricName>('recall')
  const rows: { label: string; means: EvalMeans; overall?: boolean }[] = [
    { label: 'All cases', means: report.overall, overall: true },
    ...report.byQuestionType.map((type) => ({
      label: QUESTION_TYPES[type.questionType],
      means: type,
    })),
  ]
  const notMeasured = report.overall.notMeasured

  return (
    <div className="flex flex-col gap-2">
      <table className="w-full border-separate border-spacing-0 overflow-hidden rounded-ui border border-line bg-surface text-sm">
        <thead>
          <tr className="text-left text-muted">
            <th className={HEAD}>Type</th>
            <th className={cx(HEAD, 'text-right')}>Measured</th>
            <th className={cx(HEAD, 'text-right')}>Not measured</th>
            {METRICS.map((metric) => (
              <th
                key={metric.name}
                className={cx(
                  HEAD,
                  metric.name === barred ? 'w-1/3 border-b-2 border-b-ink' : 'text-right',
                )}
              >
                <button
                  type="button"
                  aria-pressed={metric.name === barred}
                  onClick={() => setBarred(metric.name)}
                  className={cx(
                    'cursor-pointer border-0 bg-transparent p-0 font-medium',
                    metric.name === barred ? 'font-semibold text-ink' : 'text-muted hover:text-ink',
                  )}
                >
                  {metric.label}
                </button>
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={row.label} className={cx(row.overall && 'font-semibold')}>
              <th
                scope="row"
                className={cx(
                  'border-b border-hairline px-3 py-2.5 text-left',
                  row.overall ? 'font-semibold' : 'font-normal',
                )}
              >
                {row.label}
              </th>
              <td className={CELL}>{row.means.measured}</td>
              <td className={CELL}>{row.means.notMeasured}</td>
              {METRICS.map((metric) => {
                const value = row.means.metrics?.[metric.name]
                if (metric.name !== barred) {
                  return (
                    <td key={metric.name} className={CELL}>
                      {formatMetric(value, 4)}
                    </td>
                  )
                }
                return (
                  <td key={metric.name} className="border-b border-hairline px-3 py-2.5">
                    <div className="flex items-center gap-2">
                      <div aria-hidden="true" className="h-2 flex-1 bg-hairline">
                        <div
                          className={cx('h-2', row.overall ? 'bg-ink' : 'bg-muted')}
                          style={{ width: `${(value ?? 0) * 100}%` }}
                        />
                      </div>
                      <span className="font-mono text-xs">{formatMetric(value, 4)}</span>
                    </div>
                  </td>
                )
              })}
            </tr>
          ))}
        </tbody>
      </table>
      {notMeasured > 0 && (
        <p className="m-0 text-xs text-muted">
          {notMeasured === 1 ? '1 case was' : `${notMeasured} cases were`} not measured: none of
          their evidence aligned.
        </p>
      )}
    </div>
  )
}
