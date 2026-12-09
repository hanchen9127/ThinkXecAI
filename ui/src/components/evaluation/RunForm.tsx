import { Button } from 'antd'
import { useState } from 'react'
import { useNavigate } from 'react-router'
import { type EvalCaseFilters, startEvalRun } from '../../api/api'
import { path } from '../../api/http'
import { cx } from '../../utils/cx'
import { errorMessage } from '../../utils/text'
import { toggleValue } from './evaluation'

const K_VALUES = Array.from({ length: 20 }, (_, i) => i + 1)
const FIRST_K = [3, 5, 10]

/**
 * Starting a run (element 8 A). Every registered strategy and k 3, 5, 10 are chosen at first, over all
 * cases; "the cases the filters show" sends the case filters as the run's. Starting opens the run's
 * page; a refusal keeps every choice.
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
  // undefined until changed: every registered strategy, which arrive after the page opens.
  const [chosenStrategies, setChosenStrategies] = useState<string[]>()
  const [kValues, setKValues] = useState<number[]>(FIRST_K)
  const [scope, setScope] = useState<'all' | 'filtered'>('all')
  const [starting, setStarting] = useState(false)
  const [refusal, setRefusal] = useState<string>()

  const picked = chosenStrategies ?? strategies
  // The chosen filters decide the scope, not their count: a run started while the count is read again
  // would otherwise go over every case.
  const useFilters = scope === 'filtered' && filtered
  const counting = useFilters && filteredCases === undefined

  const start = () => {
    setStarting(true)
    setRefusal(undefined)
    startEvalRun({
      datasetId,
      strategies: picked,
      kValues: [...kValues].sort((a, b) => a - b),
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
          disabled={picked.length === 0 || kValues.length === 0 || counting}
        >
          Start run
        </Button>
      </div>
    </form>
  )
}
