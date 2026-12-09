import type { EvalCaseSummary, QuestionType, Split } from '../../api/api'
import {
  type CaseFilterChoice,
  DIFFICULTIES,
  NO_FILTERS,
  QUESTION_TYPES,
  SPLITS,
  hasFilters,
} from './evaluation'

/**
 * The filter column (element 5 C): a checkbox per value, with how many of the dataset's cases have
 * it. Only values some case has are offered. The counts are over the whole dataset, so they do not
 * move as filters are chosen.
 */
export default function CaseFilters({
  allCases,
  choice,
  onChange,
}: {
  allCases: EvalCaseSummary[]
  choice: CaseFilterChoice
  onChange: (choice: CaseFilterChoice) => void
}) {
  const count = <K extends keyof EvalCaseSummary>(key: K, value: EvalCaseSummary[K]) =>
    allCases.filter((c) => c[key] === value).length
  const toggle = <T,>(values: T[], value: T) =>
    values.includes(value) ? values.filter((v) => v !== value) : [...values, value]

  const types = (Object.keys(QUESTION_TYPES) as QuestionType[]).flatMap((type) => {
    const n = count('questionType', type)
    return n > 0 ? [{ value: type, label: QUESTION_TYPES[type], n }] : []
  })
  const splits = (Object.keys(SPLITS) as Split[]).flatMap((split) => {
    const n = count('split', split)
    return n > 0 ? [{ value: split, label: SPLITS[split], n }] : []
  })
  const difficulties = DIFFICULTIES.flatMap((difficulty) => {
    const n = count('difficulty', difficulty)
    return n > 0 ? [{ value: difficulty, label: String(difficulty), n }] : []
  })

  return (
    <div className="flex flex-col gap-4 text-sm">
      <FilterGroup
        legend="Question type"
        options={types}
        chosen={choice.questionTypes}
        onToggle={(type) =>
          onChange({ ...choice, questionTypes: toggle(choice.questionTypes, type) })
        }
      />
      <FilterGroup
        legend="Split"
        options={splits}
        chosen={choice.splits}
        onToggle={(split) => onChange({ ...choice, splits: toggle(choice.splits, split) })}
      />
      <FilterGroup
        legend="Difficulty"
        options={difficulties}
        chosen={choice.difficulties}
        onToggle={(difficulty) =>
          onChange({ ...choice, difficulties: toggle(choice.difficulties, difficulty) })
        }
      />
      {hasFilters(choice) && (
        <button
          type="button"
          onClick={() => onChange(NO_FILTERS)}
          className="cursor-pointer self-start text-ink underline"
        >
          Clear filters
        </button>
      )}
    </div>
  )
}

function FilterGroup<T extends string | number>({
  legend,
  options,
  chosen,
  onToggle,
}: {
  legend: string
  options: { value: T; label: string; n: number }[]
  chosen: T[]
  onToggle: (value: T) => void
}) {
  if (options.length === 0) return null
  return (
    <fieldset className="m-0 flex flex-col gap-1 border-0 p-0">
      <legend className="mb-1 p-0 font-semibold">{legend}</legend>
      {options.map((option) => (
        <label key={option.value} className="flex cursor-pointer items-center gap-2">
          <input
            type="checkbox"
            checked={chosen.includes(option.value)}
            onChange={() => onToggle(option.value)}
          />
          <span className="flex-1">{option.label}</span>{' '}
          <span className="font-mono text-xs text-muted">{option.n}</span>
        </label>
      ))}
    </fieldset>
  )
}
