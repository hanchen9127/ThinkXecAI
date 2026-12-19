import type { RetrievedChunk } from '../../api/api'

/**
 * Which stages a retrieval went through, read from its sections: the log names none (ADR 091). A section a knowledge
 * tool read has no provenance and shows no stage.
 */
export type Stages = { searched: boolean; fused: boolean; reranked: boolean }

export function stagesOf(chunks: RetrievedChunk[]): Stages {
  return {
    searched: chunks.some(({ provenance }) => provenance !== null),
    fused: chunks.some(({ provenance }) => provenance !== null && provenance.fusedScore !== null),
    reranked: chunks.some(
      ({ provenance }) => provenance !== null && provenance.rerankScore !== null,
    ),
  }
}

/** "#2", or undefined when that search did not find the section. */
export function rankText(rank: number | null) {
  return rank === null ? undefined : `#${rank}`
}

/** "0.91"; "<0.01" for a smaller positive score, which "0.00" would show as none at all. */
export function rerankText(score: number | null) {
  if (score === null) return undefined
  return score > 0 && score < 0.01 ? '<0.01' : score.toFixed(2)
}
