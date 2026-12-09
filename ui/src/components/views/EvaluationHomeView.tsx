import { Button } from 'antd'
import { useState } from 'react'
import {
  type BenchmarkImport,
  getBenchmarkImport,
  listBenchmarkImports,
  startBenchmarkImport,
} from '../../api/api'
import { useEvalDatasets } from '../../hooks/useEvalDatasets'
import { laterState, usePolling } from '../../hooks/usePolling'
import { useRemoteData } from '../../hooks/useRemoteData'
import { COLUMN } from '../../layout/column'
import { cx } from '../../utils/cx'
import { errorMessage } from '../../utils/text'
import { formatApiTimestamp } from '../../utils/time'
import ImportReport from '../evaluation/ImportReport'
import LoadError from '../LoadError'

const CARD = 'rounded-ui border border-line bg-surface px-6 py-5.5'

/**
 * `/evaluation` with no dataset open (element 2 B): Import benchmark, and the latest import. A running
 * import is read again every 2 seconds until it ends; then the dataset list is reloaded.
 */
export default function EvaluationHomeView() {
  const imports = useRemoteData(listBenchmarkImports)
  const { reload: reloadDatasets } = useEvalDatasets()
  // The latest import: from the list, until a start or a poll reads a newer state of it.
  const [read, setLatest] = useState<BenchmarkImport>()
  const [starting, setStarting] = useState(false)
  const [startError, setStartError] = useState<string>()
  const latest = read ?? imports.data?.[0]

  const running = latest?.status === 'RUNNING'
  usePolling(
    () => {
      if (!latest) return
      return getBenchmarkImport(latest.id).then(
        (next) => {
          setLatest((current) => laterState(current, next))
          if (next.status !== 'RUNNING') reloadDatasets()
        },
        () => {}, // the next poll tries again
      )
    },
    running,
    2000,
  )

  const start = () => {
    setStarting(true)
    setStartError(undefined)
    startBenchmarkImport()
      .then(setLatest, (error: unknown) => setStartError(errorMessage(error)))
      .finally(() => setStarting(false))
  }

  return (
    <div className={cx(COLUMN, 'flex flex-col gap-7 py-9')}>
      <div className="flex items-start justify-between gap-6">
        <div className="flex flex-col gap-1.5">
          <h1 className="m-0 text-xl font-semibold">Evaluation</h1>
          <p className="m-0 text-muted">
            Choose a dataset from the list to see its cases and runs, or import the benchmark
            release from the backend's dataset folder.
          </p>
        </div>
        <Button type="primary" onClick={start} loading={starting} disabled={running}>
          Import benchmark
        </Button>
      </div>
      {startError !== undefined && (
        <p role="alert" className="m-0 text-danger">
          Couldn't start the import. {startError}
        </p>
      )}
      {imports.error !== undefined && !latest && (
        <LoadError what="the imports" error={imports.error} onRetry={imports.reload} />
      )}
      {imports.loading && !latest && <p className="m-0 text-muted">Loading the latest import…</p>}
      {!imports.loading && imports.error === undefined && !latest && (
        <p className="m-0 text-muted">Nothing has been imported yet.</p>
      )}
      {latest && <LatestImport latest={latest} />}
    </div>
  )
}

function LatestImport({ latest }: { latest: BenchmarkImport }) {
  const started = formatApiTimestamp(latest.startedAt)
  if (latest.status === 'RUNNING') {
    return (
      <section aria-label="Latest import" className={cx(CARD, 'flex flex-col gap-3.5')}>
        <div className="flex items-baseline justify-between gap-4">
          <h2 className="m-0 text-base font-semibold">
            Importing <span className="font-mono text-sm">{latest.releaseId}</span>
          </h2>
          <span className="text-sm text-muted">Running, started {started}</span>
        </div>
        <div
          role="progressbar"
          aria-label="Import in progress"
          className="indeterminate h-1 overflow-hidden rounded-sm bg-hairline"
        />
        <p className="m-0 text-sm text-muted">
          Documents are being uploaded and their sections embedded. This page checks every 2 seconds
          and shows the report when the import ends.
        </p>
      </section>
    )
  }
  const finished = latest.finishedAt ? `, finished ${formatApiTimestamp(latest.finishedAt)}` : ''
  if (latest.status === 'FAILED') {
    return (
      <section
        aria-label="Latest import"
        className={cx(CARD, 'flex flex-col gap-1.5 border-danger/30 bg-danger-wash')}
      >
        <h2 className="m-0 text-base font-semibold text-danger">
          Import of <span className="font-mono text-sm">{latest.releaseId}</span> failed
        </h2>
        <p className="m-0 text-sm">{latest.reason}</p>
        <p className="m-0 text-xs text-muted">
          Started {started}
          {finished}. Importing again continues from the last finished step.
        </p>
      </section>
    )
  }
  return (
    <section aria-label="Latest import" className={cx(CARD, 'flex flex-col gap-5')}>
      <div className="flex items-baseline justify-between gap-4">
        <h2 className="m-0 text-base font-semibold">
          Latest import: <span className="font-mono text-sm">{latest.releaseId}</span>
        </h2>
        <span className="text-sm text-muted">
          Completed, started {started}
          {finished}
        </span>
      </div>
      {latest.report && <ImportReport report={latest.report} datasetId={latest.datasetId} />}
    </section>
  )
}
