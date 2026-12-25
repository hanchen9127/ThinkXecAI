import type { Overview } from '../../api/api'
import { countLabel } from '../../utils/text'
import { formatListTime } from '../../utils/time'

export type StepId = 'kb' | 'documents' | 'agent' | 'chat' | 'import' | 'run' | 'score'

export interface Step {
  id: StepId
  lane: 'chat' | 'evaluate'
  title: string
  /** What exists, such as "3 made" or "None yet". */
  state: string
  done: boolean
  /** The first step not done, in the order below; none once every step is done. */
  next: boolean
  to: string
  /** The section the step opens, as its hover names it. */
  opens: string
}

/**
 * The flow chart's steps, worked out from the summary alone (ADR 105, design D3): Knowledge base, Documents,
 * Agent, Chat; then Import benchmark, Run, Score.
 */
export function overviewSteps(overview: Overview, now: Date = new Date()): Step[] {
  const { agents, chats, knowledgeBases, evaluation } = overview
  const latest = (at: string | undefined) => (at ? `Latest ${formatListTime(at, now)}` : undefined)
  const steps: Omit<Step, 'next'>[] = [
    {
      id: 'kb',
      lane: 'chat',
      title: 'Knowledge base',
      state: knowledgeBases.total > 0 ? `${knowledgeBases.total} made` : 'None yet',
      done: knowledgeBases.total > 0,
      to: '/knowledge-base',
      opens: 'Knowledge bases',
    },
    {
      id: 'documents',
      lane: 'chat',
      title: 'Documents',
      state: knowledgeBases.documents > 0 ? `${knowledgeBases.documents} uploaded` : 'None yet',
      done: knowledgeBases.documents > 0,
      to: '/knowledge-base',
      opens: 'Knowledge bases',
    },
    {
      id: 'agent',
      lane: 'chat',
      title: 'Agent',
      state: agents.total > 0 ? `${agents.total} made` : 'None yet',
      done: agents.total > 0,
      to: '/agent',
      opens: 'Agents',
    },
    {
      id: 'chat',
      lane: 'chat',
      title: 'Chat',
      state: chats.total > 0 ? countLabel(chats.total, 'chat', 'chats') : 'Not started',
      done: chats.total > 0,
      to: '/chat/new',
      opens: 'Chat',
    },
    {
      id: 'import',
      lane: 'evaluate',
      title: 'Import benchmark',
      state:
        evaluation.datasets > 0
          ? countLabel(evaluation.datasets, 'dataset', 'datasets')
          : 'Not imported',
      done: evaluation.datasets > 0,
      to: '/evaluation',
      opens: 'Evaluation',
    },
    {
      id: 'run',
      lane: 'evaluate',
      title: 'Run',
      state: latest(evaluation.latestRun?.startedAt) ?? 'No runs',
      done: evaluation.latestRun != null,
      to: evaluation.latestRun ? `/evaluation/run/${evaluation.latestRun.id}` : '/evaluation',
      opens: 'Evaluation',
    },
    {
      id: 'score',
      lane: 'evaluate',
      title: 'Score',
      state: latest(evaluation.latestScoring?.startedAt) ?? 'No scorings',
      done: evaluation.latestScoring != null,
      to: evaluation.latestScoring
        ? `/evaluation/scoring/${evaluation.latestScoring.id}`
        : evaluation.latestRun
          ? `/evaluation/run/${evaluation.latestRun.id}`
          : '/evaluation',
      opens: 'Evaluation',
    },
  ]
  const next = steps.findIndex((step) => !step.done)
  return steps.map((step, i) => ({ ...step, next: i === next }))
}
