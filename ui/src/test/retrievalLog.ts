import type { RetrievalLogEntry, RetrievedChunk } from '../api/api'

/** A section at `rank`, found by dense search only at the same rank; `fields` replace the defaults. */
export const retrievedChunk = (
  rank: number,
  fields: Partial<RetrievedChunk> = {},
): RetrievedChunk => ({
  chunkId: `c${rank}`,
  documentId: 'd1',
  kbId: 'kb1',
  title: `Section ${rank}`,
  content: 'Text',
  documentName: 'returns.md',
  kbName: 'Store policies',
  rank,
  provenance: { denseRank: rank, keywordRank: null, fusedScore: null, rerankScore: null },
  metadata: null,
  ...fields,
})

/** A Naive retrieval's row for question m1 of chat s1, with no sections; `fields` replace the defaults. */
export const retrievalLogEntry = (fields: Partial<RetrievalLogEntry> = {}): RetrievalLogEntry => ({
  id: 'r1',
  sessionId: 's1',
  triggerMessageId: 'm1',
  toolMessageId: null,
  kind: 'RETRIEVAL',
  mode: 'NAIVE',
  strategy: 'naive',
  toolName: null,
  query: 'q',
  filters: { effectiveAt: null, apiVersion: null, docTypes: [], errorCodes: [] },
  kbIds: ['kb1'],
  chunks: [],
  recordIds: null,
  durationMs: 80,
  createdAt: '2026-12-03T09:12:02',
  ...fields,
})
