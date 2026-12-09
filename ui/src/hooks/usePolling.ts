import { useEffect, useRef } from 'react'

/**
 * Calls `poll` every `intervalMs` while `active`, and stops as soon as it is not: an import or a run
 * that ends turns `active` off. The latest `poll` is always the one called, so it may change freely.
 * A poll that returns a promise is not called again until that promise settles, so a slow backend
 * never has two reads of the same thing in flight.
 */
export function usePolling(
  poll: () => Promise<unknown> | void,
  active: boolean,
  intervalMs: number,
) {
  const latest = useRef(poll)
  useEffect(() => {
    latest.current = poll
  })
  useEffect(() => {
    if (!active) return
    let waiting = false
    const timer = setInterval(() => {
      if (waiting) return
      const pending = latest.current()
      if (!pending) return
      waiting = true
      const release = () => {
        waiting = false
      }
      // Both ways, so a failed poll leaves no unhandled rejection behind.
      pending.then(release, release)
    }, intervalMs)
    return () => clearInterval(timer)
  }, [active, intervalMs])
}

/**
 * The state to keep when a read of a run answers: `next`, unless `current` has already ended and
 * `next` still says RUNNING, an answer older than the one that ended it (a poll that lands after the
 * stop's answer). An import has no Stop, and one read at a time cannot answer out of order, so its
 * page needs no such guard.
 */
export function laterState<T extends { status: string }>(current: T | undefined, next: T): T {
  return current && current.status !== 'RUNNING' && next.status === 'RUNNING' ? current : next
}
