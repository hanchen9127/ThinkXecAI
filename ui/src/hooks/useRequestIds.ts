import { useCallback, useMemo, useRef } from 'react'

/**
 * The request id of a send (ADR 102). A send that failed keeps its id, so the same send made again reuses it and the
 * backend saves its message once, even if the first attempt was saved before its answer was lost. Anything else,
 * such as edited text or the next message, gets a new id; a send that succeeded frees its id.
 *
 * `key` names the send: the same key is the same send made again.
 */
export function useRequestIds() {
  const pending = useRef<{ key: string; requestId: string }>(undefined)

  const idFor = useCallback((key: string) => {
    if (pending.current?.key !== key) pending.current = { key, requestId: crypto.randomUUID() }
    return pending.current.requestId
  }, [])

  const sent = useCallback((key: string) => {
    if (pending.current?.key === key) pending.current = undefined
  }, [])

  return useMemo(() => ({ idFor, sent }), [idFor, sent])
}
