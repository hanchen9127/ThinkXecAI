import { Link } from 'react-router'
import { ApiError } from '../../api/http'
import { COLUMN } from '../../layout/column'
import { cx } from '../../utils/cx'
import LoadError from '../LoadError'

/** What a run's or a scoring's page shows before it has loaded: not found, a load error, or loading. */
export default function PageState({
  what,
  error,
  onRetry,
}: {
  what: 'run' | 'scoring'
  error: unknown
  onRetry: () => void
}) {
  const notFound = error instanceof ApiError && error.code === 404
  const title = what === 'run' ? 'Run' : 'Scoring'
  return (
    <div className={cx(COLUMN, 'flex flex-col gap-3 py-9')}>
      {notFound ? (
        <>
          <h1 className="m-0 text-xl font-semibold">{title} not found</h1>
          <Link to="/evaluation" className="text-ink underline">
            Back to evaluation
          </Link>
        </>
      ) : error !== undefined ? (
        <LoadError what={`the ${what}`} error={error} onRetry={onRetry} />
      ) : (
        <p className="m-0 text-muted">Loading the {what}…</p>
      )}
    </div>
  )
}
