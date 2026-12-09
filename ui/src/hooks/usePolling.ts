import { useEffect, useRef } from 'react'

/**
 * Calls `poll` every `intervalMs` while `active`, and stops as soon as it is not: an import or a run
 * that ends turns `active` off. The latest `poll` is always the one called, so it may change freely.
 */
export function usePolling(poll: () => void, active: boolean, intervalMs: number) {
  const latest = useRef(poll)
  useEffect(() => {
    latest.current = poll
  })
  useEffect(() => {
    if (!active) return
    const timer = setInterval(() => latest.current(), intervalMs)
    return () => clearInterval(timer)
  }, [active, intervalMs])
}
