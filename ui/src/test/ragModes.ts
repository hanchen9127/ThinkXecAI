import type { RagMode } from '../api/api'

const NAIVE: RagMode = {
  name: 'NAIVE',
  label: 'Naive',
  description: 'Searches your knowledge bases with each question, then answers.',
  isDefault: true,
}

/** `GET /rag-modes` as the backend answers it today (RagModeFacadeServiceTest pins the same). */
export const RAG_MODES: RagMode[] = [NAIVE]

/**
 * Two modes, the default listed second, as once a mode with a lower order exists: the form must choose the one
 * marked default, not the first listed.
 */
export const TWO_RAG_MODES: RagMode[] = [
  {
    name: 'SIMPLE',
    label: 'Simple',
    description: 'Listed first, not the default.',
    isDefault: false,
  },
  NAIVE,
]
