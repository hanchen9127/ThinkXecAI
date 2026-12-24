import { useCallback, useMemo, useState } from 'react'
import { Link, useParams } from 'react-router'
import { type EvalDataset, listEvalCases, listEvalRuns, listEvalStrategies } from '../../api/api'
import { useEvalDatasets } from '../../hooks/useEvalDatasets'
import { useRemoteData } from '../../hooks/useRemoteData'
import { COLUMN } from '../../layout/column'
import { cx } from '../../utils/cx'
import { formatApiTimestamp } from '../../utils/time'
import CaseFilters from '../evaluation/CaseFilters'
import CaseTable from '../evaluation/CaseTable'
import CompareScorings from '../evaluation/CompareScorings'
import { NO_FILTERS, SOURCES, filtersForApi, hasFilters } from '../evaluation/evaluation'
import RunForm from '../evaluation/RunForm'
import RunTable from '../evaluation/RunTable'
import LoadError from '../LoadError'

/** `/evaluation/:datasetId`: a dataset, its runs, and its cases. */
export default function EvalDatasetView() {
  const { datasetId } = useParams()
  const { datasets, loading, error, reload } = useEvalDatasets()
  const dataset = datasets.find((d) => d.id === datasetId)

  if (!dataset) {
    return (
      <div className={cx(COLUMN, 'flex flex-col gap-3 py-9')}>
        {loading ? (
          <p className="m-0 text-muted">Loading the dataset…</p>
        ) : error !== undefined ? (
          <LoadError what="the datasets" error={error} onRetry={reload} />
        ) : (
          <>
            <h1 className="m-0 text-xl font-semibold">Dataset not found</h1>
            <Link to="/evaluation" className="text-ink underline">
              Back to evaluation
            </Link>
          </>
        )}
      </div>
    )
  }
  // A new page per dataset: its filters and choices belong to one.
  return <DatasetPage key={dataset.id} dataset={dataset} />
}

function DatasetPage({ dataset }: { dataset: EvalDataset }) {
  const loadRuns = useCallback(() => listEvalRuns(dataset.id), [dataset.id])
  const runs = useRemoteData(loadRuns)
  const strategies = useRemoteData(listEvalStrategies)

  const [choice, setChoice] = useState(NO_FILTERS)
  const filtered = hasFilters(choice)
  const filters = useMemo(() => filtersForApi(choice), [choice])
  // Every case, for the filter counts and the list while no filter is chosen; with a filter, the
  // backend chooses the cases.
  const loadAll = useCallback(() => listEvalCases(dataset.id), [dataset.id])
  const all = useRemoteData(loadAll)
  const loadFiltered = useCallback(() => listEvalCases(dataset.id, filters), [dataset.id, filters])
  const someCases = useRemoteData(filtered ? loadFiltered : null)
  const shown = filtered ? someCases : all

  return (
    <div className={cx(COLUMN, 'flex flex-col gap-8 py-9')}>
      <DatasetHeader dataset={dataset} runs={runs.data?.length} />

      <section aria-labelledby="runs-heading" className="flex flex-col gap-3">
        <h2 id="runs-heading" className="m-0 text-lg font-semibold">
          Runs
        </h2>
        {strategies.error !== undefined ? (
          <LoadError what="the strategies" error={strategies.error} onRetry={strategies.reload} />
        ) : (
          <RunForm
            datasetId={dataset.id}
            strategies={strategies.data ?? []}
            totalCases={dataset.cases}
            filtered={filtered}
            filteredCases={someCases.data?.length}
            filters={filters}
          />
        )}
        {runs.error !== undefined && (
          <LoadError what="the runs" error={runs.error} onRetry={runs.reload} />
        )}
        {runs.data?.length === 0 && <p className="m-0 text-muted">No runs yet.</p>}
        {runs.data && runs.data.length > 0 && <RunTable runs={runs.data} />}
      </section>

      {runs.data && <CompareScorings runs={runs.data} />}

      <section aria-labelledby="cases-heading" className="flex flex-col gap-3">
        <div className="flex items-baseline justify-between">
          <h2 id="cases-heading" className="m-0 text-lg font-semibold">
            Cases
          </h2>
          {shown.data && (
            <span className="text-sm text-muted" aria-live="polite">
              {shown.data.length} of {dataset.cases} cases
            </span>
          )}
        </div>
        {all.error !== undefined ? (
          <LoadError what="the cases" error={all.error} onRetry={all.reload} />
        ) : !all.data ? (
          <p className="m-0 text-muted">Loading the cases…</p>
        ) : (
          <div className="flex items-start gap-5">
            <div className="sticky top-4 w-45 shrink-0">
              <CaseFilters allCases={all.data} choice={choice} onChange={setChoice} />
            </div>
            <div className="min-w-0 flex-1">
              {shown.error !== undefined ? (
                <LoadError what="the cases" error={shown.error} onRetry={shown.reload} />
              ) : !shown.data ? (
                <p className="m-0 text-muted">Loading the cases…</p>
              ) : shown.data.length === 0 ? (
                <p className="m-0 text-muted">No case matches these filters.</p>
              ) : (
                <CaseTable cases={shown.data} />
              )}
            </div>
          </div>
        )}
      </section>
    </div>
  )
}

/** Element 4 B: the name and where it comes from, then four figures. */
function DatasetHeader({ dataset, runs }: { dataset: EvalDataset; runs: number | undefined }) {
  const figures: [string, number | undefined][] = [
    ['Cases', dataset.cases],
    ['Aligned', dataset.alignedCases],
    ['Partial', dataset.partialCases],
    ['Runs', runs],
  ]
  return (
    <header className="flex flex-col gap-4">
      <div className="flex flex-col gap-1">
        <h1 className="m-0 text-xl font-semibold">{dataset.name}</h1>
        <p className="m-0 text-sm text-muted">
          {SOURCES[dataset.source]}
          {dataset.releaseId && (
            <>
              , release <span className="font-mono text-xs">{dataset.releaseId}</span>
            </>
          )}
          , imported {formatApiTimestamp(dataset.createdAt, { dateStyle: 'medium' })}. Runs search{' '}
          {dataset.knowledgeBases.map((kb) => kb.kbName).join(', ') || 'no knowledge base'}.
        </p>
      </div>
      <dl className="m-0 grid grid-cols-4 gap-3 border-t border-line pt-3.5">
        {figures.map(([label, value]) => (
          <div key={label} className="flex flex-col-reverse">
            <dt className="text-xs text-muted">{label}</dt>
            <dd
              className={cx(
                'm-0 text-2xl font-semibold',
                label === 'Partial' && (value ?? 0) > 0 && 'text-danger',
              )}
            >
              {value ?? '–'}
            </dd>
          </div>
        ))}
      </dl>
    </header>
  )
}
