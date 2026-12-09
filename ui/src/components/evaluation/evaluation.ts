import type { UnalignedEvidence } from '../../api/api'

/** Why a piece of evidence did not align, in words (ADR 077). */
export const UNALIGNED_REASONS: Record<UnalignedEvidence['reason'], string> = {
  NOT_IN_CHUNK_INDEX: 'Not in the chunk index',
  DOCUMENT_NOT_IMPORTED: 'Document not imported',
  NO_CHUNK_WITH_HEADING: 'No chunk with that heading',
  SEVERAL_CHUNKS_WITH_HEADING: 'Several chunks with that heading',
}
