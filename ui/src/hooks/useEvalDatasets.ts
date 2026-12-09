import { useContext, useMemo } from 'react'
import { listEvalDatasets } from '../api/api'
import { EvalDatasetsContext, type EvalDatasetsValue } from '../contexts/evalDatasetsContext'
import { useRemoteData } from './useRemoteData'

/** Loads the datasets for `EvalDatasetsProvider` while `active`. */
export function useEvalDatasetsState(active: boolean): EvalDatasetsValue {
  const { data, loading, error, reload } = useRemoteData(active ? listEvalDatasets : null)
  return useMemo(
    () => ({ datasets: data ?? [], loading, error, reload }),
    [data, loading, error, reload],
  )
}

/** The shared dataset list; only inside `EvalDatasetsProvider`. */
export function useEvalDatasets(): EvalDatasetsValue {
  const value = useContext(EvalDatasetsContext)
  if (!value) throw new Error('useEvalDatasets must be used inside EvalDatasetsProvider')
  return value
}
