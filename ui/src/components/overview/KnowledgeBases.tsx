import { useState } from 'react'
import { Link } from 'react-router'
import { type Overview } from '../../api/api'
import { cx } from '../../utils/cx'
import { CARD, HEAD, LINK } from './overviewStyles'
import { Empty } from './OverviewParts'

type BarColumn = 'documents' | 'sections'

export default function KnowledgeBases({ kbs }: { kbs: Overview['knowledgeBases'] }) {
  const [bars, setBars] = useState<BarColumn>()
  if (kbs.total === 0) {
    return (
      <Empty>
        No knowledge bases yet.{' '}
        <Link to="/knowledge-base" className="font-medium text-ink">
          Make a knowledge base
        </Link>
      </Empty>
    )
  }
  const largest = (column: BarColumn) => Math.max(1, ...kbs.items.map((kb) => kb[column]))
  const header = (column: BarColumn, text: string) => (
    <th className="py-1 pr-2 text-right font-medium">
      <button
        type="button"
        aria-pressed={bars === column}
        onClick={() => setBars(bars === column ? undefined : column)}
        className={cx(
          'cursor-pointer border-0 bg-transparent p-0 underline underline-offset-2',
          bars === column ? 'font-semibold text-ink' : 'text-ink',
        )}
      >
        {text}
      </button>
    </th>
  )
  const cell = (column: BarColumn, value: number) =>
    bars === column ? (
      <td className="py-1 pr-2">
        <div className="flex items-center gap-1.5">
          <span className="h-2 min-w-0 flex-1 overflow-hidden rounded-xs bg-hairline">
            <span
              data-testid="kb-bar"
              className="block h-full bg-muted"
              style={{ width: `${(value / largest(column)) * 100}%` }}
            />
          </span>
          <span className="w-13 shrink-0 text-right tabular-nums">
            {value.toLocaleString('en')}
          </span>
        </div>
      </td>
    ) : (
      <td className="py-1 pr-2 text-right tabular-nums">
        {value === 0 ? <span className="text-muted">none</span> : value.toLocaleString('en')}
      </td>
    )
  return (
    <section aria-labelledby="overview-kbs" className={CARD}>
      <h2 id="overview-kbs" className={HEAD}>
        Knowledge bases
        <Link to="/knowledge-base" className={cx(LINK, 'text-base font-normal')}>
          Manage
        </Link>
      </h2>
      <table className="mt-2 w-full border-collapse text-base">
        <thead className="border-b border-line text-left text-muted">
          <tr>
            <th className="py-1 pr-2 font-medium">Name</th>
            {header('documents', 'Documents')}
            {header('sections', 'Sections')}
          </tr>
        </thead>
        <tbody>
          {kbs.items.map((kb) => (
            <tr key={kb.id} className="border-b border-hairline">
              <td className="py-1 pr-2">
                <Link to={`/knowledge-base/${kb.id}`} className={LINK}>
                  {kb.name}
                </Link>
              </td>
              {cell('documents', kb.documents)}
              {cell('sections', kb.sections)}
            </tr>
          ))}
        </tbody>
      </table>
      {bars === undefined && (
        <p className="m-0 mt-1.5 text-sm text-muted">
          Press Documents or Sections to compare them as bars.
        </p>
      )}
    </section>
  )
}
