import { Button } from 'antd'
import { useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { type Agent, type EvalCaseFilters, startEvalRun } from '../../api/api'
import { path } from '../../api/http'
import { useAgents } from '../../hooks/useAgents'
import { useKnowledgeBaseNames } from '../../hooks/useKnowledgeBaseNames'
import { useRagModes } from '../../hooks/useRagModes'
import { cx } from '../../utils/cx'
import { errorMessage } from '../../utils/text'
import LoadError from '../LoadError'
import { toggleValue } from './evaluation'

const K_VALUES = Array.from({ length: 20 }, (_, i) => i + 1)
const FIRST_K = [3, 5, 10]

type Kind = 'RETRIEVAL' | 'AGENT'
const KINDS: { kind: Kind; label: string; description: string }[] = [
  {
    kind: 'RETRIEVAL',
    label: 'Retrieval',
    description: 'Searches for each question and scores the ranking. Calls no chat model.',
  },
  {
    kind: 'AGENT',
    label: 'Agent',
    description:
      'Asks an agent of any mode each question and scores what it found. Calls its model.',
  },
]

/**
 * Starting a run (element 8 A) of one of two kinds. A retrieval run has every registered strategy and
 * k 3, 5, 10 chosen at first; an agent run takes one agent of any mode, chosen from a list grouped by
 * mode, and the backend sets its strategy and k values (ADR 097, 100). Both start over all cases; "the cases the filters show" sends the
 * case filters as the run's. Starting opens the run's page; a refusal keeps every choice.
 */
export default function RunForm({
  datasetId,
  strategies,
  totalCases,
  filtered,
  filteredCases,
  filters,
}: {
  datasetId: string
  strategies: string[]
  totalCases: number
  /** Whether a case filter is chosen. */
  filtered: boolean
  /** How many cases the case filters show; undefined while they are read. */
  filteredCases: number | undefined
  filters: EvalCaseFilters
}) {
  const navigate = useNavigate()
  const agents = useAgents()
  const [kind, setKind] = useState<Kind>('RETRIEVAL')
  const [chosenAgent, setChosenAgent] = useState<string>()
  // undefined until changed: every registered strategy, which arrive after the page opens.
  const [chosenStrategies, setChosenStrategies] = useState<string[]>()
  const [kValues, setKValues] = useState<number[]>(FIRST_K)
  const [scope, setScope] = useState<'all' | 'filtered'>('all')
  const [starting, setStarting] = useState(false)
  const [refusal, setRefusal] = useState<string>()

  const agentic = kind === 'AGENT'
  const agent = agents.agents.find((a) => a.id === chosenAgent) ?? agents.agents[0]
  const picked = chosenStrategies ?? strategies
  const complete = agentic ? agent !== undefined : picked.length > 0 && kValues.length > 0
  // The chosen filters decide the scope, not their count: a run started while the count is read again
  // would otherwise go over every case.
  const useFilters = scope === 'filtered' && filtered
  const counting = useFilters && filteredCases === undefined

  const start = () => {
    setStarting(true)
    setRefusal(undefined)
    startEvalRun({
      datasetId,
      ...(agentic
        ? { agentId: agent?.id }
        : { strategies: picked, kValues: [...kValues].sort((a, b) => a - b) }),
      ...(useFilters ? filters : {}),
    }).then(
      (run) => navigate(path`/evaluation/run/${run.id}`),
      (error: unknown) => {
        setRefusal(errorMessage(error))
        setStarting(false)
      },
    )
  }

  return (
    <form
      aria-label="New run"
      onSubmit={(event) => {
        event.preventDefault()
        start()
      }}
      className="flex flex-col gap-3 rounded-ui border border-line bg-surface px-5 py-4.5 text-sm"
    >
      <h3 className="m-0 text-base font-semibold">New run</h3>
      <fieldset className="m-0 border-0 p-0">
        <legend className="sr-only">Kind</legend>
        <div className="grid grid-cols-2 gap-3">
          {KINDS.map((option) => {
            const on = option.kind === kind
            return (
              <label
                key={option.kind}
                className={cx(
                  'flex cursor-pointer items-baseline gap-2 rounded-ui border px-3 py-2.5',
                  on ? 'border-ink ring-1 ring-ink ring-inset' : 'border-line',
                )}
              >
                <input
                  type="radio"
                  name="run-kind"
                  checked={on}
                  onChange={() => setKind(option.kind)}
                  aria-labelledby={`kind-${option.kind}`}
                  aria-describedby={`kind-${option.kind}-text`}
                />
                <span className="flex flex-col">
                  <span id={`kind-${option.kind}`} className="font-semibold">
                    {option.label}
                  </span>
                  <span id={`kind-${option.kind}-text`} className="text-muted">
                    {option.description}
                  </span>
                </span>
              </label>
            )
          })}
        </div>
      </fieldset>
      {agentic ? (
        agents.error !== undefined ? (
          <LoadError what="agents" error={agents.error} onRetry={agents.reload} />
        ) : agent ? (
          <AgentChoice agents={agents.agents} agent={agent} onChoose={setChosenAgent} />
        ) : (
          <p className="m-0 text-muted">
            {agents.loading ? (
              'Loading agents…'
            ) : (
              <>
                There is no agent yet.{' '}
                <Link to="/agent" className="text-ink underline">
                  Go to agents
                </Link>
              </>
            )}
          </p>
        )
      ) : (
        <>
          <fieldset className="m-0 flex items-center gap-3 border-0 p-0">
            <legend className="float-left w-24 p-0 text-muted">Strategies</legend>
            {strategies.map((strategy) => (
              <label
                key={strategy}
                className="flex cursor-pointer items-center gap-1.5 font-mono text-xs"
              >
                <input
                  type="checkbox"
                  checked={picked.includes(strategy)}
                  onChange={() => setChosenStrategies(toggleValue(picked, strategy))}
                />
                {strategy}
              </label>
            ))}
          </fieldset>
          <div role="group" aria-labelledby="run-k" className="flex items-center gap-3">
            <span id="run-k" className="w-24 shrink-0 text-muted">
              k
            </span>
            <div className="flex flex-wrap gap-1">
              {K_VALUES.map((k) => {
                const on = kValues.includes(k)
                return (
                  <button
                    key={k}
                    type="button"
                    aria-pressed={on}
                    onClick={() => setKValues(toggleValue(kValues, k))}
                    className={cx(
                      'h-7 min-w-7 cursor-pointer rounded-xs border font-mono text-xs',
                      on ? 'border-ink bg-ink text-white' : 'border-line bg-surface text-ink',
                    )}
                  >
                    {k}
                  </button>
                )
              })}
            </div>
          </div>
        </>
      )}
      <fieldset className="m-0 flex items-center gap-4 border-0 p-0">
        <legend className="float-left w-24 p-0 text-muted">Cases</legend>
        <label className="flex cursor-pointer items-center gap-1.5">
          <input
            type="radio"
            name="run-scope"
            checked={!useFilters}
            onChange={() => setScope('all')}
          />
          All {totalCases}
        </label>
        <label
          className={cx('flex items-center gap-1.5', filtered ? 'cursor-pointer' : 'text-muted')}
        >
          <input
            type="radio"
            name="run-scope"
            checked={useFilters}
            disabled={!filtered}
            onChange={() => setScope('filtered')}
          />
          {!filtered
            ? 'The cases the filters show (choose a filter below)'
            : filteredCases === undefined
              ? 'The cases the filters show (counting…)'
              : `The ${filteredCases} the case filters show`}
        </label>
      </fieldset>
      {refusal !== undefined && (
        <p role="alert" className="m-0 text-danger">
          Couldn't start the run. {refusal}
        </p>
      )}
      <div>
        <Button
          type="primary"
          htmlType="submit"
          loading={starting}
          disabled={!complete || counting}
        >
          Start run
        </Button>
      </div>
    </form>
  )
}

/**
 * The agent a run asks, among every agent grouped by mode in the modes' order (element 1 B), with what
 * it answers with: its mode, model, packs, and knowledge bases. Until the modes load, a group is named
 * by its mode's stored name.
 */
function AgentChoice({
  agents,
  agent,
  onChoose,
}: {
  agents: Agent[]
  agent: Agent
  onChoose: (agentId: string) => void
}) {
  const { names, pending } = useKnowledgeBaseNames()
  const { ragModes } = useRagModes()
  const label = (mode: string) => ragModes.find((m) => m.name === mode)?.label ?? mode
  const order = [
    ...ragModes.map((m) => m.name),
    ...agents.map((a) => a.ragMode).filter((mode) => !ragModes.some((m) => m.name === mode)),
  ]
  const groups = [...new Set(order)]
    .map((mode) => ({ mode, agents: agents.filter((a) => a.ragMode === mode) }))
    .filter((group) => group.agents.length > 0)
  return (
    <div className="flex items-baseline gap-3">
      <label htmlFor="run-agent" className="w-24 shrink-0 text-muted">
        Agent
      </label>
      <div className="flex min-w-0 flex-1 flex-col gap-1">
        <select
          id="run-agent"
          value={agent.id}
          onChange={(event) => onChoose(event.target.value)}
          aria-describedby="run-agent-uses"
          className="max-w-80 rounded-ui border border-field bg-surface px-2 py-1.5 text-sm text-ink"
        >
          {groups.map((group) => (
            <optgroup key={group.mode} label={label(group.mode)}>
              {group.agents.map((a) => (
                <option key={a.id} value={a.id}>
                  {a.name}
                </option>
              ))}
            </optgroup>
          ))}
        </select>
        <p id="run-agent-uses" className="m-0 text-muted">
          {label(agent.ragMode)} mode; <span className="font-mono text-xs">{agent.model}</span>;
          tool packs:{' '}
          {agent.allowedToolPacks.length === 0 ? (
            'none'
          ) : (
            <span className="font-mono text-xs">{agent.allowedToolPacks.join(', ')}</span>
          )}
          ; knowledge bases: {pending ? '…' : names(agent.allowedKbs).join(', ') || 'none'}
        </p>
      </div>
    </div>
  )
}
