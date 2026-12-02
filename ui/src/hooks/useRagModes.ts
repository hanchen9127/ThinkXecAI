import { useContext } from 'react'
import { listRagModes } from '../api/api'
import { RagModesContext, type RagModesValue } from '../contexts/ragModesContext'
import { useRemoteData } from './useRemoteData'

/** Loads the RAG modes for `RagModesProvider`. */
export function useRagModesState(): RagModesValue {
  const { data, loading, error, reload } = useRemoteData(listRagModes)
  return { ragModes: data ?? [], loading, error, reload }
}

/**
 * The shared RAG modes, plus `find` (a mode by its stored name) and `defaultMode` (the one a new agent gets;
 * undefined until the modes load). The frontend keeps no list of names: the backend's modes are the choices.
 */
export function useRagModes() {
  const value = useContext(RagModesContext)
  const { ragModes } = value
  return {
    ...value,
    find: (name: string) => ragModes.find((mode) => mode.name === name),
    defaultMode: ragModes.find((mode) => mode.isDefault),
  }
}
