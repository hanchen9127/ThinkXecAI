import type { Agent } from '../api/api'

/** An agent as `GET /agents` answers it, with the fields a test does not care about filled in. */
export const agent = (id: string, name: string, ragMode = 'HYBRID'): Agent => ({
  id,
  name,
  description: null,
  model: 'deepseek-flash',
  ragMode,
  allowedTools: [],
  allowedToolPacks: [],
  allowedKbs: [],
  chatOptions: { temperature: 0.7, topP: 1, messageLength: 10 },
  systemPrompt: null,
  createdAt: '2026-11-01T03:00:00',
  updatedAt: '2026-11-01T03:00:00',
})
