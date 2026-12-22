import { Button } from 'antd'
import { useCallback, useState } from 'react'
import { Link } from 'react-router'
import {
  type EvalScoring,
  getEvalScoringReport,
  listEvalScorings,
  startEvalScoring,
} from '../../api/api'
import { path } from '../../api/http'
import { usePolling } from '../../hooks/usePolling'
import { useRemoteData } from '../../hooks/useRemoteData'
import { cx } from '../../utils/cx'
import { errorMessage } from '../../utils/text'
import { formatApiTimestamp } from '../../utils/time'
import LoadError from '../LoadError'
import CasesProgress from './CasesProgress'
import { SCORING_STATUSES, formatMetric } from './evaluation'

const CELL = 'border-b border-hairline px-3 py-2.5 align-top'
const HEAD = 'border-b border-line px-3 py-2 font-medium'

/**
 * A completed agent run's scorings, latest first, and starting one (element 1 A, ADR 099). Each opens
 * on its own page; while one runs, the list is read again every 2 seconds. A refusal keeps the list.
 */
export default function RunScorings({ runId }: { runId: string }) {
  const load = useCallback(() => listEvalScorings(runId), [runId])
  const scorings = useRemoteData(load)
  const [starting, setStarting] = useState(false)
  const [refusal, setRefusal] = useState<string>()
  const running = scorings.data?.some((scoring) => scoring.status === 'RUNNING') ?? false

  usePolling(() => scorings.reload(), running, 2000)

  const start = () => {
    setStarting(true)
    setRefusal(undefined)
    startEvalScoring(runId)
      .then(
        () => scorings.reload(),
        (error: unknown) => setRefusal(errorMessage(error)),
      )
      .finally(() => setStarting(false))
  }

  return (
    <section aria-labelledby="scorings-heading" className="flex flex-col gap-2.5">
      <div className="flex items-center justify-between">
        <h2 id="scorings-heading" className="m-0 text-lg font-semibold">
          Scorings
        </h2>
        <Button onClick={start} loading={starting}>
          Start a scoring
        </Button>
      </div>
      {refusal !== undefined && (
        <p role="alert" className="m-0 text-danger">
          Couldn't start the scoring. {refusal}
        </p>
      )}
      {scorings.data === undefined ? (
        scorings.error !== undefined ? (
          <LoadError what="the scorings" error={scorings.error} onRetry={scorings.reload} />
        ) : (
          <p className="m-0 text-sm text-muted">Loading the scorings…</p>
        )
      ) : scorings.data.length === 0 ? (
        <p className="m-0 text-sm text-muted">
          Not scored yet. A scoring checks each answer by rule, then lists it for a judge.
        </p>
      ) : (
        <table className="w-full border-separate border-spacing-0 overflow-hidden rounded-ui border border-line bg-surface text-sm">
          <thead>
            <tr className="text-left text-muted">
              <th className={HEAD}>Started</th>
              <th className={HEAD}>Status</th>
              <th className={cx(HEAD, 'text-right')}>Cases</th>
              <th className={cx(HEAD, 'text-right')}>Pass rate</th>
            </tr>
          </thead>
          <tbody>
            {scorings.data.map((scoring) => (
              <ScoringRow key={scoring.id} scoring={scoring} />
            ))}
          </tbody>
        </table>
      )}
    </section>
  )
}

function ScoringRow({ scoring }: { scoring: EvalScoring }) {
  const completed = scoring.status === 'COMPLETED'
  return (
    <tr>
      <td className={CELL}>
        <Link to={path`/evaluation/scoring/${scoring.id}`} className="text-ink underline">
          {formatApiTimestamp(scoring.startedAt)}
        </Link>
      </td>
      <td className={cx(CELL, scoring.status === 'FAILED' && 'text-danger')}>
        {SCORING_STATUSES[scoring.status]}
      </td>
      <td className={cx(CELL, 'text-right font-mono text-xs')}>
        {scoring.status === 'RUNNING' && (
          <CasesProgress
            label="Cases scored"
            done={scoring.casesDone}
            total={scoring.casesTotal}
            className="mr-2 w-30 align-middle"
          />
        )}
        {scoring.casesDone} of {scoring.casesTotal}
      </td>
      <td className={cx(CELL, 'text-right font-mono text-xs')}>
        {completed ? <PassRate scoringId={scoring.id} /> : '–'}
      </td>
    </tr>
  )
}

/** A completed scoring's pass rate over its judged answers, read from its report. */
function PassRate({ scoringId }: { scoringId: string }) {
  const load = useCallback(() => getEvalScoringReport(scoringId), [scoringId])
  const { data } = useRemoteData(load)
  return <>{formatMetric(data?.overall.passRate ?? undefined, 4)}</>
}
