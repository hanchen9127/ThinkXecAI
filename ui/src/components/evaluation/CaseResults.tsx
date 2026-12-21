import { Fragment, useCallback, useState } from 'react'
import { type ChunkRef, type EvalCaseResult, getEvalRunResults } from '../../api/api'
import { useRemoteData } from '../../hooks/useRemoteData'
import { cx } from '../../utils/cx'
import LoadError from '../LoadError'
import AgenticCase from './AgenticCase'
import { METRICS, QUESTION_TYPES, formatMetric } from './evaluation'

const HEAD = 'border-b border-line px-3 py-2 font-medium'
const CELL = 'border-b border-hairline px-3 py-2.5 align-top'

/**
 * Each case's result at one strategy and k (element 13 A), with Misses only; a case opens to its
 * ranking under its row (element 14 B).
 */
export default function CaseResults({
  runId,
  strategy,
  k,
}: {
  runId: string
  strategy: string
  k: number
}) {
  const [missesOnly, setMissesOnly] = useState(false)
  const [openId, setOpenId] = useState<string>()
  const load = useCallback(
    () => getEvalRunResults(runId, { strategy, k, missesOnly }),
    [runId, strategy, k, missesOnly],
  )
  const { data, error, reload } = useRemoteData(load)
  const cases = data?.cases
  const misses = cases && (missesOnly ? cases.length : cases.filter(isMiss).length)

  return (
    <section aria-labelledby="cases-heading" className="flex flex-col gap-2.5">
      <div className="flex items-center justify-between">
        <h2 id="cases-heading" className="m-0 text-lg font-semibold">
          Cases at k {k}
        </h2>
        <label className="flex cursor-pointer items-center gap-1.5 text-sm">
          <input type="checkbox" checked={missesOnly} onChange={() => setMissesOnly(!missesOnly)} />
          Misses only {misses !== undefined && <span className="text-muted">({misses})</span>}
        </label>
      </div>
      {error !== undefined ? (
        <LoadError what="the cases' results" error={error} onRetry={reload} />
      ) : !cases ? (
        <p className="m-0 text-muted">Loading the cases' results…</p>
      ) : cases.length === 0 ? (
        <p className="m-0 text-muted">
          {missesOnly
            ? `Every measured case found a relevant section in its top ${k}.`
            : 'No case results.'}
        </p>
      ) : (
        <table className="w-full border-separate border-spacing-0 overflow-hidden rounded-ui border border-line bg-surface text-sm">
          <thead>
            <tr className="text-left text-muted">
              <th className={cx(HEAD, 'w-px')}>Case</th>
              <th className={HEAD}>Question</th>
              <th className={cx(HEAD, 'w-32')}>Type</th>
              {METRICS.map((metric) => (
                <th key={metric.name} className={cx(HEAD, 'w-16 text-right')}>
                  {metric.label}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {cases.map((c) => {
              const open = c.caseId === openId
              const edge = open && 'border-b-0'
              return (
                <Fragment key={c.caseId}>
                  <tr className={cx(open && 'bg-ground')}>
                    <td className={cx(CELL, 'font-mono text-xs whitespace-nowrap', edge)}>
                      {c.externalId}
                    </td>
                    <td className={cx(CELL, edge)}>
                      <button
                        type="button"
                        aria-expanded={open}
                        onClick={() => setOpenId(open ? undefined : c.caseId)}
                        className={cx(
                          'cursor-pointer border-0 bg-transparent p-0 text-left text-ink hover:underline',
                          open && 'font-medium',
                        )}
                      >
                        {c.question}
                      </button>
                      {c.agentic?.outcome === 'FAILED' && (
                        <span className="ml-2 rounded-xs border border-danger/30 px-1.5 text-xs text-danger">
                          Failed
                        </span>
                      )}
                    </td>
                    <td className={cx(CELL, 'text-muted', edge)}>
                      {QUESTION_TYPES[c.questionType]}
                    </td>
                    {METRICS.map((metric) => {
                      const value = c.metrics?.[metric.name]
                      return (
                        <td
                          key={metric.name}
                          className={cx(
                            CELL,
                            'text-right font-mono text-xs',
                            !c.measured && 'text-muted',
                            value === 0 && 'text-danger',
                            edge,
                          )}
                        >
                          {c.measured ? formatMetric(value, 2) : 'n/a'}
                        </td>
                      )
                    })}
                  </tr>
                  {open && (
                    <tr className="bg-ground">
                      <td
                        colSpan={3 + METRICS.length}
                        className="border-b border-hairline px-3 pt-1 pb-4"
                      >
                        {c.agentic ? (
                          <AgenticCase run={c.agentic}>
                            <Ranking result={c} k={k} />
                          </AgenticCase>
                        ) : (
                          <div className="pl-24">
                            <Ranking result={c} k={k} />
                          </div>
                        )}
                      </td>
                    </tr>
                  )}
                </Fragment>
              )
            })}
          </tbody>
        </table>
      )}
    </section>
  )
}

function isMiss(c: EvalCaseResult): boolean {
  return c.measured && c.metrics?.recall === 0
}

/**
 * The top k in rank order with the relevant ones marked, then each relevant section that was not in
 * the top k (element 14 B).
 */
function Ranking({ result, k }: { result: EvalCaseResult; k: number }) {
  const missed = result.relevant.filter((section) => section.rank === null)
  const failed = result.agentic?.outcome === 'FAILED'
  return (
    <section
      aria-label={`Ranking of ${result.externalId}`}
      className="flex flex-col gap-1.5 text-sm"
    >
      {result.ranked.length === 0 && (
        <p className="m-0 text-muted">
          {failed ? 'No ranking: a failed case is not measured.' : 'No sections were retrieved.'}
        </p>
      )}
      {!result.measured && !failed && (
        <p className="m-0 text-muted">Not measured: none of this case's evidence aligned.</p>
      )}
      <ol aria-label={`Top ${k}`} className="m-0 flex list-none flex-col gap-1.5 p-0">
        {result.ranked.map((section) => (
          <li
            key={section.rank}
            className={cx(
              'flex items-baseline gap-2',
              section.relevant && '-mx-1.5 rounded-ui border border-line bg-surface px-1.5 py-1',
            )}
          >
            <span
              className={cx('w-7 shrink-0 font-mono text-xs', !section.relevant && 'text-muted')}
            >
              {section.rank}
            </span>
            <SectionName chunk={section.chunk} strong={section.relevant} />
            {section.relevant && (
              <span className="ml-auto rounded-xs border border-line px-1.5 text-xs text-muted">
                Relevant
              </span>
            )}
          </li>
        ))}
      </ol>
      {missed.length > 0 && (
        <ul
          aria-label="Relevant, not found"
          className="m-0 mt-0.5 flex list-none flex-col gap-1.5 border-t border-dashed border-line p-0 pt-2"
        >
          {missed.map((section) => (
            <li key={section.chunk.chunkId} className="flex items-baseline gap-2">
              <span aria-hidden="true" className="w-7 shrink-0 font-mono text-xs text-danger">
                –
              </span>
              <SectionName chunk={section.chunk} />
              <span className="ml-auto shrink-0 rounded-xs border border-danger/30 px-1.5 text-xs whitespace-nowrap text-danger">
                Relevant, not in the top {k}
              </span>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

function SectionName({ chunk, strong = false }: { chunk: ChunkRef; strong?: boolean }) {
  if (chunk.documentName === null) {
    return <span className="text-muted">A section no longer stored</span>
  }
  return (
    <span className="min-w-0">
      <span className={cx(strong && 'font-medium')}>{chunk.title ?? 'Untitled section'}</span>{' '}
      <span className="text-muted">
        in {chunk.documentName}, {chunk.kbName}
      </span>
    </span>
  )
}
