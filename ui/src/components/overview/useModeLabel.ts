import { useRagModes } from '../../hooks/useRagModes'

/** A RAG mode's name as the app shows it, or its id when the modes are not loaded. */
export default function useModeLabel(): (mode: string) => string {
  const { find } = useRagModes()
  return (mode) => find(mode)?.label ?? mode
}
