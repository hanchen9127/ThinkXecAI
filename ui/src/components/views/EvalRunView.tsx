import { Button } from 'antd'
import { useCallback, useState } from 'react'
import { Link, useParams } from 'react-router'
import { type EvalRun, getEvalRun, getEvalRunReport, stopEvalRun } from '../../api/api'
import { ApiError, path } from '../../api/http'
import { useEvalDatasets } from '../../hooks/useEvalDatasets'
import { useRagModes } from '../../hooks/useRagModes'
import { laterState, usePolling } from '../../hooks/usePolling'
import { useRemoteData } from '../../hooks/useRemoteData'
import { COLUMN } from '../../layout/column'
import { cx } from '../../utils/cx'
import { errorMessage } from '../../utils/text'
import { formatApiTimestamp } from '../../utils/time'
import AgenticReport from '../evaluation/AgenticReport'
import CaseResults from '../evaluation/CaseResults'
import { RUN_STATUSES, describeFilters, describeStrategies } from '../evaluation/evaluation'
import RunReport from '../evaluation/RunReport'
import RunScorings from '../evaluation/RunScorings'
import LoadError from '../LoadError'

/** `/evaluation/run/:runId`: what a run measured, its progress, and its results. */
export default function EvalRunView() {
  const { runId } = useParams()
  const load = useCallback(() => getEvalRun(runId!), [runId])
  const { data, error, reload } = useRemoteData(load)

  if (!data) {
    const notFound = error instanceof ApiError && error.code === 404
    return (
      <div className={cx(COLUMN, 'flex flex-col gap-3 py-9')}>
        {notFound ? (
          <>
            <h1 className="m-0 text-xl font-semibold">Run not found</h1>
            <Link to="/evaluation" className="text-ink underline">
              Back to evaluation
            </Link>
          </>
        ) : error !== undefined ? (
          <LoadError what="the run" error={error} onRetry={reload} />
        ) : (
          <p className="m-0 text-muted">Loading the run…</p>
        )}
      </div>
    )
  }
  // A new page per run: its polling, choices, and opened cases belong to one.
  return <RunPage key={data.id} first={data} />
}

function RunPage({ first }: { first: EvalRun }) {
  // The run as this page last read it: first loaded, then from each poll or the stop.
  const [run, setRun] = useState(first)
  const [stopping, setStopping] = useState(false)
  const [stopError, setStopError] = useState<string>()
  const running = run.status === 'RUNNING'

  usePolling(
    () =>
      getEvalRun(run.id).then(
        (next) => setRun((current) => laterState(current, next)),
        () => {}, // the next poll tries again
      ),
    running,
    2000,
  )

  const stop = () => {
    setStopping(true)
    setStopError(undefined)
    stopEvalRun(run.id)
      .then(
        (next) => setRun((current) => laterState(current, next)),
        (error: unknown) => setStopError(errorMessage(error)),
      )
      .finally(() => setStopping(false))
  }

  return (
    <div className={cx(COLUMN, 'flex flex-col gap-7 py-9')}>
      <RunHeader run={run} onStop={stop} stopping={stopping} />
      {stopError !== undefined && (
        <p role="alert" className="m-0 text-danger">
          Couldn't stop the run. {stopError}
        </p>
      )}
      {running && (
        <p className="m-0 text-muted">
          The report and each case's results appear when the run completes or is stopped. This page
          checks every 2 seconds.
        </p>
      )}
      {run.status === 'FAILED' && (
        <section
          aria-label="Why the run failed"
          className="flex flex-col gap-1.5 rounded-ui border border-danger/30 bg-danger-wash px-6 py-4.5"
        >
          <h2 className="m-0 text-base font-semibold text-danger">The run failed</h2>
          <p className="m-0 text-sm">{run.reason}</p>
          <p className="m-0 text-xs text-muted">A failed run has no report.</p>
        </section>
      )}
      {(run.status === 'COMPLETED' || run.status === 'STOPPED') && <RunResults run={run} />}
      {run.status === 'COMPLETED' && run.kind === 'AGENT' && <RunScorings runId={run.id} />}
    </div>
  )
}

/**
 * Element 10 A: title, Stop while running, the progress, an Agentic run's agent as a row of facts,
 * and one line of what the run used.
 */
function RunHeader({
  run,
  onStop,
  stopping,
}: {
  run: EvalRun
  onStop: () => void
  stopping: boolean
}) {
  const { datasets } = useEvalDatasets()
  const dataset = datasets.find((d) => d.id === run.datasetId)
  const running = run.status === 'RUNNING'
  const finished = run.finishedAt ? `, finished ${formatApiTimestamp(run.finishedAt)}` : ''
  const identity = run.embeddingIdentity
  const done = `${run.casesDone} of ${run.casesTotal} cases`

  return (
    <header className="flex flex-col gap-3">
      <div className="flex items-start justify-between gap-6">
        <div className="flex flex-col gap-1">
          <h1 className="m-0 text-xl font-semibold">
            Run of{' '}
            {dataset ? (
              <Link to={path`/evaluation/${dataset.id}`} className="text-ink underline">
                {dataset.name}
              </Link>
            ) : (
              'a dataset'
            )}
          </h1>
          <p className="m-0 text-sm text-muted">
            {RUN_STATUSES[run.status]}, started {formatApiTimestamp(run.startedAt)}
            {finished}
            {running ? '' : `. ${done}.`}
          </p>
        </div>
        {running && (
          <Button onClick={onStop} loading={stopping}>
            Stop
          </Button>
        )}
      </div>
      {running && (
        <div className="flex flex-col gap-1.5">
          <progress
            aria-label="Cases done"
            value={run.casesDone}
            max={Math.max(run.casesTotal, 1)}
            className="run-progress h-1.5 w-full"
          />
          <span className="text-sm">{done}</span>
        </div>
      )}
      {run.agent && <AgentFacts agent={run.agent} />}
      <p
        className={cx(
          'm-0 text-sm leading-relaxed text-muted',
          !run.agent && 'border-t border-line pt-3',
        )}
      >
        {run.releaseId && (
          <>
            Release <span className="font-mono text-xs">{run.releaseId}</span>.{' '}
          </>
        )}
        {run.strategies.length === 1 ? 'Strategy' : 'Strategies'}{' '}
        <span className="font-mono text-xs">{describeStrategies(run)}</span> at k{' '}
        <span className="font-mono text-xs">{run.kValues.join(', ')}</span>; filters:{' '}
        {describeFilters(run.filters).toLowerCase()}.
        {identity && (
          <>
            {' '}
            Embedded with{' '}
            <span className="font-mono text-xs">
              {[identity.provider, identity.model, identity.dimensions].filter(Boolean).join(' / ')}
            </span>
          </>
        )}
        {run.knowledgeBases && run.knowledgeBases.length > 0 && (
          <>
            , over {run.knowledgeBases.map((kb) => `${kb.kbName} (${kb.chunks} chunks)`).join(', ')}
          </>
        )}
        {identity || run.knowledgeBases ? '.' : ''}
      </p>
    </header>
  )
}

/** The agent as it was when the run started, its mode first; it may have been changed or deleted since. */
function AgentFacts({ agent }: { agent: NonNullable<EvalRun['agent']> }) {
  const mode = useRagModes().find(agent.ragMode)
  const facts: [string, string][] = [
    ['Mode', mode?.label ?? agent.ragMode],
    ['Agent', agent.name],
    ['Model', agent.model],
    ['Tool packs', agent.toolPacks.join(', ') || 'None'],
    // A fixed pipeline (Naive, Hybrid) answers with one model call and calls no tools.
    ['Model calls a case', agent.maxModelCalls === null ? 'One' : `at most ${agent.maxModelCalls}`],
    ['Tool calls a case', agent.maxToolCalls === null ? 'None' : `at most ${agent.maxToolCalls}`],
  ]
  return (
    <dl className="m-0 grid grid-cols-6 gap-3 border-t border-line pt-3">
      {facts.map(([label, value]) => (
        <div key={label} className="flex flex-col-reverse justify-end">
          <dt className="text-xs text-muted">{label}</dt>
          <dd className="m-0 text-base font-semibold break-words">{value}</dd>
        </div>
      ))}
    </dl>
  )
}

/** An agent run's own figures, the switch (element 11 A), the report by question type, and each case's results. */
function RunResults({ run }: { run: EvalRun }) {
  const load = useCallback(() => getEvalRunReport(run.id), [run.id])
  const report = useRemoteData(load)
  const [strategy, setStrategy] = useState(run.strategies[0])
  const [k, setK] = useState(run.kValues[0])

  const byK = report.data?.strategies
    .find((s) => s.strategy === strategy)
    ?.byK.find((r) => r.k === k)

  return (
    <>
      {report.data?.agentic && <AgenticReport report={report.data.agentic} />}
      <div className="flex items-center gap-5 text-sm">
        {/* An agent run has one strategy, its agent's mode. */}
        {run.kind === 'RETRIEVAL' && (
          <label className="flex items-center gap-2">
            <span className="text-muted">Strategy</span>
            <select
              value={strategy}
              onChange={(event) => setStrategy(event.target.value)}
              className="rounded-ui border border-field bg-surface px-2 py-1.5 font-mono text-xs text-ink"
            >
              {run.strategies.map((s) => (
                <option key={s}>{s}</option>
              ))}
            </select>
          </label>
        )}
        <div role="group" aria-label="k" className="flex items-center gap-2">
          <span aria-hidden="true" className="text-muted">
            k
          </span>
          <span className="inline-flex overflow-hidden rounded-ui border border-line bg-surface">
            {run.kValues.map((value) => (
              <button
                key={value}
                type="button"
                aria-pressed={value === k}
                onClick={() => setK(value)}
                className={cx(
                  'cursor-pointer border-0 px-3 py-1.5 font-mono text-xs',
                  value === k ? 'bg-ink text-white' : 'bg-surface text-ink',
                )}
              >
                {value}
              </button>
            ))}
          </span>
        </div>
      </div>

      <section aria-labelledby="report-heading" className="flex flex-col gap-2.5">
        <h2 id="report-heading" className="m-0 text-lg font-semibold">
          By question type at k {k}
        </h2>
        {report.error !== undefined ? (
          <LoadError what="the report" error={report.error} onRetry={report.reload} />
        ) : !byK ? (
          <p className="m-0 text-muted">Loading the report…</p>
        ) : (
          <RunReport report={byK} agentic={run.kind === 'AGENT'} />
        )}
      </section>

      <CaseResults runId={run.id} strategy={strategy} k={k} />
    </>
  )
}
