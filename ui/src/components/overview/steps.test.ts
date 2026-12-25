import { describe, expect, it } from 'vitest'
import { busyOverview, emptyOverview } from '../../test/overview'
import { overviewSteps } from './steps'

const NOW = new Date('2026-12-25T12:00:00Z')
const byId = (overview = emptyOverview) =>
  Object.fromEntries(overviewSteps(overview, NOW).map((step) => [step.id, step]))

describe('overviewSteps', () => {
  it('lists the chat lane, then the evaluate lane', () => {
    expect(overviewSteps(emptyOverview, NOW).map((step) => [step.lane, step.title])).toEqual([
      ['chat', 'Knowledge base'],
      ['chat', 'Documents'],
      ['chat', 'Agent'],
      ['chat', 'Chat'],
      ['evaluate', 'Import benchmark'],
      ['evaluate', 'Run'],
      ['evaluate', 'Score'],
    ])
  })

  it("names each step's action for the intro, and says what each does", () => {
    const steps = overviewSteps(emptyOverview, NOW)
    expect(steps.map((step) => step.action)).toEqual([
      'Make a knowledge base',
      'Upload documents',
      'Make an agent',
      'Start a chat',
      'Import the benchmark',
      'Start a run',
      'Score the latest run',
    ])
    expect(steps.every((step) => step.description.endsWith('.'))).toBe(true)
    expect(new Set(steps.map((step) => step.description)).size).toBe(7)
  })

  it('marks the knowledge base next in a new app, with nothing done', () => {
    const steps = overviewSteps(emptyOverview, NOW)
    expect(steps.filter((step) => step.next).map((step) => step.id)).toEqual(['kb'])
    expect(steps.some((step) => step.done)).toBe(false)
    expect(steps.map((step) => step.state)).toEqual([
      'None yet',
      'None yet',
      'None yet',
      'Not started',
      'Not imported',
      'No runs',
      'No scorings',
    ])
  })

  it('marks the first step not done next, here the agent', () => {
    const partly = {
      ...emptyOverview,
      knowledgeBases: { total: 1, documents: 3, items: [] },
    }
    const steps = overviewSteps(partly, NOW)
    expect(steps.filter((step) => step.next).map((step) => step.id)).toEqual(['agent'])
    expect(byId(partly).kb).toMatchObject({ done: true, state: '1 made' })
    expect(byId(partly).documents).toMatchObject({ done: true, state: '3 uploaded' })
  })

  it('marks Documents next for a knowledge base with nothing uploaded', () => {
    const bare = { ...emptyOverview, knowledgeBases: { total: 1, documents: 0, items: [] } }
    expect(byId(bare).documents).toMatchObject({ done: false, next: true, state: 'None yet' })
  })

  it('marks no step once every one is done', () => {
    const steps = overviewSteps(busyOverview, NOW)
    expect(steps.every((step) => step.done)).toBe(true)
    expect(steps.some((step) => step.next)).toBe(false)
    expect(byId(busyOverview).chat.state).toBe('7 chats')
    expect(byId(busyOverview).import.state).toBe('1 dataset')
    expect(byId(busyOverview).run.state).toMatch(/^Latest /)
  })

  it('links each step to its page, and Run and Score to the latest ones', () => {
    expect(Object.values(byId()).map((step) => [step.id, step.to, step.opens])).toEqual([
      ['kb', '/knowledge-base', 'Knowledge bases'],
      ['documents', '/knowledge-base', 'Knowledge bases'],
      ['agent', '/agent', 'Agents'],
      ['chat', '/chat/new', 'Chat'],
      ['import', '/evaluation', 'Evaluation'],
      ['run', '/evaluation', 'Evaluation'],
      ['score', '/evaluation', 'Evaluation'],
    ])
    expect(byId(busyOverview).run.to).toBe('/evaluation/run/r1')
    expect(byId(busyOverview).score.to).toBe('/evaluation/scoring/s1')
  })

  it('sends Score to the latest run while nothing is scored', () => {
    const unscored = {
      ...busyOverview,
      evaluation: { ...busyOverview.evaluation, latestScoring: null },
    }
    expect(byId(unscored).score).toMatchObject({
      to: '/evaluation/run/r1',
      done: false,
      next: true,
    })
  })
})
