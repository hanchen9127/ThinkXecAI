import { Link } from 'react-router'
import { type Overview } from '../../api/api'
import { cx } from '../../utils/cx'
import { countLabel } from '../../utils/text'
import { MODE_BAR, MODE_TAG, QUIET_TAG } from './modeColours'
import { CARD, HEAD, LINK } from './overviewStyles'
import useModeLabel from './useModeLabel'
import { Empty } from './OverviewParts'

export default function Agents({ agents }: { agents: Overview['agents'] }) {
  const label = useModeLabel()
  if (agents.total === 0) {
    return (
      <Empty>
        No agents yet.{' '}
        <Link to="/agent" className="font-medium text-ink">
          Make an agent
        </Link>
      </Empty>
    )
  }
  // Modes with no agents are left out, as on the Agents tile.
  const modes = Object.entries(agents.byMode).filter(([, count]) => count > 0)
  return (
    <section aria-labelledby="overview-agents" className={CARD}>
      <h2 id="overview-agents" className={HEAD}>
        {countLabel(agents.total, 'agent', 'agents')}
        <Link to="/agent" className={cx(LINK, 'text-base font-normal')}>
          Manage
        </Link>
      </h2>
      <div
        role="img"
        aria-label="Agents by mode"
        className="mt-2 flex h-3 overflow-hidden rounded-xs bg-hairline"
      >
        {modes.map(([mode, count]) => (
          <span
            key={mode}
            className={cx('block h-full', MODE_BAR[mode] ?? 'bg-field')}
            style={{ width: `${(count / agents.total) * 100}%` }}
          />
        ))}
      </div>
      <p className="m-0 mt-1 mb-2.5 flex flex-wrap gap-x-4 text-sm text-muted">
        {modes.map(([mode, count]) => (
          <span key={mode}>
            {label(mode)} {count}
          </span>
        ))}
      </p>
      <ul className="m-0 flex list-none flex-wrap gap-1.5 p-0">
        {agents.items.map((agent) => (
          <li key={agent.id}>
            <Link
              to={`/agent/${agent.id}`}
              className={cx(
                'inline-flex items-baseline gap-1.5 rounded-full border px-2.5 py-0.5 text-base no-underline hover:underline',
                MODE_TAG[agent.ragMode] ?? QUIET_TAG,
              )}
            >
              {agent.name} <span className="text-label opacity-80">{label(agent.ragMode)}</span>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  )
}
