import { Fragment, type ReactNode, useState } from 'react'
import type { EvalScoredCase } from '../../api/api'
import { cx } from '../../utils/cx'
import { QUESTION_TYPES, formatMetric } from './evaluation'

const CELL = 'border-b border-hairline px-3 py-2.5 align-top'
const HEAD = 'border-b border-line px-3 py-2 font-medium'

type Share = EvalScoredCase['faithfulness']
type Statement = EvalScoredCase['statements'][number]

/** Whether a case passed, as the list and its strip read it. */
function result(c: EvalScoredCase): { text: string; tone?: 'pass' | 'fail' } {
  if (!c.answered) return { text: 'No answer' }
  if (c.passes === true) return { text: 'Passed', tone: 'pass' }
  if (c.passes === false) return { text: 'Failed', tone: 'fail' }
  return { text: 'Waiting' }
}

/**
 * A completed scoring's cases by external id; opening one shows a strip of its figures, then its
 * statements beside its claims (element 3 A, ADR 099).
 */
export default function ScoredCases({ cases }: { cases: EvalScoredCase[] }) {
  const [opened, setOpened] = useState<string>()
  return (
    <section aria-labelledby="scored-cases-heading" className="flex flex-col gap-2.5">
      <h2 id="scored-cases-heading" className="m-0 text-lg font-semibold">
        Cases
      </h2>
      <table className="w-full border-separate border-spacing-0 overflow-hidden rounded-ui border border-line bg-surface text-sm">
        <thead>
          <tr className="text-left text-muted">
            <th className={HEAD}>Case</th>
            <th className={HEAD}>Question</th>
            <th className={HEAD}>Type</th>
            <th className={HEAD}>Result</th>
            <th className={cx(HEAD, 'text-right')}>Faithfulness</th>
            <th className={cx(HEAD, 'text-right')}>Relevancy</th>
          </tr>
        </thead>
        <tbody>
          {cases.map((c) => {
            const open = opened === c.caseId
            const { text, tone } = result(c)
            const edge = open && 'border-b-0'
            return (
              <Fragment key={c.caseId}>
                <tr className={cx(open && 'bg-ground')}>
                  <td className={cx(CELL, 'font-mono text-xs', edge)}>{c.externalId}</td>
                  <td className={cx(CELL, edge)}>
                    <button
                      type="button"
                      aria-expanded={open}
                      onClick={() => setOpened(open ? undefined : c.caseId)}
                      className={cx(
                        'cursor-pointer border-0 bg-transparent p-0 text-left text-ink',
                        open && 'font-semibold',
                      )}
                    >
                      {c.question}
                    </button>
                  </td>
                  <td className={cx(CELL, 'text-muted', edge)}>{QUESTION_TYPES[c.questionType]}</td>
                  <td
                    className={cx(
                      CELL,
                      tone === 'fail' && 'text-danger',
                      tone === undefined && 'text-muted',
                      edge,
                    )}
                  >
                    {text}
                  </td>
                  <td className={cx(CELL, 'text-right font-mono text-xs', edge)}>
                    {shareOf(c.faithfulness)}
                  </td>
                  <td className={cx(CELL, 'text-right font-mono text-xs', edge)}>
                    {shareOf(c.relevancy)}
                  </td>
                </tr>
                {open && (
                  <tr className="bg-ground">
                    <td colSpan={6} className="border-b border-hairline px-3 pt-1 pb-4">
                      <ScoredCase scored={c} />
                    </td>
                  </tr>
                )}
              </Fragment>
            )
          })}
        </tbody>
      </table>
    </section>
  )
}

function shareOf(value: Share): string {
  return formatMetric(value?.share ?? undefined, 2)
}

/** "4 of 5", or a dash when not measured. */
function countOf(value: Share): string {
  return value === null ? '–' : `${value.counted} of ${value.total}`
}

function ScoredCase({ scored }: { scored: EvalScoredCase }) {
  const { text, tone } = result(scored)
  const figures: [string, string, string | undefined][] = [
    ['Passes', text, tone === 'fail' ? 'text-danger' : undefined],
    ['Faithfulness', countOf(scored.faithfulness), undefined],
    ['Relevancy', countOf(scored.relevancy), undefined],
    ['Tools used', countOf(scored.toolsUsed), undefined],
    ['Steps', countOf(scored.steps), undefined],
    ['Wasted calls', countOf(scored.callsWasted), undefined],
  ]
  return (
    <div className="flex flex-col gap-3 text-sm">
      <dl aria-label="Its scores" className="m-0 grid grid-cols-6 gap-3">
        {figures.map(([label, value, className]) => (
          <div key={label} className="flex flex-col-reverse justify-end">
            <dt className="text-xs text-muted">{label}</dt>
            <dd className={cx('m-0 text-base font-semibold', className)}>{value}</dd>
          </div>
        ))}
      </dl>
      <div className="grid grid-cols-2 gap-7 border-t border-line pt-3">
        <div className="flex flex-col gap-1.5">
          <h3 id={`statements-${scored.caseId}`} className="m-0 text-xs font-normal text-muted">
            Statements
          </h3>
          {!scored.answered ? (
            <p className="m-0 text-muted">Not judged: the run gave no answer.</p>
          ) : scored.statements.length === 0 ? (
            <p className="m-0 text-muted">The case states none.</p>
          ) : (
            <ul
              aria-labelledby={`statements-${scored.caseId}`}
              className="m-0 flex list-none flex-col p-0"
            >
              {scored.statements.map((statement) => (
                <StatementItem
                  key={`${statement.kind}-${statement.position}`}
                  statement={statement}
                />
              ))}
            </ul>
          )}
        </div>
        <div className="flex flex-col gap-1.5">
          <h3 id={`claims-${scored.caseId}`} className="m-0 text-xs font-normal text-muted">
            Claims in the answer
          </h3>
          {scored.claims === null ? (
            <p className="m-0 text-muted">
              {scored.answered ? 'Not judged yet.' : 'None: the run gave no answer.'}
            </p>
          ) : scored.claims.length === 0 ? (
            <p className="m-0 text-muted">The answer makes no claim.</p>
          ) : (
            <ul
              aria-labelledby={`claims-${scored.caseId}`}
              className="m-0 flex list-none flex-col p-0"
            >
              {scored.claims.map((claim, i) => (
                <li
                  key={i}
                  className="flex items-baseline gap-2 border-b border-hairline py-1.5 last:border-b-0"
                >
                  <span className="min-w-0 flex-1">{claim.text}</span>
                  <Mark good={claim.relevant}>{claim.relevant ? 'Relevant' : 'Not relevant'}</Mark>
                  <Mark good={claim.supported}>
                    {claim.supported ? 'Supported' : 'Not supported'}
                  </Mark>
                </li>
              ))}
            </ul>
          )}
        </div>
      </div>
    </div>
  )
}

function StatementItem({ statement }: { statement: Statement }) {
  const required = statement.kind === 'REQUIRED'
  const { holds } = statement
  // A required statement should hold; a forbidden one should not.
  const good = holds === null ? undefined : required ? holds : !holds
  const verdict =
    holds === null
      ? 'Waiting'
      : required
        ? holds
          ? 'Supported'
          : 'Not supported'
        : holds
          ? 'Made'
          : 'Not made'
  return (
    <li className="grid grid-cols-6 gap-x-3 gap-y-0.5 border-b border-hairline py-1.5 last:border-b-0">
      <span className="text-muted">{required ? 'Required' : 'Forbidden'}</span>
      <span className="col-span-5 flex items-baseline gap-2">
        <span className="min-w-0 flex-1">{statement.text}</span>
        <Mark good={good}>{verdict}</Mark>
      </span>
      {holds !== null && (
        <span className="col-span-5 col-start-2 text-muted">
          {statement.reason} Decided by {statement.decidedBy}.
        </span>
      )}
    </li>
  )
}

/** A verdict's tag: good, bad, or still waiting. */
function Mark({ good, children }: { good: boolean | undefined; children: ReactNode }) {
  return (
    <span
      className={cx(
        'shrink-0 rounded-xs border px-1.5 text-xs whitespace-nowrap',
        good === false ? 'border-danger/30 text-danger' : 'border-line text-muted',
      )}
    >
      {children}
    </span>
  )
}
