/**
 * A RAG mode's colour on the overview (ADR 105, amending ADR 058): Hybrid in Think blue, Agentic in Execute
 * orange, any other mode quiet. The only place outside the trace that uses those colours.
 */
export const MODE_TAG: Record<string, string> = {
  HYBRID: 'border-think/40 bg-think/8 text-think-ink',
  AGENTIC: 'border-execute/40 bg-execute/8 text-execute-ink',
}
export const MODE_BAR: Record<string, string> = { HYBRID: 'bg-think', AGENTIC: 'bg-execute' }
export const QUIET_TAG = 'border-line bg-ground text-ink'
