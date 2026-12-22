import { describe, expect, it } from 'vitest'
import type { Agent } from '../../api/api'
import { draftFrom, emptyDraft, toCreateRequest, toUpdateRequest, validate } from './agentForm'

const agent: Agent = {
  id: 'a1',
  name: 'Store analyst',
  description: 'Answers questions about orders.',
  model: 'deepseek-flash',
  ragMode: 'NAIVE',
  allowedTools: ['dataBaseTool'],
  allowedToolPacks: [],
  allowedKbs: ['k1'],
  chatOptions: { temperature: 0.7, topP: 1, messageLength: 10 },
  systemPrompt: null,
  createdAt: '2026-11-01T03:00:00',
  updatedAt: '2026-11-02T03:10:00',
}

describe('emptyDraft', () => {
  it('starts with the first model and the backend defaults', () => {
    expect(emptyDraft()).toMatchObject({
      model: 'deepseek-flash',
      chatOptions: { temperature: 0.7, topP: 1, messageLength: 10 },
    })
  })
})

describe('validate', () => {
  it.each(['', '   '])('asks for a name when it is %j', (name) => {
    expect(validate({ ...emptyDraft(), name })).toEqual({ name: 'Enter a name.' })
  })

  it('accepts a named draft', () => {
    expect(validate({ ...emptyDraft(), name: 'Trip planner' })).toEqual({})
  })
})

describe('toCreateRequest', () => {
  it('trims text and leaves out empty description and instructions', () => {
    const request = toCreateRequest({ ...emptyDraft(), name: '  Trip planner ', description: ' ' })

    expect(request).toEqual({
      name: 'Trip planner',
      model: 'deepseek-flash',
      description: undefined,
      systemPrompt: undefined,
      allowedTools: [],
      allowedToolPacks: [],
      allowedKbs: [],
      chatOptions: { temperature: 0.7, topP: 1, messageLength: 10 },
    })
  })

  // Scenario: The packs failed to load (the form offers none, so none is sent)
  it('leaves the packs out while they are not known', () => {
    const draft = { ...emptyDraft(), name: 'Trip planner', allowedToolPacks: ['payment_platform'] }

    expect(toCreateRequest(draft).allowedToolPacks).toEqual(['payment_platform'])
    expect(JSON.stringify(toCreateRequest(draft, false))).not.toContain('allowedToolPacks')
  })

  // Scenario: The modes failed to load (the form has no mode to show, so none is sent)
  it('leaves the RAG mode out until one is chosen, so the backend default applies', () => {
    // What is sent: JSON drops the undefined field.
    expect(
      JSON.stringify(toCreateRequest({ ...emptyDraft(), name: 'Trip planner' })),
    ).not.toContain('ragMode')
    expect(
      toCreateRequest({ ...emptyDraft(), name: 'Trip planner', ragMode: 'NAIVE' }),
    ).toMatchObject({
      ragMode: 'NAIVE',
    })
  })
})

describe('toUpdateRequest', () => {
  it('sends nothing when nothing changed', () => {
    expect(toUpdateRequest(agent, draftFrom(agent))).toEqual({})
  })

  it('sends only the changed fields', () => {
    const draft = { ...draftFrom(agent), name: 'Shop analyst', model: 'qwen3.8-flash' as const }

    expect(toUpdateRequest(agent, draft)).toEqual({ name: 'Shop analyst', model: 'qwen3.8-flash' })
  })

  it('sends only the changed chat options', () => {
    const draft = draftFrom(agent)
    draft.chatOptions.messageLength = 20

    expect(toUpdateRequest(agent, draft)).toEqual({ chatOptions: { messageLength: 20 } })
  })

  it('sends a whole list when one entry changed, in its new order', () => {
    const draft = { ...draftFrom(agent), allowedTools: ['emailTool', 'dataBaseTool'] }

    expect(toUpdateRequest(agent, draft)).toEqual({ allowedTools: ['emailTool', 'dataBaseTool'] })
  })

  it('clears a description with an empty string and adds instructions', () => {
    const draft = { ...draftFrom(agent), description: '', systemPrompt: 'Be brief.' }

    expect(toUpdateRequest(agent, draft)).toEqual({ description: '', systemPrompt: 'Be brief.' })
  })

  it('treats a null description and an empty one as the same', () => {
    const blank = { ...agent, description: null }

    expect(toUpdateRequest(blank, draftFrom(blank))).toEqual({})
  })

  // Scenario: An unchanged mode is not sent
  it('sends the RAG mode only when it changed', () => {
    expect(
      toUpdateRequest(agent, { ...draftFrom(agent), name: 'Shop analyst' }),
    ).not.toHaveProperty('ragMode')
    expect(toUpdateRequest(agent, { ...draftFrom(agent), ragMode: 'OTHER' })).toEqual({
      ragMode: 'OTHER',
    })
  })
})
