import { createContext } from 'react'
import type { EvalDataset } from '../api/api'

export interface EvalDatasetsValue {
  /** Newest first, as the backend lists them. */
  datasets: EvalDataset[]
  loading: boolean
  error: unknown
  reload: () => void
}

export const EvalDatasetsContext = createContext<EvalDatasetsValue | null>(null)
