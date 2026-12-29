import { Link } from 'react-router'
import { type Overview } from '../../api/api'
import { countLabel } from '../../utils/text'
import { formatListTime } from '../../utils/time'
import useModeLabel from './useModeLabel'

function Tile({
  label,
  count,
  note,
  to,
}: {
  label: string
  count: number
  note: string
  to: string
}) {
  return (
    <Link
      to={to}
      aria-label={`${label}: ${count}, ${note}`}
      className="block rounded-ui border border-line bg-surface px-4.5 py-3.5 text-ink no-underline hover:border-ink"
    >
      <span className="block text-base text-muted">{label}</span>
      <b className="block text-3xl font-semibold">{count}</b>
      <span className="block text-base text-muted">{note}</span>
    </Link>
  )
}

export default function Tiles({ overview }: { overview: Overview }) {
  const modeLabel = useModeLabel()
  const { agents, chats, knowledgeBases, evaluation } = overview
  const modes = Object.entries(agents.byMode)
    .filter(([, count]) => count > 0)
    .map(([mode, count]) => `${modeLabel(mode)} ${count}`)
    .join(', ')
  const sections = knowledgeBases.items.reduce((sum, kb) => sum + kb.sections, 0)
  const latestChat = chats.recent[0]
  const run = evaluation.latestRun
  return (
    <div className="grid grid-cols-4 gap-3.5">
      <Tile
        label="Agents"
        count={agents.total}
        note={agents.total > 0 ? modes : 'None yet'}
        to="/agent"
      />
      <Tile
        label="Chats"
        count={chats.total}
        note={latestChat ? `Latest ${formatListTime(latestChat.updatedAt)}` : 'None yet'}
        to="/chat"
      />
      <Tile
        label="Knowledge bases"
        count={knowledgeBases.total}
        note={
          knowledgeBases.total > 0
            ? `${countLabel(knowledgeBases.documents, 'document', 'documents')}, ${countLabel(sections, 'section', 'sections')}`
            : 'None yet'
        }
        to="/knowledge-base"
      />
      <Tile
        label="Evaluation sets"
        count={evaluation.datasets}
        note={
          run
            ? `Latest run ${formatListTime(run.startedAt)}`
            : evaluation.datasets > 0
              ? 'No runs yet'
              : 'Benchmark not imported'
        }
        to="/evaluation"
      />
    </div>
  )
}
