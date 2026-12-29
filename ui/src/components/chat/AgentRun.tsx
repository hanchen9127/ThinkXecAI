import { useState } from 'react'
import { cx } from '../../utils/cx'
import { countLabel } from '../../utils/text'
import Expandable from '../Expandable'
import { useTools } from '../../hooks/useTools'
import Tag from '../Tag'
import Markdown from './Markdown'
import { type ChatMessage, type RetrievalLogEntry } from '../../api/api'
import { type Step, type ToolCall, failedLabel, formatDuration, isNotice } from './messages'
import { Refusal, Cross } from './RunMarks'
import { RailItem, StepLabel, Waiting, Call } from './RunRail'
import { Question, Notice } from './RunNotices'

/** One row of the trace: a Think, or one tool call of an Execute. */
type Row =
  | { kind: 'think'; key: string; text: string; ms: number | undefined }
  | { kind: 'execute'; key: string; toolCall: ToolCall }

/**
 * What the agent did for one user message, as a trace (ADR 059): no card, its steps on one rail,
 * then its answers. While it works every step shows, and a skeleton row with a timer counts from
 * `since`, its newest message; once it has answered, the steps fold into one line above the answer
 * ("4 steps in 6.8 s" and the tools used), opened with Show steps. A failed tool call has a cross on
 * the rail and its kind before its summary, and the folded line counts the failures. A run that ends
 * with a notice ("Stopped.", a failure) stays open, and its notices are a quiet line after a mark,
 * not an answer (ADR 059, amended 2026-11-08). With `onRetry`, the last notice is followed by Try
 * again (ADR 060). `sections`, the count its question's retrieval returned, starts the folded line
 * ("3 sections · 4 steps in 6.8 s", ADR 074); the steps stay the rail's own rows.
 */
export default function AgentRun({
  agentName,
  steps,
  answers,
  ms,
  working = false,
  since,
  onRetry,
  sections,
  knowledgeRows,
  writing,
}: {
  agentName: string
  steps: Step[]
  answers: { id: string; content: string | null; metadata?: ChatMessage['metadata'] }[]
  /** From the user's message to the last answer. */
  ms?: number
  working?: boolean
  since?: string
  onRetry?: () => void
  sections?: number
  /** The knowledge tool calls' log rows by tool message: such a call opens its sections (ADR 095). */
  knowledgeRows?: Map<string, RetrievalLogEntry>
  /** While working, the text so far of the reply being written (ADR 103): shown in the waiting row's place. */
  writing?: string
}) {
  const [expanded, setExpanded] = useState(false)
  const rows = toRows(steps)
  // Rows shown when the run first renders do not animate; later ones arrived live (ADR 061).
  const [initial] = useState(
    () => new Set([...rows.map((row) => row.key), ...(working ? [WAITING] : [])]),
  )
  const fresh = (key: string) => !initial.has(key)
  // A run that ended with a notice never got to an answer: its steps show where it ended.
  const endedWithNotice = isNotice(answers.at(-1)?.content ?? null)
  const folded = answers.length > 0 && !working && !endedWithNotice
  const lastNotice = answers.findLast((answer) => isNotice(answer.content))
  const calls = steps.flatMap((step) => step.calls)
  const tools = [...new Set(calls.map(({ call }) => call.name))]
  const failed = failedLabel(calls)
  const { labelOf } = useTools()

  return (
    <article aria-label={agentName} className="flex flex-col gap-3">
      {(rows.length > 0 || working) && (
        <div>
          {folded && rows.length > 0 && (
            <div className="flex flex-wrap items-baseline gap-2.5 text-sm text-muted">
              <span>
                {sections !== undefined &&
                  sections > 0 &&
                  `${countLabel(sections, 'section', 'sections')} · `}
                {countLabel(rows.length, 'step', 'steps')}
                {ms !== undefined && ` in ${formatDuration(ms)}`}
              </span>
              {tools.map((tool) => (
                <Tag key={tool} kind="tool">
                  {labelOf(tool)}
                </Tag>
              ))}
              {failed && (
                <span
                  className={cx(
                    'inline-flex items-center gap-1',
                    failed.refused ? 'text-ink' : 'text-danger',
                  )}
                >
                  {failed.refused ? (
                    <Refusal className="size-2.5" />
                  ) : (
                    <Cross className="size-2.5" />
                  )}
                  {failed.text}
                </span>
              )}
              <button
                type="button"
                aria-expanded={expanded}
                onClick={() => setExpanded(!expanded)}
                className="cursor-pointer text-ink underline"
              >
                {expanded ? 'Hide steps' : 'Show steps'}
              </button>
            </div>
          )}
          <Expandable open={!folded || expanded} motion="slide" className={cx(folded && 'pt-3')}>
            <ol aria-label="Agent steps" className="m-0 list-none p-0">
              {rows.map((row, i) => (
                <RailItem
                  key={row.key}
                  dot={row.kind === 'think' ? 'bg-think' : 'bg-execute'}
                  failure={row.kind === 'execute' ? row.toolCall.failure : null}
                  last={i === rows.length - 1 && !working}
                  fresh={fresh(row.key)}
                  grows={fresh(rows[i + 1]?.key ?? (working ? WAITING : ''))}
                >
                  {row.kind === 'think' ? (
                    <>
                      <StepLabel kind="Think" number={i + 1} ms={row.ms} />
                      {/* Process, not the result: quieter than the answer (critique of 2026-11-08). */}
                      <Markdown text={row.text} className="text-sm text-muted" />
                    </>
                  ) : (
                    <>
                      <StepLabel kind="Execute" number={i + 1} ms={row.toolCall.ms} />
                      <Call
                        toolCall={row.toolCall}
                        label={labelOf(row.toolCall.call.name)}
                        ended={!working}
                        entry={
                          row.toolCall.toolMessageId === undefined
                            ? undefined
                            : knowledgeRows?.get(row.toolCall.toolMessageId)
                        }
                      />
                    </>
                  )}
                </RailItem>
              ))}
              {working && (
                <RailItem dot="bg-line" last fresh={fresh(WAITING)} grows={false}>
                  {writing ? (
                    // Not saved yet: the saved message replaces it, as an answer or a step.
                    <div role="status" aria-label={`${agentName} is writing`}>
                      <Markdown text={writing} className="max-w-prose text-answer" />
                    </div>
                  ) : (
                    <Waiting agentName={agentName} steps={rows.length} since={since} />
                  )}
                </RailItem>
              )}
            </ol>
          </Expandable>
        </div>
      )}
      {answers.map((answer) =>
        answer.metadata?.askUser ? (
          <Question
            key={answer.id}
            text={answer.content ?? ''}
            missing={answer.metadata.askUser.missingFields}
          />
        ) : isNotice(answer.content) ? (
          <Notice
            key={answer.id}
            text={answer.content ?? ''}
            onRetry={answer === lastNotice ? onRetry : undefined}
          />
        ) : (
          // The answer is what the run was for: the one text with an ink rule, a step larger (B).
          <Markdown
            key={answer.id}
            text={answer.content ?? ''}
            className="max-w-prose border-l-2 border-ink pl-3.5 text-answer"
          />
        ),
      )}
    </article>
  )
}

/**
 * One line naming the trace's two kinds of step in their colours, for a new chat, where a first-time
 * user has not met them yet (Phase 14, D5 A). It lives here because the step colours belong to the
 * trace (ADR 058).
 */
export function StepsExplained() {
  return (
    <p className="m-0 text-sm text-muted">
      Each reply shows its work: <span className="font-semibold text-think-ink">Think</span> is the
      agent deciding what to do, <span className="font-semibold text-execute-ink">Execute</span> is
      a tool it runs.
    </p>
  )
}

const WAITING = 'waiting'

function toRows(steps: Step[]): Row[] {
  return steps.flatMap((step): Row[] => [
    ...(step.think === null
      ? []
      : [{ kind: 'think' as const, key: `${step.id}-think`, text: step.think, ms: step.thinkMs }]),
    ...step.calls.map((toolCall) => ({
      kind: 'execute' as const,
      key: `${step.id}-${toolCall.call.id}`,
      toolCall,
    })),
  ])
}
