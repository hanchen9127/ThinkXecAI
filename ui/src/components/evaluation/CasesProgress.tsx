import { cx } from '../../utils/cx'

/** A bar of the cases done so far, for a run or a scoring that is running. */
export default function CasesProgress({
  label,
  done,
  total,
  className,
}: {
  label: string
  done: number
  total: number
  className: string
}) {
  return (
    <progress
      aria-label={label}
      value={done}
      max={Math.max(total, 1)}
      className={cx('run-progress h-1.5', className)}
    />
  )
}
