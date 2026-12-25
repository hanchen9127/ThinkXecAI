import { describe, expect, it } from 'vitest'
import type { Agent } from '../api/api'
import { RAG_MODES } from '../test/ragModes'
import { agentsByMode } from './agentsByMode'

const agent = (id: string, ragMode: string) => ({ id, name: id, ragMode }) as unknown as Agent

describe('agentsByMode', () => {
  it("follows the backend's order of modes, then modes it does not list, and leaves out empty ones", () => {
    const groups = agentsByMode(
      [agent('a', 'AGENTIC'), agent('b', 'LATER'), agent('c', 'NAIVE'), agent('d', 'AGENTIC')],
      RAG_MODES,
    )
    expect(groups.map((g) => [g.mode, g.label, g.agents.map((a) => a.id)])).toEqual([
      ['NAIVE', 'Naive', ['c']],
      ['AGENTIC', 'Agentic', ['a', 'd']],
      ['LATER', 'LATER', ['b']],
    ])
  })
})
