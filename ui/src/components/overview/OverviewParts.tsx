import { cx } from '../../utils/cx'
import { formatApiTimestamp, formatListTime } from '../../utils/time'

/** A list time, with the full time on hover. */
export function When({ at }: { at: string }) {
  return (
    <time dateTime={at} title={formatApiTimestamp(at)}>
      {formatListTime(at)}
    </time>
  )
}

export function Empty({ children, className }: { children: React.ReactNode; className?: string }) {
  return (
    <p
      className={cx(
        'm-0 rounded-ui border border-dashed border-line bg-surface px-3 py-2.5 text-base text-muted',
        className,
      )}
    >
      {children}
    </p>
  )
}
