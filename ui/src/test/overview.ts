import type { Overview } from '../api/api'

/** `GET /overview` for an app with nothing in it. */
export const emptyOverview: Overview = {
  agents: { total: 0, byMode: { NAIVE: 0, HYBRID: 0, AGENTIC: 0 }, items: [] },
  chats: { total: 0, recent: [] },
  knowledgeBases: { total: 0, documents: 0, items: [] },
  evaluation: { datasets: 0, latestRun: null, latestScoring: null },
}

/** `GET /overview` for an app in use: every step of the flow chart done. */
export const busyOverview: Overview = {
  agents: {
    total: 3,
    byMode: { NAIVE: 1, HYBRID: 1, AGENTIC: 1 },
    items: [
      { id: 'a3', name: 'Planner', ragMode: 'AGENTIC' },
      { id: 'a2', name: 'Searcher', ragMode: 'HYBRID' },
      { id: 'a1', name: 'Plain', ragMode: 'NAIVE' },
    ],
  },
  chats: {
    total: 7,
    recent: [
      {
        id: 'c1',
        title: 'Refund rules',
        agentId: 'a3',
        agentName: 'Planner',
        updatedAt: '2026-12-25T09:00:00Z',
      },
      { id: 'c2', title: null, agentId: null, agentName: null, updatedAt: '2026-12-24T09:00:00Z' },
    ],
  },
  knowledgeBases: {
    total: 2,
    documents: 12,
    items: [
      { id: 'k1', name: 'Handbook', documents: 10, sections: 400 },
      { id: 'k2', name: 'Notes', documents: 2, sections: 100 },
    ],
  },
  evaluation: {
    datasets: 1,
    latestRun: {
      id: 'r1',
      kind: 'AGENT',
      agentName: 'Planner',
      ragMode: 'AGENTIC',
      datasetId: 'd1',
      datasetName: 'fixture-2026.1',
      status: 'COMPLETED',
      casesDone: 60,
      casesTotal: 60,
      startedAt: '2026-12-24T08:00:00Z',
    },
    latestScoring: {
      id: 's1',
      runId: 'r1',
      status: 'COMPLETED',
      casesDone: 60,
      casesTotal: 60,
      passRate: 0.4567,
      faithfulness: 0.9,
      relevancy: 0.812,
      startedAt: '2026-12-24T10:00:00Z',
    },
  },
}
