import { createContext } from 'react'
import type { RagMode } from '../api/api'

export interface RagModesValue {
  /** The registered modes, in the order to offer them (ADR 071). */
  ragModes: RagMode[]
  loading: boolean
  error: unknown
  reload: () => void
}

/** Outside `RagModesProvider` there are no modes, so a mode is named by its stored name. */
export const RagModesContext = createContext<RagModesValue>({
  ragModes: [],
  loading: false,
  error: undefined,
  reload: () => {},
})
