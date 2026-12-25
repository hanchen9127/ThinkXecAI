import { describe, expect, it } from 'vitest'
import { agent } from '../test/agents'
import { RAG_MODES } from '../test/ragModes'
import { agentsByMode } from './agentsByMode'

describe('agentsByMode', () => {
  it("follows the backend's order of modes, then modes it does not list, and leaves out empty ones", () => {
    const groups = agentsByMode(
      [
        agent('a', 'a', 'AGENTIC'),
        agent('b', 'b', 'LATER'),
        agent('c', 'c', 'NAIVE'),
        agent('d', 'd', 'AGENTIC'),
      ],
      RAG_MODES,
    )
    expect(groups.map((g) => [g.mode, g.label, g.agents.map((a) => a.id)])).toEqual([
      ['NAIVE', 'Naive', ['c']],
      ['AGENTIC', 'Agentic', ['a', 'd']],
      ['LATER', 'LATER', ['b']],
    ])
  })
})
