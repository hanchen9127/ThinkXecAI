import type { ReactNode } from 'react'
import { useEvalDatasetsState } from '../hooks/useEvalDatasets'
import { EvalDatasetsContext } from './evalDatasetsContext'

/**
 * One dataset list for the Evaluation panel and its pages. It loads only while `active` (the
 * Evaluation section is open), so the other sections make no evaluation request.
 */
export default function EvalDatasetsProvider({
  active,
  children,
}: {
  active: boolean
  children: ReactNode
}) {
  return (
    <EvalDatasetsContext.Provider value={useEvalDatasetsState(active)}>
      {children}
    </EvalDatasetsContext.Provider>
  )
}
