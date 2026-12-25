import { CheckOutlined } from '@ant-design/icons'
import { useState } from 'react'
import { Link } from 'react-router'
import { getOverview, type Overview } from '../../api/api'
import { useRagModes } from '../../hooks/useRagModes'
import { useRemoteData } from '../../hooks/useRemoteData'
import { cx } from '../../utils/cx'
import { formatApiTimestamp, formatListTime } from '../../utils/time'
import { formatMetric } from '../evaluation/evaluation'
import LoadError from '../LoadError'
import { overviewSteps, type Step } from '../overview/steps'

const CARD = 'rounded-ui border border-line bg-surface px-5 py-4'
const HEAD = 'm-0 flex items-baseline justify-between gap-3 text-base font-semibold'
const LINK = 'text-ink underline-offset-2 hover:underline'

/** A mode's colour, as in the trace: Hybrid and Agentic in their own inks, any other mode quiet. */
const MODE_TAG: Record<string, string> = {
  HYBRID: 'border-think/40 bg-think/8 text-think-ink',
  AGENTIC: 'border-execute/40 bg-execute/8 text-execute-ink',
}
const MODE_BAR: Record<string, string> = { HYBRID: 'bg-think', AGENTIC: 'bg-execute' }
const QUIET_TAG = 'border-line bg-ground text-ink'

/**
 * `/` (ADR 105): where to start, as a flow chart beside four summaries (agents, chats, knowledge bases,
 * the latest evaluation), all read from one `GET /api/overview`.
 */
export default function OverviewView() {
  const overview = useRemoteData(getOverview)
  return (
    <div className="flex flex-col gap-5 px-8 py-9">
      <h1 className="m-0 text-xl font-semibold">Overview</h1>
      {overview.error !== undefined && (
        <LoadError what="the overview" error={overview.error} onRetry={overview.reload} />
      )}
      {overview.loading && !overview.data && (
        <p className="m-0 text-muted">Loading the overview…</p>
      )}
      {overview.data && (
        <div className="flex items-start gap-4">
          <FlowChart steps={overviewSteps(overview.data)} />
          <div className="flex min-w-0 flex-col gap-4">
            <Agents agents={overview.data.agents} />
            <Chats chats={overview.data.chats} hasAgents={overview.data.agents.total > 0} />
            <KnowledgeBases kbs={overview.data.knowledgeBases} />
            <Evaluation evaluation={overview.data.evaluation} />
          </div>
        </div>
      )}
    </div>
  )
}

function FlowChart({ steps }: { steps: Step[] }) {
  const byId = Object.fromEntries(steps.map((step) => [step.id, step])) as Record<Step['id'], Step>
  const down = (
    <span aria-hidden="true" className="block text-center text-field leading-5">
      ↓
    </span>
  )
  const blank = <span />
  // Two lanes running down: chat on the left; evaluation on the right, from the agent's row.
  const rows: [React.ReactNode, React.ReactNode][] = [
    [<StepBox step={byId.kb} />, blank],
    [down, blank],
    [<StepBox step={byId.documents} />, blank],
    [down, blank],
    [<StepBox step={byId.agent} />, <StepBox step={byId.import} />],
    [down, down],
    [<StepBox step={byId.chat} />, <StepBox step={byId.run} note="with an agent" />],
    [blank, down],
    [blank, <StepBox step={byId.score} />],
  ]
  return (
    <section aria-labelledby="where-to-start" className={cx(CARD, 'w-82 shrink-0')}>
      <h2 id="where-to-start" className={cx(HEAD, 'mb-3')}>
        Where to start
      </h2>
      <div className="grid grid-cols-2 gap-x-2.5">
        <p className="m-0 pb-1 text-xs text-muted">Chat</p>
        <p className="m-0 pb-1 text-xs text-muted">Evaluate</p>
        {rows.flatMap(([left, right], i) => [
          <div key={`${i}l`}>{left}</div>,
          <div key={`${i}r`}>{right}</div>,
        ])}
      </div>
      <p className="m-0 mt-3 text-xs text-muted">
        A run asks an agent the benchmark's questions, so evaluating starts once an agent exists.
      </p>
    </section>
  )
}

function StepBox({ step, note }: { step: Step; note?: string }) {
  return (
    <Link
      to={step.to}
      aria-label={`${step.title}: ${step.next ? 'do this next' : step.done ? `done, ${step.state}` : step.state}. Opens ${step.opens}.`}
      aria-current={step.next ? 'step' : undefined}
      className={cx(
        'group relative block rounded-ui border bg-surface px-2.5 py-2 text-sm text-ink no-underline',
        'transition-colors hover:border-think hover:bg-think/5 motion-reduce:transition-none',
        'focus-visible:border-think focus-visible:bg-think/5 focus-visible:outline-2 focus-visible:outline-think',
        step.next ? 'border-2 border-think ring-3 ring-think/15' : 'border-line',
      )}
    >
      <span
        aria-hidden="true"
        className="absolute top-1.5 right-2 text-xs text-think-ink opacity-0 transition-opacity group-hover:opacity-100 group-focus-visible:opacity-100 motion-reduce:transition-none"
      >
        Open {step.opens}
      </span>
      <b className="block font-semibold group-hover:underline group-focus-visible:underline">
        {step.title}
      </b>
      <span
        className={cx(
          'block text-xs',
          step.next ? 'font-medium text-think-ink' : step.done ? 'text-ink' : 'text-muted',
        )}
      >
        {step.done && <CheckOutlined aria-hidden="true" className="mr-1 text-think" />}
        {step.next ? 'Do this next' : step.state}
      </span>
      {note && <span className="block text-xs text-muted">{note}</span>}
    </Link>
  )
}

function Empty({ children }: { children: React.ReactNode }) {
  return (
    <p className="m-0 rounded-ui border border-dashed border-line bg-surface px-3 py-2.5 text-sm text-muted">
      {children}
    </p>
  )
}

function Agents({ agents }: { agents: Overview['agents'] }) {
  const { find } = useRagModes()
  const label = (mode: string) => find(mode)?.label ?? mode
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
  const modes = Object.entries(agents.byMode)
  return (
    <section aria-labelledby="overview-agents" className={CARD}>
      <h2 id="overview-agents" className={HEAD}>
        {agents.total === 1 ? '1 agent' : `${agents.total} agents`}
        <Link to="/agent" className={cx(LINK, 'text-sm font-normal')}>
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
      <p className="m-0 mt-1 mb-2.5 flex flex-wrap gap-x-4 text-xs text-muted">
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
                'inline-flex items-baseline gap-1.5 rounded-full border px-2.5 py-0.5 text-sm no-underline hover:underline',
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

function Chats({ chats, hasAgents }: { chats: Overview['chats']; hasAgents: boolean }) {
  if (chats.recent.length === 0) {
    return (
      <Empty>
        {hasAgents ? (
          <>
            No chats yet.{' '}
            <Link to="/chat/new" className="font-medium text-ink">
              Start a chat
            </Link>
          </>
        ) : (
          'No chats yet. A chat needs an agent first.'
        )}
      </Empty>
    )
  }
  const [latest, ...rest] = chats.recent
  const title = (chat: (typeof chats.recent)[number]) => chat.title ?? 'New chat'
  const agent = (chat: (typeof chats.recent)[number]) => chat.agentName ?? 'Deleted agent'
  return (
    <section aria-labelledby="overview-chats" className={CARD}>
      <h2 id="overview-chats" className={HEAD}>
        Carry on
        <Link to="/chat/new" className={cx(LINK, 'text-sm font-normal')}>
          New chat
        </Link>
      </h2>
      <Link
        to={`/chat/${latest.id}`}
        className="mt-2 block rounded-ui border border-line bg-ground px-3 py-2 text-ink no-underline hover:border-think"
      >
        <b className="block font-semibold">{title(latest)}</b>
        <span className="text-xs text-muted">
          {agent(latest)},{' '}
          <time dateTime={latest.updatedAt} title={formatApiTimestamp(latest.updatedAt)}>
            {formatListTime(latest.updatedAt)}
          </time>
        </span>
      </Link>
      {rest.length > 0 && (
        <ul className="m-0 mt-2 flex list-none flex-col gap-0.5 p-0 text-sm">
          {rest.map((chat) => (
            <li key={chat.id}>
              <Link to={`/chat/${chat.id}`} className={LINK}>
                {title(chat)}
              </Link>{' '}
              <span className="text-xs text-muted">
                {agent(chat)},{' '}
                <time dateTime={chat.updatedAt} title={formatApiTimestamp(chat.updatedAt)}>
                  {formatListTime(chat.updatedAt)}
                </time>
              </span>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

type BarColumn = 'documents' | 'sections'

function KnowledgeBases({ kbs }: { kbs: Overview['knowledgeBases'] }) {
  const [bars, setBars] = useState<BarColumn>()
  if (kbs.total === 0) {
    return (
      <Empty>
        No knowledge bases yet.{' '}
        <Link to="/knowledge-base" className="font-medium text-ink">
          Make a knowledge base
        </Link>
      </Empty>
    )
  }
  const largest = (column: BarColumn) => Math.max(1, ...kbs.items.map((kb) => kb[column]))
  const header = (column: BarColumn, text: string) => (
    <th className="py-1 pr-2 text-right font-medium">
      <button
        type="button"
        aria-pressed={bars === column}
        onClick={() => setBars(bars === column ? undefined : column)}
        className={cx(
          'cursor-pointer border-0 bg-transparent p-0 underline underline-offset-2',
          bars === column ? 'font-semibold text-ink' : 'text-think-ink',
        )}
      >
        {text}
      </button>
    </th>
  )
  const cell = (column: BarColumn, value: number) =>
    bars === column ? (
      <td className="py-1 pr-2">
        <div className="flex items-center gap-1.5">
          <span className="h-2 min-w-0 flex-1 overflow-hidden rounded-xs bg-hairline">
            <span
              data-testid="kb-bar"
              className="block h-full bg-think"
              style={{ width: `${(value / largest(column)) * 100}%` }}
            />
          </span>
          <span className="w-13 shrink-0 text-right tabular-nums">
            {value.toLocaleString('en')}
          </span>
        </div>
      </td>
    ) : (
      <td className="py-1 pr-2 text-right tabular-nums">
        {value === 0 ? <span className="text-muted">none</span> : value.toLocaleString('en')}
      </td>
    )
  return (
    <section aria-labelledby="overview-kbs" className={CARD}>
      <h2 id="overview-kbs" className={HEAD}>
        Knowledge bases
        <Link to="/knowledge-base" className={cx(LINK, 'text-sm font-normal')}>
          Manage
        </Link>
      </h2>
      <table className="mt-2 w-full border-collapse text-sm">
        <thead className="border-b border-line text-left text-muted">
          <tr>
            <th className="py-1 pr-2 font-medium">Name</th>
            {header('documents', 'Documents')}
            {header('sections', 'Sections')}
          </tr>
        </thead>
        <tbody>
          {kbs.items.map((kb) => (
            <tr key={kb.id} className="border-b border-hairline">
              <td className="py-1 pr-2">
                <Link to={`/knowledge-base/${kb.id}`} className={LINK}>
                  {kb.name}
                </Link>
              </td>
              {cell('documents', kb.documents)}
              {cell('sections', kb.sections)}
            </tr>
          ))}
        </tbody>
      </table>
      {bars === undefined && (
        <p className="m-0 mt-1.5 text-xs text-muted">
          Press Documents or Sections to compare them as bars.
        </p>
      )}
    </section>
  )
}

function Evaluation({ evaluation }: { evaluation: Overview['evaluation'] }) {
  const { find } = useRagModes()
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
  const status = (value: string) => value.charAt(0) + value.slice(1).toLowerCase()
  const when = (at: string) => (
    <time dateTime={at} title={formatApiTimestamp(at)}>
      {formatListTime(at)}
    </time>
  )
  return (
    <section aria-labelledby="overview-evaluation" className={CARD}>
      <h2 id="overview-evaluation" className={HEAD}>
        Latest evaluation
        <Link to="/evaluation/compare" className={cx(LINK, 'text-sm font-normal')}>
          Compare scorings
        </Link>
      </h2>
      <table className="mt-2 w-full border-collapse text-sm">
        <tbody>
          <tr className="border-b border-hairline">
            <th scope="row" className="py-1 pr-3 text-left font-semibold">
              Run
            </th>
            <td className="py-1 pr-3">
              <Link to={`/evaluation/run/${run.id}`} className={LINK}>
                {run.agentName ?? 'Retrieval run'}
              </Link>
              {run.ragMode && (
                <span className="text-muted"> {find(run.ragMode)?.label ?? run.ragMode}</span>
              )}
              <span className="text-muted">, {run.datasetName}</span>
            </td>
            <td className="py-1 pr-3">
              {status(run.status)}, {run.casesDone} of {run.casesTotal}
            </td>
            <td className="py-1 text-right text-xs text-muted">{when(run.startedAt)}</td>
          </tr>
          <tr className="border-b border-hairline">
            <th scope="row" className="py-1 pr-3 text-left font-semibold">
              Scoring
            </th>
            {scoring ? (
              <>
                <td className="py-1 pr-3">
                  <Link to={`/evaluation/scoring/${scoring.id}`} className={LINK}>
                    pass rate {formatMetric(scoring.passRate ?? undefined)}
                  </Link>
                  <span className="text-muted">
                    , faithfulness {formatMetric(scoring.faithfulness ?? undefined)}, relevancy{' '}
                    {formatMetric(scoring.relevancy ?? undefined)}
                  </span>
                </td>
                <td className="py-1 pr-3">
                  {status(scoring.status)}, {scoring.casesDone} of {scoring.casesTotal}
                </td>
                <td className="py-1 text-right text-xs text-muted">{when(scoring.startedAt)}</td>
              </>
            ) : (
              <td colSpan={3} className="py-1 text-muted">
                Not scored
              </td>
            )}
          </tr>
        </tbody>
      </table>
    </section>
  )
}
