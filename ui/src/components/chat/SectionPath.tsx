import type { RetrievedChunk } from '../../api/api'
import { type Stages, rankText, rerankText } from './provenance'

/**
 * How a section reached its place (ADR 091): a box per stage that ran, with the section's value there, and
 * arrows between them. A stage that did not run has no box; a search that missed the section says so. A section
 * that was read, not searched, has no provenance and no path.
 */
export default function SectionPath({ chunk, stages }: { chunk: RetrievedChunk; stages: Stages }) {
  if (chunk.provenance === null) return null
  const { denseRank, keywordRank, fusedScore, rerankScore } = chunk.provenance
  return (
    <div role="group" aria-label="How this section was found" className="flex items-center gap-1.5">
      <div className="flex min-w-0 flex-1 flex-col gap-1.5">
        <Stage name="Dense" value={rankText(denseRank)} />
        {stages.fused && <Stage name="Keyword" value={rankText(keywordRank)} />}
      </div>
      {stages.fused && (
        <>
          <Arrow />
          <div className="min-w-0 flex-1">
            <Stage name="Fused" value={fusedScore?.toFixed(4)} />
          </div>
        </>
      )}
      {stages.reranked && (
        <>
          <Arrow />
          <div className="min-w-0 flex-1">
            <Stage name="Re-rank" value={rerankText(rerankScore)} />
          </div>
        </>
      )}
      <Arrow />
      <div className="min-w-0 flex-1">
        <Stage name="Final" value={String(chunk.rank)} />
      </div>
    </div>
  )
}

function Stage({ name, value }: { name: string; value: string | undefined }) {
  return (
    <div className="rounded-ui border border-line px-2.5 py-2 text-xs">
      <div className="text-muted">{name}</div>
      {value === undefined ? (
        <div className="leading-5 whitespace-nowrap text-muted">not found</div>
      ) : (
        <div className="font-mono leading-5 whitespace-nowrap">{value}</div>
      )}
    </div>
  )
}

function Arrow() {
  return (
    <svg
      aria-hidden="true"
      width="14"
      height="10"
      viewBox="0 0 14 10"
      fill="none"
      className="shrink-0 stroke-muted"
    >
      <path d="M0 5h12M9 1.5 12.5 5 9 8.5" />
    </svg>
  )
}
