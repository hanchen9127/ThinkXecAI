import type { BenchmarkImport, EvalCase, EvalCaseSummary, EvalDataset, EvalRun } from '../api/api'

/** A dataset like the one the backend's fixture release imports: 8 cases, one knowledge base. */
export const fixtureDataset: EvalDataset = {
  id: 'd1',
  name: 'fixture-2026.1',
  source: 'BENCHMARK',
  releaseId: 'fixture-2026.1',
  manifestSha256: '3f9a0c21e',
  createdAt: '2026-12-09T03:00:00',
  knowledgeBases: [{ kbId: 'k1', kbName: 'fixture-2026.1 · handbook' }],
  cases: 8,
  alignedCases: 6,
  partialCases: 2,
}

export const olderDataset: EvalDataset = {
  ...fixtureDataset,
  id: 'd0',
  name: 'fixture-2025.4',
  releaseId: 'fixture-2025.4',
  createdAt: '2026-11-01T03:00:00',
  cases: 5,
}

export const runningImport: BenchmarkImport = {
  id: 'i1',
  releaseId: 'fixture-2026.1',
  datasetId: null,
  status: 'RUNNING',
  reason: null,
  report: null,
  startedAt: '2026-12-09T03:00:00',
  finishedAt: null,
}

export const completedImport: BenchmarkImport = {
  ...runningImport,
  datasetId: 'd1',
  status: 'COMPLETED',
  finishedAt: '2026-12-09T03:05:00',
  report: {
    knowledgeBases: 1,
    documents: 4,
    cases: 8,
    alignedCases: 6,
    partialCases: 2,
    records: { account: 320, payment: 12040 },
    unaligned: [
      { caseId: 'c3', evidenceId: 'e-2', reason: 'NO_CHUNK_WITH_HEADING' },
      { caseId: 'c5', evidenceId: 'e-1', reason: 'DOCUMENT_NOT_IMPORTED' },
    ],
  },
}

export function caseSummary(
  id: string,
  externalId: string,
  overrides: Partial<EvalCaseSummary> = {},
): EvalCaseSummary {
  return {
    id,
    externalId,
    question: `Question ${externalId}`,
    questionType: 'SIMPLE_RETRIEVAL',
    difficulty: 2,
    split: 'TEST',
    source: 'BENCHMARK',
    alignmentStatus: 'ALIGNED',
    documentEvidence: 1,
    alignedEvidence: 1,
    ...overrides,
  }
}

export const completedRun: EvalRun = {
  id: 'r1',
  datasetId: 'd1',
  releaseId: 'fixture-2026.1',
  manifestSha256: '3f9a0c21e',
  kind: 'RETRIEVAL',
  agent: null,
  repeats: 1,
  strategies: ['naive'],
  strategySettings: { naive: {} },
  kValues: [3, 5, 10],
  filters: { questionTypes: null, splits: null, difficulties: null },
  embeddingIdentity: null,
  knowledgeBases: null,
  status: 'COMPLETED',
  reason: null,
  casesTotal: 8,
  casesDone: 8,
  startedAt: '2026-12-09T04:00:00',
  finishedAt: '2026-12-09T04:02:00',
}

/** The fixture dataset's cases: two splits, three types, one partial. */
export const fixtureCases: EvalCaseSummary[] = [
  caseSummary('c1', 'q-0001', { split: 'DEV' }),
  caseSummary('c2', 'q-0002', { questionType: 'MULTI_HOP', difficulty: 4 }),
  caseSummary('c3', 'q-0003', {
    questionType: 'MULTI_HOP',
    difficulty: 3,
    alignmentStatus: 'PARTIAL',
    documentEvidence: 2,
  }),
  caseSummary('c4', 'q-0004', { questionType: 'MULTI_DOCUMENT', split: 'DEV' }),
]

/** Case q-0003 read in full: one piece aligned, one not. */
export const partialCase: EvalCase = {
  id: 'c3',
  datasetId: 'd1',
  externalId: 'q-0003',
  question: 'Question q-0003',
  questionType: 'MULTI_HOP',
  difficulty: 3,
  split: 'TEST',
  source: 'BENCHMARK',
  alignmentStatus: 'PARTIAL',
  asOf: null,
  apiVersionContext: null,
  referenceAnswer: 'Events carry an envelope with a version field.',
  documents: [
    {
      evidenceId: 'e-1',
      docId: 'webhooks',
      section: 'Webhooks > Payload',
      chunk: {
        chunkId: 'ch1',
        title: 'Payload',
        documentName: 'Webhook guide',
        kbName: 'handbook',
      },
      reason: null,
    },
    {
      evidenceId: 'e-2',
      docId: 'webhooks',
      section: 'Webhooks > Migration',
      chunk: null,
      reason: 'NO_CHUNK_WITH_HEADING',
    },
  ],
}
