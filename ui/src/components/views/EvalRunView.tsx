import { useCallback } from 'react'
import { Link, useParams } from 'react-router'
import { getEvalRun } from '../../api/api'
import { ApiError } from '../../api/http'
import { useEvalDatasets } from '../../hooks/useEvalDatasets'
import { useRemoteData } from '../../hooks/useRemoteData'
import { COLUMN } from '../../layout/column'
import { cx } from '../../utils/cx'
import LoadError from '../LoadError'

/** `/evaluation/run/:runId`: what a run measured, its progress, and its results. */
export default function EvalRunView() {
  const { runId } = useParams()
  const load = useCallback(() => getEvalRun(runId!), [runId])
  const { data: run, error, reload } = useRemoteData(load)
  const { datasets } = useEvalDatasets()

  if (!run) {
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
  const dataset = datasets.find((d) => d.id === run.datasetId)
  return (
    <div className={cx(COLUMN, 'flex flex-col gap-7 py-9')}>
      <h1 className="m-0 text-xl font-semibold">Run of {dataset?.name ?? 'a dataset'}</h1>
    </div>
  )
}
