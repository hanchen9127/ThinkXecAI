import { Link } from 'react-router'
import { type Overview } from '../../api/api'
import { cx } from '../../utils/cx'
import { formatMetric, RUN_STATUSES, SCORING_STATUSES } from '../evaluation/evaluation'
import { CARD, HEAD, LINK } from './overviewStyles'
import useModeLabel from './useModeLabel'
import { When, Empty } from './OverviewParts'

export default function Evaluation({ evaluation }: { evaluation: Overview['evaluation'] }) {
  const modeLabel = useModeLabel()
  const run = evaluation.latestRun
  const scoring = evaluation.latestScoring
  if (!run) {
    return (
      <Empty>
        {evaluation.datasets > 0 ? 'No runs yet.' : 'Nothing evaluated yet.'}{' '}
        <Link to="/evaluation" className="font-medium text-ink">
          {evaluation.datasets > 0 ? 'Start a run' : 'Import the benchmark'}
        </Link>
      </Empty>
    )
  }
  return (
    <section aria-labelledby="overview-evaluation" className={CARD}>
      <h2 id="overview-evaluation" className={HEAD}>
        Latest evaluation
        <Link to={`/evaluation/${run.datasetId}`} className={cx(LINK, 'text-base font-normal')}>
          Compare scorings
        </Link>
      </h2>
      <table className="mt-2 w-full border-collapse text-base">
        <tbody>
          <tr className="border-b border-hairline">
            <th scope="row" className="py-1 pr-3 text-left font-semibold">
              Run
            </th>
            <td className="py-1 pr-3">
              <Link to={`/evaluation/run/${run.id}`} className={LINK}>
                {run.agentName ?? 'Retrieval run'}
              </Link>
              {run.ragMode && <span className="text-muted"> {modeLabel(run.ragMode)}</span>}
              <span className="text-muted">, {run.datasetName}</span>
            </td>
            <td className="py-1">
              <span className="block whitespace-nowrap">
                {RUN_STATUSES[run.status]}, {run.casesDone} of {run.casesTotal}
              </span>
              <span className="block text-sm text-muted">
                <When at={run.startedAt} />
              </span>
            </td>
          </tr>
          <tr className="border-b border-hairline">
            <th scope="row" className="py-1 pr-3 text-left font-semibold">
              Scoring
            </th>
            {scoring ? (
              <>
                <td className="py-1 pr-3">
                  <Link to={`/evaluation/scoring/${scoring.id}`} className={LINK}>
                    pass rate {formatMetric(scoring.passRate)}
                  </Link>
                  <span className="text-muted">
                    , faithfulness {formatMetric(scoring.faithfulness)}, relevancy{' '}
                    {formatMetric(scoring.relevancy)}
                  </span>
                  {scoring.runId !== run.id && (
                    <span className="text-muted">
                      , of{' '}
                      <Link to={`/evaluation/run/${scoring.runId}`} className={LINK}>
                        an earlier run
                      </Link>
                    </span>
                  )}
                </td>
                <td className="py-1">
                  <span className="block whitespace-nowrap">
                    {SCORING_STATUSES[scoring.status]}, {scoring.casesDone} of {scoring.casesTotal}
                  </span>
                  <span className="block text-sm text-muted">
                    <When at={scoring.startedAt} />
                  </span>
                </td>
              </>
            ) : (
              <td colSpan={2} className="py-1 text-muted">
                Not scored
              </td>
            )}
          </tr>
        </tbody>
      </table>
    </section>
  )
}
