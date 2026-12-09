import { Link, useParams } from 'react-router'
import { useEvalDatasets } from '../../hooks/useEvalDatasets'
import { COLUMN } from '../../layout/column'
import { cx } from '../../utils/cx'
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
  return (
    <div className={cx(COLUMN, 'flex flex-col gap-8 py-9')}>
      <h1 className="m-0 text-xl font-semibold">{dataset.name}</h1>
    </div>
  )
}
