import { useCallback, useState } from 'react'
import { Link, useParams } from 'react-router'
import {
  type EvalScoring,
  getEvalRun,
  getEvalScoring,
  getEvalScoringReport,
  getEvalScoringResults,
  listEvalScoringWaiting,
} from '../../api/api'
import { ApiError, path } from '../../api/http'
import { useEvalDatasets } from '../../hooks/useEvalDatasets'
import { laterState, usePolling } from '../../hooks/usePolling'
import { useRemoteData } from '../../hooks/useRemoteData'
import { COLUMN } from '../../layout/column'
import { cx } from '../../utils/cx'
import { formatApiTimestamp } from '../../utils/time'
import ScoredCases from '../evaluation/ScoredCases'
import ScoringReport from '../evaluation/ScoringReport'
import { SCORING_STATUSES } from '../evaluation/evaluation'
import LoadError from '../LoadError'

/** `/evaluation/scoring/:scoringId`: a scoring's progress, then what waits, its report and its cases. */
export default function EvalScoringView() {
  const { scoringId } = useParams()
  const load = useCallback(() => getEvalScoring(scoringId!), [scoringId])
  const { data, error, reload } = useRemoteData(load)

  if (!data) {
    const notFound = error instanceof ApiError && error.code === 404
    return (
      <div className={cx(COLUMN, 'flex flex-col gap-3 py-9')}>
        {notFound ? (
          <>
            <h1 className="m-0 text-xl font-semibold">Scoring not found</h1>
            <Link to="/evaluation" className="text-ink underline">
              Back to evaluation
            </Link>
          </>
        ) : error !== undefined ? (
          <LoadError what="the scoring" error={error} onRetry={reload} />
        ) : (
          <p className="m-0 text-muted">Loading the scoring…</p>
        )}
      </div>
    )
  }
  return <ScoringPage key={data.id} first={data} />
}

function ScoringPage({ first }: { first: EvalScoring }) {
  const [scoring, setScoring] = useState(first)
  const running = scoring.status === 'RUNNING'

  usePolling(
    () =>
      getEvalScoring(scoring.id).then(
        (next) => setScoring((current) => laterState(current, next)),
        () => {}, // the next poll tries again
      ),
    running,
    2000,
  )

  return (
    <div className={cx(COLUMN, 'flex flex-col gap-7 py-9')}>
      <ScoringHeader scoring={scoring} />
      {running && (
        <p className="m-0 text-muted">
          The report and each case's verdicts appear when the scoring completes. This page checks
          every 2 seconds.
        </p>
      )}
      {(scoring.status === 'FAILED' || scoring.status === 'STOPPED') && (
        <section
          aria-label="Why the scoring ended"
          className={cx(
            'flex flex-col gap-1.5 rounded-ui border px-6 py-4.5',
            scoring.status === 'FAILED'
              ? 'border-danger/30 bg-danger-wash'
              : 'border-line bg-surface',
          )}
        >
          <h2
            className={cx(
              'm-0 text-base font-semibold',
              scoring.status === 'FAILED' && 'text-danger',
            )}
          >
            {scoring.status === 'FAILED' ? 'The scoring failed' : 'The scoring was stopped'}
          </h2>
          {scoring.reason && <p className="m-0 text-sm">{scoring.reason}</p>}
          <p className="m-0 text-xs text-muted">
            It keeps the cases it scored, and has a report once it completes.
          </p>
        </section>
      )}
      {scoring.status === 'COMPLETED' && <ScoringResults scoringId={scoring.id} />}
    </div>
  )
}

function ScoringHeader({ scoring }: { scoring: EvalScoring }) {
  const loadRun = useCallback(() => getEvalRun(scoring.runId), [scoring.runId])
  const run = useRemoteData(loadRun)
  const { datasets } = useEvalDatasets()
  const dataset = datasets.find((d) => d.id === run.data?.datasetId)
  const running = scoring.status === 'RUNNING'
  const finished = scoring.finishedAt ? `, finished ${formatApiTimestamp(scoring.finishedAt)}` : ''
  const done = `${scoring.casesDone} of ${scoring.casesTotal} cases`
  const agent = run.data?.agent?.name

  return (
    <header className="flex flex-col gap-3">
      <div className="flex flex-col gap-1">
        <h1 className="m-0 text-xl font-semibold">
          Scoring of{' '}
          <Link to={path`/evaluation/run/${scoring.runId}`} className="text-ink underline">
            {dataset ? `the run of ${dataset.name}` : 'its run'}
          </Link>
        </h1>
        <p className="m-0 text-sm text-muted">
          {SCORING_STATUSES[scoring.status]}, started {formatApiTimestamp(scoring.startedAt)}
          {finished}
          {running ? '' : `. ${done}.`}
          {agent && ` The run asked ${agent}.`}
        </p>
      </div>
      {running && (
        <div className="flex flex-col gap-1.5">
          <progress
            aria-label="Cases scored"
            value={scoring.casesDone}
            max={Math.max(scoring.casesTotal, 1)}
            className="run-progress h-1.5 w-full"
          />
          <span className="text-sm">{done}</span>
        </div>
      )}
    </header>
  )
}

/** What waits for a judge, then the report and the cases, all read as the verdicts stand now. */
function ScoringResults({ scoringId }: { scoringId: string }) {
  const loadWaiting = useCallback(() => listEvalScoringWaiting(scoringId), [scoringId])
  const loadReport = useCallback(() => getEvalScoringReport(scoringId), [scoringId])
  const loadCases = useCallback(() => getEvalScoringResults(scoringId), [scoringId])
  const waiting = useRemoteData(loadWaiting)
  const report = useRemoteData(loadReport)
  const cases = useRemoteData(loadCases)

  return (
    <>
      {waiting.data ? (
        <p className="m-0 rounded-ui border border-line bg-surface px-4 py-2.5 text-sm">
          {waitingLine(waiting.data)}
        </p>
      ) : (
        waiting.error !== undefined && (
          <LoadError what="what waits" error={waiting.error} onRetry={waiting.reload} />
        )
      )}
      {report.data ? (
        <ScoringReport report={report.data} />
      ) : report.error !== undefined ? (
        <LoadError what="the report" error={report.error} onRetry={report.reload} />
      ) : (
        <p className="m-0 text-muted">Loading the report…</p>
      )}
      {cases.data ? (
        <ScoredCases cases={cases.data} />
      ) : cases.error !== undefined ? (
        <LoadError what="the cases" error={cases.error} onRetry={cases.reload} />
      ) : (
        <p className="m-0 text-muted">Loading the cases…</p>
      )}
    </>
  )
}

function waitingLine(items: { kind: string }[]): string {
  const answers = items.filter((item) => item.kind === 'ANSWER').length
  const disputed = items.length - answers
  if (items.length === 0) return 'Nothing waits for a judge: every answer is judged.'
  const parts = [
    answers > 0 && `${answers} ${answers === 1 ? 'answer' : 'answers'}`,
    disputed > 0 && `${disputed} disputed ${disputed === 1 ? 'statement' : 'statements'}`,
  ].filter(Boolean)
  return `${parts.join(' and ')} ${items.length === 1 ? 'waits' : 'wait'} for a judge.`
}
