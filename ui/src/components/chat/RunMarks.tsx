import { cx } from '../../utils/cx'

export function StopMark() {
  return (
    <svg
      aria-hidden="true"
      data-mark="stopped"
      viewBox="0 0 12 12"
      className="mt-1 size-3 shrink-0 text-muted"
    >
      <rect x="2" y="2" width="8" height="8" rx="1" fill="currentColor" />
    </svg>
  )
}

export function FailureMark() {
  return (
    <svg
      aria-hidden="true"
      data-mark="failed"
      viewBox="0 0 12 12"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.6"
      strokeLinecap="round"
      className="mt-1 size-3 shrink-0 text-danger"
    >
      <circle cx="6" cy="6" r="4.8" />
      <path d="M6 3.4v3.2M6 8.4v.2" />
    </svg>
  )
}

/**
 * A refused tool call's mark: a ring held shut by a bar, in ink, as a rule declining a call is the
 * app protecting the user, not something broken (critique of 2026-11-08, option C).
 */
export function Refusal({ className }: { className?: string }) {
  return (
    <svg
      aria-hidden="true"
      data-mark="refused"
      viewBox="0 0 12 12"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.5"
      strokeLinecap="round"
      className={cx('shrink-0 text-ink', className)}
    >
      <circle cx="6" cy="6" r="4.6" />
      <path d="M3.6 6h4.8" />
    </svg>
  )
}

/** The danger cross of a failed tool call: a shape, as the danger red is close to Execute's orange. */
export function Cross({ className }: { className?: string }) {
  return (
    <svg
      aria-hidden="true"
      data-mark="failed"
      viewBox="0 0 12 12"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      className={cx('shrink-0 text-danger', className)}
    >
      <path d="M2.5 2.5l7 7M9.5 2.5l-7 7" />
    </svg>
  )
}
