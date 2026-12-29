import type {
  EvalCaseFilters,
  EvalCaseResult,
  EvalDataset,
  EvalRun,
  EvalScoring,
  QuestionType,
  Split,
  UnalignedEvidence,
} from '../../api/api'

/** Why a piece of evidence did not align, in words (ADR 077). */
export const UNALIGNED_REASONS: Record<UnalignedEvidence['reason'], string> = {
  NOT_IN_CHUNK_INDEX: 'Not in the chunk index',
  DOCUMENT_NOT_IMPORTED: 'Document not imported',
  NO_CHUNK_WITH_HEADING: 'No chunk with that heading',
  SEVERAL_CHUNKS_WITH_HEADING: 'Several chunks with that heading',
}

/** Every question type, in the order filters offer them. */
export const QUESTION_TYPES: Record<QuestionType, string> = {
  SIMPLE_RETRIEVAL: 'Simple retrieval',
  MULTI_DOCUMENT: 'Multi-document',
  MULTI_HOP: 'Multi-hop',
  TEMPORAL_VERSIONED: 'Temporal or versioned',
  TOOL_USE_DIAGNOSTIC: 'Tool-use diagnostic',
  MULTI_SOURCE: 'Multi-source',
}

export const SPLITS: Record<Split, string> = { DEV: 'Dev', TEST: 'Test' }

export const DIFFICULTIES = [1, 2, 3, 4, 5] as const

export const SOURCES: Record<EvalDataset['source'], string> = {
  BENCHMARK: 'Benchmark',
  MANUAL: 'Manual',
}

export const RUN_STATUSES: Record<EvalRun['status'], string> = {
  RUNNING: 'Running',
  COMPLETED: 'Completed',
  STOPPED: 'Stopped',
  FAILED: 'Failed',
}

export const SCORING_STATUSES: Record<EvalScoring['status'], string> = {
  RUNNING: 'Running',
  COMPLETED: 'Completed',
  STOPPED: 'Stopped',
  FAILED: 'Failed',
}

/** How the agent's run of a case ended (ADR 097). */
export const OUTCOMES: Record<NonNullable<EvalCaseResult['agentic']>['outcome'], string> = {
  ANSWERED: 'Answered',
  TERMINATED: 'Terminated',
  ASKED_USER: 'Asked the user',
  MAX_STEPS: 'Step cap',
  MODEL_CALLS: 'Call limit',
  FAILED: 'Failed',
}

/** The chosen values of each filter; an empty list does not restrict. */
export interface CaseFilterChoice {
  questionTypes: QuestionType[]
  splits: Split[]
  difficulties: number[]
}

export const NO_FILTERS: CaseFilterChoice = { questionTypes: [], splits: [], difficulties: [] }

export function hasFilters(choice: CaseFilterChoice): boolean {
  return (
    choice.questionTypes.length > 0 || choice.splits.length > 0 || choice.difficulties.length > 0
  )
}

/** `values` with `value` added, or removed when it is already there. */
export function toggleValue<T>(values: T[], value: T): T[] {
  return values.includes(value) ? values.filter((v) => v !== value) : [...values, value]
}

/** The filters as the API takes them: a filter with no value is left out. */
export function filtersForApi(choice: CaseFilterChoice): EvalCaseFilters {
  return {
    questionTypes: choice.questionTypes.length > 0 ? choice.questionTypes : undefined,
    splits: choice.splits.length > 0 ? choice.splits : undefined,
    difficulties: choice.difficulties.length > 0 ? choice.difficulties : undefined,
  }
}

/** A run's filters in words: "Multi-hop; Test; difficulty 4, 5", or "None". */
export function describeFilters(filters: EvalRun['filters']): string {
  const parts = [
    filters.questionTypes?.map((type) => QUESTION_TYPES[type]).join(', '),
    filters.splits?.map((split) => SPLITS[split]).join(', '),
    filters.difficulties ? `difficulty ${filters.difficulties.join(', ')}` : undefined,
  ].filter((part): part is string => Boolean(part))
  return parts.length > 0 ? parts.join('; ') : 'None'
}

/** A run's strategies, each with the settings recorded for it: "naive, hybrid (candidates 50)". */
export function describeStrategies({
  strategies,
  strategySettings,
}: Pick<EvalRun, 'strategies' | 'strategySettings'>): string {
  return strategies
    .map((strategy) => {
      const settings = Object.entries(strategySettings?.[strategy] ?? {})
        .map(([name, value]) => `${name} ${value}`)
        .join(', ')
      return settings ? `${strategy} (${settings})` : strategy
    })
    .join(', ')
}

/** The metrics a run measures, in the order tables show them (ADR 079). */
export const METRICS = [
  { name: 'recall', label: 'Recall' },
  { name: 'precision', label: 'Precision' },
  { name: 'mrr', label: 'MRR' },
  { name: 'ndcg', label: 'nDCG' },
] as const

export type MetricName = (typeof METRICS)[number]['name']

/** A count, or a mean of counts to `digits` decimals, with thousands marked; a dash for none. */
export function formatCount(value: number | null, digits = 0): string {
  return value === null
    ? '–'
    : value.toLocaleString('en', { minimumFractionDigits: digits, maximumFractionDigits: digits })
}

/** A mean or a share to two decimals, so a table scans at a glance; a dash when nothing was measured. */
export function formatMetric(value: number | null | undefined): string {
  return value === null || value === undefined ? '–' : value.toFixed(2)
}
