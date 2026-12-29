import { type ReactNode, useEffect, useState } from 'react'
import { cx } from '../../utils/cx'
import { countLabel } from '../../utils/text'
import { parseApiTimestamp } from '../../utils/time'
import Expandable from '../Expandable'
import Tag from '../Tag'
import Markdown from './Markdown'
import { SectionsTable } from './RetrievedSections'
import { type RetrievalLogEntry } from '../../api/api'
import {
  FAILURE_WORDS,
  isFailure,
  type ToolCall,
  type ToolFailure,
  decodeToolResult,
  formatArguments,
  formatDuration,
  summarizeResult,
} from './messages'
import { Refusal, Cross } from './RunMarks'

/**
 * A rail row: the dot (a ring for a refused tool call, a cross for any other failure), the line down
 * to the next row, and the row's content. A `fresh` row arrived while the run was watched and fades
 * in; `grows` marks the line under it, drawn when the next row arrives (index.css).
 */
export function RailItem({
  dot,
  failure = null,
  last,
  fresh,
  grows,
  children,
}: {
  dot: string
  failure?: ToolFailure
  last: boolean
  fresh: boolean
  grows: boolean
  children: ReactNode
}) {
  return (
    <li className="flex gap-3" data-fresh={fresh || undefined} data-grows={grows || undefined}>
      <div aria-hidden="true" className="rail-mark flex w-3.5 shrink-0 flex-col items-center">
        {isFailure(failure) ? (
          <>
            <span className="h-0.75 shrink-0" />
            {failure === 'REFUSED' ? (
              <Refusal className="rail-dot size-3" />
            ) : (
              <Cross className="rail-dot size-3" />
            )}
          </>
        ) : (
          <>
            <span className="h-1.5 shrink-0" />
            <span className={cx('rail-dot size-2 shrink-0 rounded-full', dot)} />
          </>
        )}
        {!last && <span className="rail-line w-px flex-1 bg-line" />}
      </div>
      <div className="rail-content flex min-w-0 flex-1 flex-col gap-1 pb-3">{children}</div>
    </li>
  )
}

export function StepLabel({
  kind,
  number,
  ms,
}: {
  kind: 'Think' | 'Execute'
  number: number
  ms: number | undefined
}) {
  return (
    <p className="m-0 flex items-baseline gap-2 text-xs">
      <span
        className={cx('font-semibold', kind === 'Think' ? 'text-think-ink' : 'text-execute-ink')}
      >
        {kind}
      </span>
      <span className="text-muted">
        Step {number}
        {ms !== undefined && `, ${formatDuration(ms)}`}
      </span>
    </p>
  )
}

/** The next step's row as a skeleton with the time since the newest message (ADR 059). */
export function Waiting({
  agentName,
  steps,
  since,
}: {
  agentName: string
  steps: number
  since: string | undefined
}) {
  return (
    <div role="status" className="flex items-center gap-2.5 pt-0.5">
      <span className="sr-only">
        {agentName} is working{steps > 0 && `, ${countLabel(steps, 'step', 'steps')} so far`}
      </span>
      <span aria-hidden="true" className="h-2.5 w-35 rounded-xs bg-line" />
      <span aria-hidden="true" className="h-2.5 w-17.5 rounded-xs bg-hairline" />
      {since !== undefined && <Elapsed since={since} />}
    </div>
  )
}

/** "0:03", counting up each second. */
function Elapsed({ since }: { since: string }) {
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000)
    return () => clearInterval(timer)
  }, [])
  const seconds = Math.max(0, Math.floor((now - parseApiTimestamp(since).getTime()) / 1000))
  return (
    <span aria-hidden="true" className="font-mono text-xs text-ink">
      {Math.floor(seconds / 60)}:{String(seconds % 60).padStart(2, '0')}
    </span>
  )
}

/**
 * A tool call: the tool's label, a one-line summary of its result, and Show, which opens the name the
 * model called, the arguments, and the result in place (ADR 065). A call without a result in a run
 * that is no longer working never ran (a stop between Think and Execute, ADR 060): "Not run", not "No
 * result yet" (Phase 14 check).
 */
export function Call({
  toolCall,
  label,
  ended,
  entry,
}: {
  toolCall: ToolCall
  label: string
  ended: boolean
  /** A knowledge tool call's log row: its summary counts the sections, and Show opens their table. */
  entry?: RetrievalLogEntry
}) {
  const [open, setOpen] = useState(false)
  const { call, result, failure } = toolCall
  const decoded = result === undefined ? undefined : decodeToolResult(result)

  // One block, with the space above the result inside it: closed, a gap in the step would remain.
  return (
    <div>
      <div className="flex flex-wrap items-baseline gap-2">
        <Tag kind="tool">{label}</Tag>
        <span
          className={cx(
            'min-w-0 text-sm wrap-anywhere',
            isFailure(failure) ? 'text-ink' : 'text-muted',
          )}
        >
          {failure && (
            <span
              className={cx(
                'font-semibold',
                failure === 'REFUSED' || failure === 'TRUNCATED' ? 'text-ink' : 'text-danger',
              )}
            >
              {FAILURE_WORDS[failure]}:{' '}
            </span>
          )}
          {entry
            ? countLabel(entry.chunks.length, 'section', 'sections')
            : result !== undefined
              ? summarizeResult(result)
              : ended
                ? 'Not run'
                : 'No result yet'}
        </span>
        <button
          type="button"
          aria-expanded={open}
          aria-label={`${open ? 'Hide' : 'Show'} ${label}`}
          onClick={() => setOpen(!open)}
          className="cursor-pointer text-sm text-ink underline"
        >
          {open ? 'Hide' : 'Show'}
        </button>
      </div>
      <Expandable open={open} motion="slide" className="pt-1">
        <div className="flex flex-col gap-2 rounded-ui border border-line bg-surface px-3 py-2.5">
          <p className="m-0 font-mono text-xs text-ink">{call.name}</p>
          <pre className="m-0 font-mono text-xs wrap-anywhere whitespace-pre-wrap text-muted">
            {formatArguments(call.arguments)}
          </pre>
          {entry
            ? entry.chunks.length > 0 && (
                // A read has no strategy: its sections are in document order, not ranked.
                <SectionsTable
                  chunks={entry.chunks}
                  order={entry.strategy === null ? 'document' : 'rank'}
                />
              )
            : decoded !== undefined &&
              (decoded.kind === 'markdown' ? (
                <Markdown text={decoded.text} className="text-sm" />
              ) : (
                <pre className="m-0 font-mono text-xs wrap-anywhere whitespace-pre-wrap">
                  {decoded.text}
                </pre>
              ))}
        </div>
      </Expandable>
    </div>
  )
}
