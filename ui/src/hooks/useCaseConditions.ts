import { useMemo } from 'react'
import { type CaseConditionEntry, listCaseConditions } from '../api/api'
import { useRemoteData } from './useRemoteData'

const NONE: CaseConditionEntry[] = []

/**
 * One chat's case conditions by user message read (ADR 096), oldest first. A failed load gives no entries and no
 * error: the chat then shows its history without conditions, and `reload` tries again.
 */
export function useCaseConditions(sessionId: string) {
  const load = useMemo(() => () => listCaseConditions(sessionId), [sessionId])
  const { data, reload } = useRemoteData(load)
  return { entries: data ?? NONE, reload }
}
