import type { Agent, RagMode } from '../api/api'

/**
 * Agents grouped by RAG mode, in the backend's order of modes, then any mode it does not list; modes with no
 * agents are left out. The run form's and the new chat's agent pickers share it (ADR 106).
 */
export function agentsByMode(
  agents: Agent[],
  ragModes: RagMode[],
): { mode: string; label: string; agents: Agent[] }[] {
  const order = [
    ...ragModes.map((m) => m.name),
    ...agents.map((a) => a.ragMode).filter((mode) => !ragModes.some((m) => m.name === mode)),
  ]
  return [...new Set(order)]
    .map((mode) => ({
      mode,
      label: ragModes.find((m) => m.name === mode)?.label ?? mode,
      agents: agents.filter((a) => a.ragMode === mode),
    }))
    .filter((group) => group.agents.length > 0)
}
