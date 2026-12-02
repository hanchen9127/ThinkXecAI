import type { ReactNode } from 'react'
import { useRagModesState } from '../hooks/useRagModes'
import { RagModesContext } from './ragModesContext'

/** One list of RAG modes, loaded once, for the agent form and profile (ADR 071). */
export default function RagModesProvider({ children }: { children: ReactNode }) {
  return <RagModesContext.Provider value={useRagModesState()}>{children}</RagModesContext.Provider>
}
