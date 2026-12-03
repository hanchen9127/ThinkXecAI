import { useCallback, useMemo } from 'react'
import { useKnowledgeBases } from './useKnowledgeBases'

/**
 * `names` names an agent's `allowedKbs` ids; an id not (yet) in the list reads "Unknown knowledge base".
 * `pending` is true until the list first arrives, while every id would read so.
 */
export function useKnowledgeBaseNames(): { names: (ids: string[]) => string[]; pending: boolean } {
  const { knowledgeBases, loading } = useKnowledgeBases()
  const names = useMemo(
    () => new Map(knowledgeBases.map((kb) => [kb.id, kb.name])),
    [knowledgeBases],
  )
  const name = useCallback(
    (ids: string[]) => ids.map((id) => names.get(id) ?? 'Unknown knowledge base'),
    [names],
  )
  return { names: name, pending: loading && knowledgeBases.length === 0 }
}
