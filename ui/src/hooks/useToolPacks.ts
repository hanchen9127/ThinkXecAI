import { listToolPacks } from '../api/api'
import { useRemoteData } from './useRemoteData'

/**
 * The data tool packs, for the agent form and profile (ADR 094). The frontend keeps no list of pack names: the
 * backend's packs are the choices. `known` is false while they load or after they failed; `find` gives a pack by
 * its stored name.
 */
export function useToolPacks() {
  const { data, loading, error, reload } = useRemoteData(listToolPacks)
  const packs = data ?? []
  return {
    packs,
    loading,
    error,
    reload,
    known: data !== undefined && error === undefined,
    find: (name: string) => packs.find((pack) => pack.name === name),
  }
}
