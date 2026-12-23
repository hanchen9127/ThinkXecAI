import { cx } from '../../utils/cx'

const HEAD = 'border-b border-line px-3 py-2 align-bottom font-medium'
const CELL = 'border-b border-hairline px-3 py-2.5 text-right font-mono text-xs'

export interface BarRow {
  label: string
  /** The row over all cases, shown strongest. */
  overall?: boolean
  /** The first row of a new group, ruled off from the rows above it. */
  rule?: boolean
}

export interface BarColumn<R extends BarRow> {
  label: string
  text: (row: R) => string
  /** The bar's share of its track, 0 to 1; null for no value. A column without it is only a count. */
  bar?: (row: R) => number | null
}

/**
 * Figures by question type: every column as numbers, and bars in the one whose heading is chosen
 * (element 12 D, and an Agentic run's figures).
 */
export default function BarTable<R extends BarRow>({
  rows,
  columns,
  barred,
  onBar,
}: {
  rows: R[]
  columns: BarColumn<R>[]
  /** The label of the column with the bars. */
  barred: string
  onBar: (label: string) => void
}) {
  return (
    <table className="w-full border-separate border-spacing-0 overflow-hidden rounded-ui border border-line bg-surface text-sm">
      <thead>
        <tr className="text-left text-muted">
          <th className={HEAD}>Type</th>
          {columns.map(({ label, bar }) => {
            const on = label === barred
            return (
              <th
                key={label}
                className={cx(HEAD, on ? 'w-1/3 border-b-2 border-b-ink' : 'text-right')}
              >
                {bar ? (
                  <button
                    type="button"
                    aria-pressed={on}
                    onClick={() => onBar(label)}
                    className={cx(
                      'cursor-pointer border-0 bg-transparent p-0',
                      on
                        ? 'text-left font-semibold text-ink'
                        : 'text-right font-medium text-muted hover:text-ink',
                    )}
                  >
                    {label}
                  </button>
                ) : (
                  label
                )}
              </th>
            )
          })}
        </tr>
      </thead>
      <tbody>
        {rows.map((row) => (
          <tr
            key={row.label}
            className={cx(row.overall && 'font-semibold', row.rule && '*:border-t *:border-t-line')}
          >
            <th
              scope="row"
              className={cx(
                'border-b border-hairline px-3 py-2.5 text-left',
                row.overall ? 'font-semibold' : 'font-normal',
              )}
            >
              {row.label}
            </th>
            {columns.map(({ label, text, bar }) => {
              if (label !== barred || !bar) {
                return (
                  <td key={label} className={CELL}>
                    {text(row)}
                  </td>
                )
              }
              const share = bar(row)
              return (
                <td key={label} className="border-b border-hairline px-3 py-2.5">
                  <div className="flex items-center gap-2">
                    {/* The numbers take one width, so the tracks do too and the bars compare. */}
                    <div
                      aria-hidden="true"
                      className={cx('h-2 flex-1', share !== null && 'bg-hairline')}
                    >
                      <div
                        className={cx('h-2', row.overall ? 'bg-ink' : 'bg-muted')}
                        style={{ width: `${(share ?? 0) * 100}%` }}
                      />
                    </div>
                    <span className="min-w-13 text-right font-mono text-xs">{text(row)}</span>
                  </div>
                </td>
              )
            })}
          </tr>
        ))}
      </tbody>
    </table>
  )
}
