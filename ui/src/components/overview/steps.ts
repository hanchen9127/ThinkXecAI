import type { Overview } from '../../api/api'
import { countLabel } from '../../utils/text'
import { formatListTime } from '../../utils/time'

type StepId = 'kb' | 'documents' | 'agent' | 'chat' | 'import' | 'run' | 'score'

export interface Step {
  id: StepId
  lane: 'chat' | 'evaluate'
  title: string
  /** One line saying what the step does. */
  description: string
  /** The intro's button when this is the next step, such as "Make an agent". */
  action: string
  /** What exists, such as "3 made" or "None yet". */
  state: string
  done: boolean
  /** The first step not done, in the order below; none once every step is done. */
  next: boolean
  to: string
  /** The section the step opens, as its accessible name says. */
  opens: string
}

/**
 * The overview's steps, worked out from the summary alone (ADR 105, design D4): Knowledge base, Documents,
 * Agent, Chat; then Import benchmark, Run, Score.
 */
export function overviewSteps(overview: Overview, now: Date = new Date()): Step[] {
  const { agents, chats, knowledgeBases, evaluation } = overview
  const latest = (at: string | undefined) => (at ? `Latest ${formatListTime(at, now)}` : undefined)
  const score = scoreTarget(evaluation.latestRun)
  const steps: Omit<Step, 'next'>[] = [
    {
      id: 'kb',
      lane: 'chat',
      title: 'Knowledge base',
      description: 'Make a place for your Markdown documents.',
      action: 'Make a knowledge base',
      state: knowledgeBases.total > 0 ? `${knowledgeBases.total} made` : 'None yet',
      done: knowledgeBases.total > 0,
      to: '/knowledge-base',
      opens: 'Knowledge bases',
    },
    {
      id: 'documents',
      lane: 'chat',
      title: 'Documents',
      description: 'Upload files; each is split into sections and indexed.',
      action: 'Upload documents',
      state: knowledgeBases.documents > 0 ? `${knowledgeBases.documents} uploaded` : 'None yet',
      done: knowledgeBases.documents > 0,
      to: '/knowledge-base',
      opens: 'Knowledge bases',
    },
    {
      id: 'agent',
      lane: 'chat',
      title: 'Agent',
      description: 'Choose a model, a RAG mode and the knowledge bases it reads.',
      action: 'Make an agent',
      state: agents.total > 0 ? `${agents.total} made` : 'None yet',
      done: agents.total > 0,
      to: '/agent',
      opens: 'Agents',
    },
    {
      id: 'chat',
      lane: 'chat',
      title: 'Chat',
      description: 'Ask it something and watch each step it takes.',
      action: 'Start a chat',
      state: chats.total > 0 ? countLabel(chats.total, 'chat', 'chats') : 'Not started',
      done: chats.total > 0,
      to: '/chat/new',
      opens: 'Chat',
    },
    {
      id: 'import',
      lane: 'evaluate',
      title: 'Import benchmark',
      description: "Load the benchmark's questions and their knowledge bases.",
      action: 'Import the benchmark',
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
      description: 'Ask an agent every question and measure what it finds.',
      action: 'Start a run',
      state: latest(evaluation.latestRun?.startedAt) ?? 'No runs',
      done: evaluation.latestRun != null,
      to: evaluation.latestRun ? `/evaluation/run/${evaluation.latestRun.id}` : '/evaluation',
      opens: 'Evaluation',
    },
    {
      id: 'score',
      lane: 'evaluate',
      title: 'Score',
      description: 'Judge the answers: pass rate, faithfulness and relevancy.',
      action: score.action,
      state: latest(evaluation.latestScoring?.startedAt) ?? 'No scorings',
      done: evaluation.latestScoring != null,
      to: evaluation.latestScoring
        ? `/evaluation/scoring/${evaluation.latestScoring.id}`
        : score.to,
      opens: 'Evaluation',
    },
  ]
  const next = steps.findIndex((step) => !step.done)
  return steps.map((step, i) => ({ ...step, next: i === next }))
}

/**
 * Where the Score step points before any scoring exists. Only a completed agent run can be scored, so a
 * running one is opened to wait for it, and anything else (a retrieval run, a failed or stopped run, none)
 * sends the user to start an agent run.
 */
function scoreTarget(run: Overview['evaluation']['latestRun']): { action: string; to: string } {
  if (run?.kind === 'AGENT' && run.status === 'COMPLETED') {
    return { action: 'Score the latest run', to: `/evaluation/run/${run.id}` }
  }
  if (run?.status === 'RUNNING') {
    return { action: 'Open the latest run', to: `/evaluation/run/${run.id}` }
  }
  return { action: 'Start an agent run', to: '/evaluation' }
}
