import Tag from '../Tag'
import Markdown from './Markdown'
import { STOPPED } from './messages'
import { StopMark, FailureMark } from './RunMarks'

/**
 * A run's question to the user (ADR 096; option B of 2026-12-19): the reply waits on them, so it has the Think
 * indigo and a label instead of the answer's ink rule, with the missing fields as tokens after it.
 */
export function Question({ text, missing }: { text: string; missing: string[] }) {
  return (
    <div className="flex flex-col gap-2">
      <div className="max-w-prose border-l-2 border-think pl-3.5">
        <p className="m-0 text-label text-think-ink">Question for you</p>
        <Markdown text={text} className="text-answer" />
      </div>
      <p className="m-0 flex flex-wrap items-center gap-1.5 text-sm text-muted">
        Missing:
        {missing.map((field) => (
          <Tag key={field} kind="tool">
            {field}
          </Tag>
        ))}
      </p>
    </div>
  )
}

/**
 * A notice a run ended with, as a quiet line after a mark: a square for a stop, a circled "!" for a
 * failure (ADR 059, amended 2026-11-08). Plain text: the notices are the backend's fixed sentences.
 */
export function Notice({ text, onRetry }: { text: string; onRetry: (() => void) | undefined }) {
  return (
    <p className="m-0 flex items-start gap-2 text-sm text-muted">
      {text === STOPPED ? <StopMark /> : <FailureMark />}
      <span className="min-w-0">
        <span>{text}</span>
        {onRetry && (
          <button
            type="button"
            onClick={onRetry}
            className="ml-2.5 cursor-pointer text-sm text-ink underline"
          >
            Try again
          </button>
        )}
      </span>
    </p>
  )
}
