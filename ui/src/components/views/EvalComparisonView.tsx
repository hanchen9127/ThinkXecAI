import { useCallback, useMemo, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import {
  type ComparedFigures,
  type ComparedScoring,
  type EvalComparison,
  getEvalComparison,
} from '../../api/api'
import { ApiError, path } from '../../api/http'
import { useEvalDatasets } from '../../hooks/useEvalDatasets'
import { useRagModes } from '../../hooks/useRagModes'
import { useRemoteData } from '../../hooks/useRemoteData'
import { COLUMN } from '../../layout/column'
import { cx } from '../../utils/cx'
import { QUESTION_TYPES, formatCount, formatMetric } from '../evaluation/evaluation'
import LoadError from '../LoadError'

const HEAD = 'border-b border-line px-3 py-2 font-medium'
const CELL = 'border-b border-hairline px-3 py-2.5 text-right font-mono text-xs'
/** One shade per scoring, in the order named, so a scoring keeps its shade in every row of bars. */
const SHADES = ['bg-field', 'bg-muted', 'bg-ink']

type Group = 'Answers' | 'Trajectory' | 'Retrieval' | 'Cost'

interface Figure {
  key: string
  label: string
  group: Group
  value: (figures: ComparedFigures) => number | null
  /** Shares to two decimals; counts whole; means of counts to two decimals. */
  kind: 'share' | 'count' | 'mean'
  /** Whether more is better, for marking the best value in a row; undefined for no best. */
  higher?: boolean
}

const FIGURES: Figure[] = [
  {
    key: 'passRate',
    label: 'Pass rate',
    group: 'Answers',
    kind: 'share',
    higher: true,
    value: (f) => f.answers.passRate,
  },
  {
    key: 'passRateAllCases',
    label: 'Pass rate of all cases',
    group: 'Answers',
    kind: 'share',
    higher: true,
    value: (f) => f.answers.passRateAllCases,
  },
  {
    key: 'faithfulness',
    label: 'Faithfulness',
    group: 'Answers',
    kind: 'share',
    higher: true,
    value: (f) => f.answers.faithfulness,
  },
  {
    key: 'relevancy',
    label: 'Relevancy',
    group: 'Answers',
    kind: 'share',
    higher: true,
    value: (f) => f.answers.relevancy,
  },
  {
    key: 'toolsUsed',
    label: 'Tools used',
    group: 'Trajectory',
    kind: 'share',
    higher: true,
    value: (f) => f.answers.toolsUsed,
  },
  {
    key: 'steps',
    label: 'Steps',
    group: 'Trajectory',
    kind: 'share',
    higher: true,
    value: (f) => f.answers.steps,
  },
  {
    key: 'callsWasted',
    label: 'Wasted calls',
    group: 'Trajectory',
    kind: 'share',
    higher: false,
    value: (f) => f.answers.callsWasted,
  },
  {
    key: 'sectionRecall',
    label: 'Section recall',
    group: 'Retrieval',
    kind: 'share',
    higher: true,
    value: (f) => f.run.sections.recall,
  },
  {
    key: 'sectionPrecision',
    label: 'Section precision',
    group: 'Retrieval',
    kind: 'share',
    higher: true,
    value: (f) => f.run.sections.precision,
  },
  {
    key: 'recordRecall',
    label: 'Record recall',
    group: 'Retrieval',
    kind: 'share',
    higher: true,
    value: (f) => f.run.records.recall,
  },
  {
    key: 'recordPrecision',
    label: 'Record precision',
    group: 'Retrieval',
    kind: 'share',
    higher: true,
    value: (f) => f.run.records.precision,
  },
  {
    key: 'modelCalls',
    label: 'Model calls',
    group: 'Cost',
    kind: 'mean',
    higher: false,
    value: (f) => f.run.modelCalls,
  },
  {
    key: 'toolCalls',
    label: 'Tool calls',
    group: 'Cost',
    kind: 'mean',
    higher: false,
    value: (f) => f.run.toolCalls,
  },
  {
    key: 'totalTokens',
    label: 'Tokens',
    group: 'Cost',
    kind: 'count',
    higher: false,
    value: (f) => f.run.totalTokens,
  },
  { key: 'turns', label: 'Turns', group: 'Cost', kind: 'mean', value: (f) => f.run.turns },
]

const GROUPS: Group[] = ['Answers', 'Trajectory', 'Retrieval', 'Cost']

/** Whether a scoring's run is a fixed pipeline, Naive or Hybrid, whose trajectory is not measured. */
function fixedPipeline(scoring: ComparedScoring): boolean {
  return scoring.ragMode !== 'AGENTIC'
}

/**
 * A figure of one scoring. A fixed pipeline's trajectory reads "not measured"; any other missing figure, such as
 * an Agentic scoring's steps while its conclusions wait for a judge, reads as a dash.
 */
function format(figure: Figure, value: number | null, scoring: ComparedScoring): string {
  if (value === null) {
    return figure.group === 'Trajectory' && fixedPipeline(scoring) ? 'not measured' : '–'
  }
  return shown(figure, value)
}

/** A known figure as the table shows it: shares and means to two decimals, counts whole. */
function shown(figure: Figure, value: number): string {
  if (figure.kind === 'share') return formatMetric(value)
  return formatCount(value, figure.kind === 'mean' ? 2 : 0)
}

/**
 * The indexes of a row's best value, every one when tied; none when fewer than two scorings have a value or all
 * are equal, since then nothing stands out.
 */
function best(figure: Figure, raw: (number | null)[]): Set<number> {
  // A tie is judged on what is shown, so values that read the same are equal, rounded exactly as displayed.
  const values = raw.map((value) =>
    value === null ? null : Number(shown(figure, value).replace(/,/g, '')),
  )
  const known = values.filter((value): value is number => value !== null)
  if (figure.higher === undefined || known.length < 2) return new Set()
  const top = figure.higher ? Math.max(...known) : Math.min(...known)
  if (known.every((value) => value === top)) return new Set()
  return new Set(values.flatMap((value, index) => (value === top ? [index] : [])))
}

/**
 * Each scoring's name: its agent and mode, then its model when another scoring has the same name, then its place
 * when that still does not tell them apart.
 */
function scoringNames(scorings: ComparedScoring[], modeLabel: (mode: string) => string): string[] {
  const base = scorings.map((scoring) => `${scoring.agentName}, ${modeLabel(scoring.ragMode)}`)
  const withModel = base.map((name, index) =>
    base.filter((other) => other === name).length > 1 ? `${name}, ${scorings[index].model}` : name,
  )
  return withModel.map((name, index) =>
    withModel.filter((other) => other === name).length > 1 ? `${name}, scoring ${index + 1}` : name,
  )
}

/**
 * A refusal (400, 404) says why, and trying it again gives the same answer. A 409, a scoring not completed yet, may
 * pass once it completes, so it can be tried again.
 */
function refused(error: unknown): boolean {
  return error instanceof ApiError && (error.code === 400 || error.code === 404)
}

/** `/evaluation/compare?scorings=a,b[,c]`: two or three completed scorings of one dataset (ADR 101). */
export default function EvalComparisonView() {
  const [params] = useSearchParams()
  const ids = useMemo(
    () => (params.get('scorings') ?? '').split(',').filter((id) => id !== ''),
    [params],
  )
  const load = useCallback(() => getEvalComparison(ids), [ids])
  const { data, error, reload } = useRemoteData(load)

  return (
    <div className={cx(COLUMN, 'flex flex-col gap-7 py-9')}>
      {data ? (
        <Comparison comparison={data} />
      ) : error !== undefined ? (
        <>
          <LoadError
            what="the comparison"
            error={error}
            onRetry={refused(error) ? undefined : reload}
          />
          <Link to="/evaluation" className="text-ink underline">
            Back to evaluation
          </Link>
        </>
      ) : (
        <p className="m-0 text-muted">Loading the comparison…</p>
      )}
    </div>
  )
}

function Comparison({ comparison }: { comparison: EvalComparison }) {
  const { datasets } = useEvalDatasets()
  const dataset = datasets.find((d) => d.id === comparison.datasetId)
  const modes = useRagModes()
  const names = scoringNames(comparison.scorings, (mode) => modes.find(mode)?.label ?? mode)

  return (
    <>
      <header className="flex flex-col gap-3">
        <h1 className="m-0 text-xl font-semibold">
          Comparing {comparison.scorings.length} scorings
          {dataset && (
            <>
              {' '}
              of{' '}
              <Link to={path`/evaluation/${dataset.id}`} className="text-ink underline">
                {dataset.name}
              </Link>
            </>
          )}
        </h1>
        <dl className="m-0 flex flex-wrap gap-x-8 gap-y-3">
          <div className="flex flex-col">
            <dt className="order-2 text-xs text-muted">Shared cases</dt>
            <dd className="m-0 text-base font-semibold">{comparison.sharedCases}</dd>
          </div>
          {comparison.scorings.map((scoring, index) => (
            <div key={scoring.scoringId} className="flex flex-col">
              <dt className="order-2 text-xs text-muted">
                {scoring.model},{' '}
                <Link
                  to={path`/evaluation/scoring/${scoring.scoringId}`}
                  className="text-muted underline"
                >
                  its scoring
                </Link>
              </dt>
              <dd className="m-0 text-base font-semibold">{names[index]}</dd>
            </div>
          ))}
        </dl>
        <p className="m-0 text-sm text-muted">
          Every figure is over the {comparison.sharedCases} cases all of them scored; a case that
          failed in one run is left out of all.
        </p>
      </header>
      <div className="grid grid-cols-2 items-start gap-7">
        <AllFigures scorings={comparison.scorings} names={names} />
        <FigureBars scorings={comparison.scorings} names={names} />
      </div>
    </>
  )
}

/** Element 2 A: a column per scoring, a row per figure, grouped; each group folds. */
function AllFigures({ scorings, names }: { scorings: ComparedScoring[]; names: string[] }) {
  const [folded, setFolded] = useState<Group[]>([])
  const toggle = (group: Group) =>
    setFolded((current) =>
      current.includes(group) ? current.filter((one) => one !== group) : [...current, group],
    )

  return (
    <section aria-labelledby="all-figures-heading" className="flex flex-col gap-2.5">
      <h2 id="all-figures-heading" className="m-0 text-lg font-semibold">
        All shared cases
      </h2>
      <table className="w-full border-separate border-spacing-0 overflow-hidden rounded-ui border border-line bg-surface text-sm">
        <thead>
          <tr className="text-left text-muted">
            <th className={HEAD}>
              <span className="sr-only">Figure</span>
            </th>
            {names.map((name, index) => (
              <th key={scorings[index].scoringId} className={cx(HEAD, 'text-right')}>
                {name}
              </th>
            ))}
          </tr>
        </thead>
        {GROUPS.map((group) => {
          const open = !folded.includes(group)
          return (
            <tbody key={group}>
              <tr>
                <th
                  colSpan={scorings.length + 1}
                  scope="rowgroup"
                  className="border-b border-hairline px-3 py-2 text-left"
                >
                  <button
                    type="button"
                    aria-expanded={open}
                    onClick={() => toggle(group)}
                    className="cursor-pointer border-0 bg-transparent p-0 font-semibold text-ink"
                  >
                    {open ? '▾' : '▸'} {group}
                  </button>
                </th>
              </tr>
              {open &&
                FIGURES.filter((figure) => figure.group === group).map((figure) => {
                  const values = scorings.map((scoring) => figure.value(scoring.overall))
                  const top = best(figure, values)
                  return (
                    <tr key={figure.key}>
                      <th
                        scope="row"
                        className="border-b border-hairline px-3 py-2.5 text-left font-normal"
                      >
                        {figure.label}
                      </th>
                      {values.map((value, index) => (
                        <td
                          key={scorings[index].scoringId}
                          className={cx(
                            CELL,
                            top.has(index) && 'font-semibold',
                            value === null && 'text-muted',
                          )}
                        >
                          {format(figure, value, scorings[index])}
                        </td>
                      ))}
                    </tr>
                  )
                })}
            </tbody>
          )
        })}
      </table>
      <p className="m-0 text-xs text-muted">The best value of each row is bold.</p>
    </section>
  )
}

/** Element 3 B: one figure, a group of bars per question type or difficulty, a bar per scoring. */
function FigureBars({ scorings, names }: { scorings: ComparedScoring[]; names: string[] }) {
  const [key, setKey] = useState(FIGURES[0].key)
  const [byDifficulty, setByDifficulty] = useState(false)
  const figure = FIGURES.find((one) => one.key === key) ?? FIGURES[0]

  const labels = byDifficulty
    ? [...new Set(scorings.flatMap((s) => s.byDifficulty.map((d) => d.difficulty)))]
        .sort((a, b) => a - b)
        .map((difficulty) => ({ id: String(difficulty), label: `Difficulty ${difficulty}` }))
    : Object.entries(QUESTION_TYPES)
        .filter(([type]) =>
          scorings.some((s) => s.byQuestionType.some((t) => t.questionType === type)),
        )
        .map(([type, label]) => ({ id: type, label }))
  const figuresOf = (scoring: ComparedScoring, id: string): ComparedFigures | undefined =>
    byDifficulty
      ? scoring.byDifficulty.find((d) => String(d.difficulty) === id)?.figures
      : scoring.byQuestionType.find((t) => t.questionType === id)?.figures
  const valueOf = (scoring: ComparedScoring, id: string): number | null => {
    const figures = figuresOf(scoring, id)
    return figures ? figure.value(figures) : null
  }
  const largest = Math.max(
    ...labels.flatMap(({ id }) => scorings.map((scoring) => valueOf(scoring, id) ?? 0)),
    0,
  )
  const scale = figure.kind === 'share' ? 1 : largest

  return (
    <section aria-labelledby="figure-bars-heading" className="flex flex-col gap-2.5">
      <h2 id="figure-bars-heading" className="m-0 text-lg font-semibold">
        By question type and difficulty
      </h2>
      <div className="flex items-center gap-2">
        <label className="flex flex-1 items-center gap-2 text-sm">
          <span className="text-muted">Figure</span>
          <select
            value={figure.key}
            onChange={(event) => setKey(event.target.value)}
            className="flex-1 rounded-ui border border-field bg-surface px-2.5 py-1.5 text-sm text-ink"
          >
            {FIGURES.map((one) => (
              <option key={one.key} value={one.key}>
                {one.label}
              </option>
            ))}
          </select>
        </label>
        <div
          role="group"
          aria-label="Rows"
          className="inline-flex overflow-hidden rounded-ui border border-line bg-surface"
        >
          {[false, true].map((difficulty) => (
            <button
              key={String(difficulty)}
              type="button"
              aria-pressed={difficulty === byDifficulty}
              onClick={() => setByDifficulty(difficulty)}
              className={cx(
                'cursor-pointer border-0 px-3 py-1.5 text-sm',
                difficulty === byDifficulty ? 'bg-ink text-white' : 'bg-surface text-ink',
              )}
            >
              {difficulty ? 'By difficulty' : 'By question type'}
            </button>
          ))}
        </div>
      </div>
      <ul aria-label="Scorings" className="m-0 flex list-none gap-4 p-0 text-xs text-muted">
        {names.map((name, index) => (
          <li key={scorings[index].scoringId} className="flex items-center gap-1.5">
            <span aria-hidden="true" className={cx('h-2 w-3.5 rounded-sm', SHADES[index])} />
            {name}
          </li>
        ))}
      </ul>
      <div className="flex flex-col">
        {labels.map(({ id, label }) => (
          <div
            key={id}
            role="group"
            aria-label={label}
            className="flex flex-col gap-0.5 border-b border-hairline py-2"
          >
            <span className="text-sm font-semibold">{label}</span>
            {scorings.map((scoring, index) => {
              const value = valueOf(scoring, id)
              return (
                <div key={scoring.scoringId} className="flex items-center gap-2 text-xs">
                  <span className="w-30 shrink-0 truncate text-muted">{names[index]}</span>
                  {value === null ? (
                    <span className="text-muted">{format(figure, value, scoring)}</span>
                  ) : (
                    <>
                      <div aria-hidden="true" className="h-2 flex-1 bg-hairline">
                        <div
                          className={cx('h-2', SHADES[index])}
                          style={{ width: `${scale > 0 ? (value / scale) * 100 : 0}%` }}
                        />
                      </div>
                      <span className="min-w-13 text-right font-mono">
                        {format(figure, value, scoring)}
                      </span>
                    </>
                  )}
                </div>
              )
            })}
          </div>
        ))}
      </div>
    </section>
  )
}
