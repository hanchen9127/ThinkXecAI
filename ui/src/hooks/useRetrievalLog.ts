import { useMemo } from 'react'
import { type RetrievalLogEntry, listRetrievalLog } from '../api/api'
import { useRemoteData } from './useRemoteData'

const NONE: RetrievalLogEntry[] = []

/**
 * One chat's retrieval log (ADR 074), oldest first. A failed load gives no rows and no error: the chat then
 * shows its history without retrieval lines, and `reload` tries again.
 */
export function useRetrievalLog(sessionId: string) {
  const load = useMemo(() => () => listRetrievalLog(sessionId), [sessionId])
  const { data, reload } = useRemoteData(load)
  return { entries: data ?? NONE, reload }
}
