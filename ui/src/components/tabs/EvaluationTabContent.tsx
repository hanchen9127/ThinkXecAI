import { useCallback } from 'react'
import { Link, matchPath, useLocation } from 'react-router'
import { type EvalDataset, getEvalRun } from '../../api/api'
import { path } from '../../api/http'
import { useEvalDatasets } from '../../hooks/useEvalDatasets'
import { useRemoteData } from '../../hooks/useRemoteData'
import { cx } from '../../utils/cx'
import { countLabel } from '../../utils/text'
import LoadError from '../LoadError'
import TabHeading from './TabHeading'

/** The dataset list (element 1 A): each name, and its source and number of cases on a quiet line. */
export default function EvaluationTabContent() {
  const { datasets, loading, error, reload } = useEvalDatasets()
  const openId = useOpenDatasetId()

  return (
    <section aria-label="Evaluation" className="flex flex-col gap-5">
      <TabHeading title="Datasets" />
      {error !== undefined && <LoadError what="the datasets" error={error} onRetry={reload} />}
      {loading && datasets.length === 0 && <p className="m-0 text-muted">Loading datasets…</p>}
      {!loading && error === undefined && datasets.length === 0 && (
        <p className="m-0 text-muted">No datasets yet.</p>
      )}
      {datasets.length > 0 && (
        <ul className="m-0 list-none p-0">
          {datasets.map((dataset) => (
            <DatasetItem key={dataset.id} dataset={dataset} open={dataset.id === openId} />
          ))}
        </ul>
      )}
    </section>
  )
}

/** The dataset whose page is open, or whose run is: a run's page marks the run's dataset. */
function useOpenDatasetId(): string | undefined {
  const { pathname } = useLocation()
  const runId = matchPath('/evaluation/run/:runId', pathname)?.params.runId
  const datasetId = runId
    ? undefined
    : matchPath('/evaluation/:datasetId', pathname)?.params.datasetId
  const loadRun = useCallback(() => getEvalRun(runId!), [runId])
  const { data: run } = useRemoteData(runId ? loadRun : null)
  return datasetId ?? run?.datasetId
}

const SOURCES: Record<EvalDataset['source'], string> = { BENCHMARK: 'Benchmark', MANUAL: 'Manual' }

function DatasetItem({ dataset, open }: { dataset: EvalDataset; open: boolean }) {
  return (
    <li
      className={cx(
        'border-b border-hairline py-3.5 pl-3 transition active:scale-98',
        open ? 'bg-ground' : 'hover:bg-ground',
      )}
    >
      <Link
        to={path`/evaluation/${dataset.id}`}
        aria-current={open ? 'page' : undefined}
        className={cx('block text-ink no-underline hover:underline', open && 'font-semibold')}
      >
        {dataset.name}
      </Link>
      <p className="m-0 text-xs text-muted">
        {SOURCES[dataset.source]}, {countLabel(dataset.cases, 'case', 'cases')}
      </p>
    </li>
  )
}
