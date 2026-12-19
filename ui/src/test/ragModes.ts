import type { RagMode } from '../api/api'

export const NAIVE: RagMode = {
  name: 'NAIVE',
  label: 'Naive',
  description: 'Searches your knowledge bases with each question, then answers.',
  isDefault: false,
  offersDataToolPacks: false,
}

const HYBRID: RagMode = {
  name: 'HYBRID',
  label: 'Hybrid',
  description:
    'Searches by meaning and by keywords with each question, re-ranks what it finds, then answers.',
  isDefault: true,
  offersDataToolPacks: false,
}

const AGENTIC: RagMode = {
  name: 'AGENTIC',
  label: 'Agentic',
  description:
    'Searches, reads and looks up records by itself, as often as it needs, before it answers.',
  isDefault: false,
  offersDataToolPacks: true,
}

/**
 * `GET /rag-modes` as the backend answers it today (RagModeFacadeServiceTest pins the same). The default is listed
 * second, so the form must choose the one marked default, not the first.
 */
export const RAG_MODES: RagMode[] = [NAIVE, HYBRID, AGENTIC]
