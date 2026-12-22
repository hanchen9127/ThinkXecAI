import type { ReactNode } from 'react'
import { Link } from 'react-router'
import type { EvalCaseResult } from '../../api/api'
import { path } from '../../api/http'
import { OUTCOMES, formatCount, formatMetric } from './evaluation'

type AgentCase = NonNullable<EvalCaseResult['agentic']>

/**
 * An opened case of an agent run: a strip of figures, then its ranking (`children`) beside its
 * records and the link to its trace. "Ended" says after how many turns with the simulated user, when
 * it played any (element 3 B).
 */
export default function AgenticCase({ run, children }: { run: AgentCase; children: ReactNode }) {
  const figures: [string, string][] = [
    ['Ended', ended(run)],
    ['Model calls', formatCount(run.modelCalls)],
    ['Tool calls', formatCount(run.toolCalls)],
    ['Total tokens', formatCount(run.totalTokens)],
    ['Largest prompt', formatCount(run.maxPromptTokens)],
    ['Section recall / precision', scores(run.sections)],
    ['Record recall / precision', scores(run.records)],
  ]
  const returned = new Set(run.returnedRecords.map((record) => record.id))
  const missed = run.expectedRecords.filter((id) => !returned.has(id))

  return (
    <div className="flex flex-col gap-3 text-sm">
      <dl aria-label="The agent's run" className="m-0 grid grid-cols-7 gap-3">
        {figures.map(([label, value]) => (
          <div key={label} className="flex flex-col-reverse justify-end">
            <dt className="text-xs text-muted">{label}</dt>
            <dd className="m-0 text-base font-semibold">{value}</dd>
          </div>
        ))}
      </dl>
      {run.reason !== null && <p className="m-0 text-danger">The case failed: {run.reason}</p>}
      <div className="flex items-start gap-7 border-t border-line pt-3">
        <div className="min-w-0 flex-1">{children}</div>
        <div className="flex w-65 shrink-0 flex-col gap-2">
          <h3 id="records-heading" className="m-0 text-xs font-normal text-muted">
            Records
          </h3>
          {returned.size + missed.length === 0 ? (
            <p className="m-0 text-muted">None returned, none expected.</p>
          ) : (
            <ul
              aria-labelledby="records-heading"
              className="m-0 flex list-none flex-col gap-1.5 p-0"
            >
              {run.returnedRecords.map((record) => (
                <Record key={record.id} id={record.id}>
                  {record.expected && (
                    <span className="shrink-0 rounded-xs border border-line px-1.5 text-xs text-muted">
                      Expected
                    </span>
                  )}
                </Record>
              ))}
              {missed.map((id) => (
                <Record key={id} id={id}>
                  <span className="shrink-0 rounded-xs border border-danger/30 px-1.5 text-xs text-danger">
                    Expected, not returned
                  </span>
                </Record>
              ))}
            </ul>
          )}
          <p className="m-0 text-muted">
            {formatCount(run.toolResultChars)} characters of tool results
          </p>
          {run.sessionId === null ? (
            <p className="m-0 text-muted">Its trace is no longer stored.</p>
          ) : (
            <Link to={path`/chat/${run.sessionId}`} className="self-start text-ink underline">
              Open its trace
            </Link>
          )}
        </div>
      </div>
    </div>
  )
}

function Record({ id, children }: { id: string; children: ReactNode }) {
  return (
    <li className="flex items-baseline justify-between gap-2">
      <span className="min-w-0 font-mono text-xs break-all">{id}</span>
      {children}
    </li>
  )
}

function ended(run: AgentCase): string {
  const outcome = OUTCOMES[run.outcome]
  return run.turns === 0
    ? outcome
    : `${outcome} after ${run.turns} ${run.turns === 1 ? 'turn' : 'turns'}`
}

function scores(value: AgentCase['sections']): string {
  return value === null
    ? formatMetric(undefined, 2)
    : `${formatMetric(value.recall, 2)} / ${formatMetric(value.precision, 2)}`
}
