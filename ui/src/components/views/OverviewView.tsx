import { useState } from 'react'
import { Link } from 'react-router'
import { getOverview, type Overview } from '../../api/api'
import { useRagModes } from '../../hooks/useRagModes'
import { useRemoteData } from '../../hooks/useRemoteData'
import { cx } from '../../utils/cx'
import { countLabel } from '../../utils/text'
import { formatApiTimestamp, formatListTime } from '../../utils/time'
import { formatMetric, RUN_STATUSES, SCORING_STATUSES } from '../evaluation/evaluation'
import LoadError from '../LoadError'
import { MODE_BAR, MODE_TAG, QUIET_TAG } from '../overview/modeColours'
import { overviewSteps, type Step } from '../overview/steps'

const CARD = 'rounded-ui border border-line bg-surface px-5.5 py-5'
const HEAD = 'm-0 flex items-baseline justify-between gap-3 text-lg font-semibold'
const LINK = 'text-ink underline-offset-2 hover:underline'

/** A list time, with the full time on hover. */
function When({ at }: { at: string }) {
  return (
    <time dateTime={at} title={formatApiTimestamp(at)}>
      {formatListTime(at)}
    </time>
  )
}

/**
 * `/` (ADR 105, amended): an intro naming the next step beside the latest chats, four number tiles, then the steps
 * as a numbered list beside the agents, knowledge bases and latest evaluation, all from one `GET /api/overview`.
 */
export default function OverviewView() {
  const overview = useRemoteData(getOverview)
  const data = overview.data
  const steps = data && overviewSteps(data)
  return (
    <div className="mx-auto flex w-full max-w-7xl flex-col gap-4.5 px-10 py-8">
      <h1 className="m-0 text-xl font-semibold">ThinkXecAI</h1>
      {overview.error !== undefined && (
        <LoadError what="the overview" error={overview.error} onRetry={overview.reload} />
      )}
      {overview.loading && !data && <p className="m-0 text-muted">Loading the overview…</p>}
      {data && steps && (
        <>
          {/* The intro and the Carry on card share the row's height (ADR 106, amended 2026-12-25). */}
          <div className="grid grid-cols-3 gap-4.5">
            <Intro next={steps.find((step) => step.next)} />
            <Chats chats={data.chats} hasAgents={data.agents.total > 0} />
          </div>
          <Tiles overview={data} />
          <div className="grid grid-cols-2 items-start gap-4.5">
            <WhereToStart steps={steps} />
            <div className="flex min-w-0 flex-col gap-4.5">
              <Agents agents={data.agents} />
              <KnowledgeBases kbs={data.knowledgeBases} />
              <Evaluation evaluation={data.evaluation} />
            </div>
          </div>
        </>
      )}
    </div>
  )
}

/** What the app is for, and one button for the next step; none once every step is done. */
function Intro({ next }: { next: Step | undefined }) {
  const { ragModes, loading } = useRagModes()
  return (
    // The intro sets the band's height; its button sits at the bottom (ADR 106, amended 2026-12-25).
    <section aria-labelledby="overview-intro" className={cx(CARD, 'col-span-2 flex flex-col')}>
      <h2 id="overview-intro" className="m-0 mb-1.5 max-w-3xl text-3xl leading-tight font-semibold">
        Build AI agents you can trust, inspect, and evaluate.
      </h2>
      <p className="m-0 mb-3 text-lg text-ink">
        Grounded in your knowledge. Transparent in execution. Measurable in performance.
      </p>
      <p className="m-0 max-w-3xl text-base leading-relaxed text-muted">
        Explore how different RAG strategies power AI agents. Trace every retrieval, inspect every
        tool call, and benchmark Naive, Hybrid, and Agentic approaches using a consistent evaluation
        framework.
      </p>
      {/* While the modes load, three empty boxes hold their place, so the band does not jump; a load that fails
          leaves them out. */}
      {loading && ragModes.length === 0 && (
        <div
          aria-hidden="true"
          data-testid="mode-placeholders"
          className="mt-4 grid grid-cols-3 gap-2.5"
        >
          {[0, 1, 2].map((index) => (
            <div key={index} className="h-24 rounded-ui border border-line bg-ground" />
          ))}
        </div>
      )}
      {ragModes.length > 0 && (
        <ul aria-label="RAG modes" className="m-0 mt-4 grid list-none grid-cols-3 gap-2.5 p-0">
          {ragModes.map((mode) => (
            <li key={mode.name} className="rounded-ui border border-line px-3 py-2.5">
              <b className="block font-semibold">{mode.label}</b>
              <span className="text-sm text-muted">{mode.description}</span>
            </li>
          ))}
        </ul>
      )}
      {next && (
        <div className="mt-auto pt-4">
          <Link
            to={next.to}
            className="inline-block rounded-ui bg-ink px-4 py-2 text-base font-semibold text-white no-underline hover:bg-ink/90"
          >
            {next.action}
          </Link>
        </div>
      )}
    </section>
  )
}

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

function Tiles({ overview }: { overview: Overview }) {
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

const LANES: Record<Step['lane'], string> = {
  chat: 'Chat',
  evaluate: 'Evaluate, once an agent exists',
}

function WhereToStart({ steps }: { steps: Step[] }) {
  return (
    <section aria-labelledby="where-to-start" className={CARD}>
      <h2 id="where-to-start" className={cx(HEAD, 'mb-1')}>
        Where to start
      </h2>
      {(['chat', 'evaluate'] as const).map((lane) => (
        <div key={lane}>
          <p id={`lane-${lane}`} className="m-0 mt-3 mb-1 text-base text-muted">
            {LANES[lane]}
          </p>
          <ol aria-labelledby={`lane-${lane}`} className="m-0 list-none p-0">
            {steps
              .filter((step) => step.lane === lane)
              .map((step) => (
                <li key={step.id}>
                  <StepRow step={step} number={steps.indexOf(step) + 1} />
                </li>
              ))}
          </ol>
        </div>
      ))}
    </section>
  )
}

function StepRow({ step, number }: { step: Step; number: number }) {
  return (
    <Link
      to={step.to}
      aria-label={`${number}. ${step.title}: ${step.next ? 'do this next' : step.done ? `done, ${step.state}` : step.state}. Opens ${step.opens}.`}
      aria-current={step.next ? 'step' : undefined}
      className={cx(
        '-mx-2.5 flex items-center gap-2.5 rounded-ui border border-transparent px-2.5 py-2.5 text-ink no-underline',
        'transition-colors hover:border-ink hover:bg-ground motion-reduce:transition-none',
        'focus-visible:border-ink focus-visible:bg-ground focus-visible:outline-2 focus-visible:outline-ink',
      )}
    >
      <span className="w-7 shrink-0 text-base text-muted">{number}</span>
      <span className="min-w-0 flex-1">
        <b className="block text-base font-semibold">{step.title}</b>
        <span className="block text-base text-muted">{step.description}</span>
      </span>
      <span
        className={cx(
          'shrink-0 text-sm whitespace-nowrap',
          step.next
            ? 'rounded-full border-2 border-ink px-2.5 py-0.5 font-semibold'
            : step.done
              ? 'text-ink'
              : 'text-muted',
        )}
      >
        {step.next ? 'Do this next' : step.done ? `✓ ${step.state}` : step.state}
      </span>
    </Link>
  )
}

/** A RAG mode's name as the app shows it, or its id when the modes are not loaded. */
function useModeLabel(): (mode: string) => string {
  const { find } = useRagModes()
  return (mode) => find(mode)?.label ?? mode
}

function Empty({ children, className }: { children: React.ReactNode; className?: string }) {
  return (
    <p
      className={cx(
        'm-0 rounded-ui border border-dashed border-line bg-surface px-3 py-2.5 text-base text-muted',
        className,
      )}
    >
      {children}
    </p>
  )
}

function Agents({ agents }: { agents: Overview['agents'] }) {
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

function Chats({ chats, hasAgents }: { chats: Overview['chats']; hasAgents: boolean }) {
  if (chats.recent.length === 0) {
    return (
      // Stretched to the intro's height, the note sits in the middle of the card (ADR 106, amended 2026-12-25).
      <Empty className="flex items-center justify-center text-center">
        {hasAgents ? (
          // One span, so the flex note keeps the space between the sentence and the link.
          <span>
            No chats yet.{' '}
            <Link to="/chat/new" className="font-medium text-ink">
              Start a chat
            </Link>
          </span>
        ) : (
          'No chats yet. A chat needs an agent first.'
        )}
      </Empty>
    )
  }
  const title = (chat: (typeof chats.recent)[number]) => chat.title ?? 'New chat'
  const agent = (chat: (typeof chats.recent)[number]) => chat.agentName ?? 'Deleted agent'
  return (
    <section aria-labelledby="overview-chats" className={cx(CARD, 'flex flex-col')}>
      <h2 id="overview-chats" className={HEAD}>
        Carry on
        <Link to="/chat/new" className={cx(LINK, 'text-base font-normal')}>
          New chat
        </Link>
      </h2>
      {/* Three chats show at once, sharing the card's height, which the intro sets; the rest scroll inside the
          card (ADR 106, amended 2026-12-25). The latest is shaded. With basis-0 the list adds nothing to the row's
          height, so five chats never make the card taller than the intro; min-h-48 keeps three rows readable if
          the intro is short. */}
      <ul
        aria-label="Latest chats"
        className="m-0 mt-2 flex min-h-48 flex-1 basis-0 list-none flex-col overflow-y-auto p-0"
      >
        {chats.recent.map((chat, index) => (
          <li key={chat.id} className="h-1/3 shrink-0 pb-1.5">
            <Link
              to={`/chat/${chat.id}`}
              className={cx(
                'flex h-full flex-col justify-center rounded-ui border border-line px-3 text-ink no-underline hover:border-ink',
                index === 0 && 'bg-ground',
              )}
            >
              <b className="truncate font-semibold" title={title(chat)}>
                {title(chat)}
              </b>
              <span className="truncate text-sm text-muted" title={agent(chat)}>
                {agent(chat)}, <When at={chat.updatedAt} />
              </span>
            </Link>
          </li>
        ))}
      </ul>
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
          bars === column ? 'font-semibold text-ink' : 'text-ink',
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
              className="block h-full bg-muted"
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
        <Link to="/knowledge-base" className={cx(LINK, 'text-base font-normal')}>
          Manage
        </Link>
      </h2>
      <table className="mt-2 w-full border-collapse text-base">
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
        <p className="m-0 mt-1.5 text-sm text-muted">
          Press Documents or Sections to compare them as bars.
        </p>
      )}
    </section>
  )
}

function Evaluation({ evaluation }: { evaluation: Overview['evaluation'] }) {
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
                    pass rate {formatMetric(scoring.passRate ?? undefined)}
                  </Link>
                  <span className="text-muted">
                    , faithfulness {formatMetric(scoring.faithfulness ?? undefined)}, relevancy{' '}
                    {formatMetric(scoring.relevancy ?? undefined)}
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
