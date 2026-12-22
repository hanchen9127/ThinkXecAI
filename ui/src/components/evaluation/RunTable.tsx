import { Link } from 'react-router'
import type { EvalRun } from '../../api/api'
import { path } from '../../api/http'
import { useRagModes } from '../../hooks/useRagModes'
import { cx } from '../../utils/cx'
import { formatApiTimestamp } from '../../utils/time'
import { RUN_STATUSES, describeFilters } from './evaluation'

const CELL = 'border-b border-hairline px-3 py-2.5 align-top'
const HEAD = 'border-b border-line px-3 py-2 font-medium'

/**
 * A dataset's runs, latest first (element 9 A); each start time links to the run's page. An agent run
 * names its agent and the agent's mode.
 */
export default function RunTable({ runs }: { runs: EvalRun[] }) {
  const modes = useRagModes()
  const modeLabel = (name: string) => modes.find(name)?.label ?? name
  return (
    <table className="w-full border-separate border-spacing-0 overflow-hidden rounded-ui border border-line bg-surface text-sm">
      <thead>
        <tr className="text-left text-muted">
          <th className={HEAD}>Started</th>
          <th className={HEAD}>Status</th>
          <th className={HEAD}>Strategies or agent</th>
          <th className={HEAD}>k</th>
          <th className={HEAD}>Filters</th>
          <th className={cx(HEAD, 'text-right')}>Cases</th>
        </tr>
      </thead>
      <tbody>
        {runs.map((run) => (
          <tr key={run.id}>
            <td className={CELL}>
              <Link to={path`/evaluation/run/${run.id}`} className="text-ink underline">
                {formatApiTimestamp(run.startedAt)}
              </Link>
            </td>
            <td className={cx(CELL, run.status === 'FAILED' && 'text-danger')}>
              {RUN_STATUSES[run.status]}
            </td>
            <td className={cx(CELL, !run.agent && 'font-mono text-xs')}>
              {run.agent
                ? `${run.agent.name}, ${modeLabel(run.agent.ragMode)}`
                : run.strategies.join(', ')}
            </td>
            <td className={cx(CELL, 'font-mono text-xs')}>{run.kValues.join(', ')}</td>
            <td
              className={cx(
                CELL,
                run.filters && describeFilters(run.filters) === 'None' && 'text-muted',
              )}
            >
              {describeFilters(run.filters)}
            </td>
            <td className={cx(CELL, 'text-right')}>
              {run.casesDone} of {run.casesTotal} cases
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}
