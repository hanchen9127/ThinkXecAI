import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { Overview } from '../api/api'
import { fakeApi, type Route } from '../test/fakeApi'
import { busyOverview, emptyOverview } from '../test/overview'
import { RAG_MODES } from '../test/ragModes'
import { renderApp } from '../test/renderApp'

function open(overview: Route) {
  const api = fakeApi({
    'GET /overview': overview,
    'GET /rag-modes': RAG_MODES,
    'GET /agents': [],
    'GET /knowledge-bases': [],
    'GET /chat-sessions': [],
    'GET /eval/datasets': [],
    'GET /benchmark/import': [],
  })
  renderApp('/')
  return api
}

const flow = () => screen.getByRole('region', { name: 'Where to start' })

describe('the overview page', () => {
  it('reads the summary once, in one request', async () => {
    const { calls } = open(busyOverview)

    await screen.findByRole('region', { name: 'Where to start' })
    expect(calls.filter((call) => call.path === '/overview')).toHaveLength(1)
  })

  it('says when the summary cannot be read, and reads it again on Try again', async () => {
    let fail = true
    open(() => {
      if (fail) throw { code: 500, message: 'Database down' }
      return busyOverview
    })

    expect(await screen.findByText(/Couldn't load the overview/)).toBeInTheDocument()
    fail = false
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('region', { name: 'Where to start' })).toBeInTheDocument()
  })
})

describe('the flow chart', () => {
  it('marks the knowledge base next in a new app, linking each step to its page', async () => {
    open(emptyOverview)
    await screen.findByRole('region', { name: 'Where to start' })

    const next = within(flow()).getByRole('link', { current: 'step' })
    expect(next).toHaveAccessibleName('Knowledge base: do this next. Opens Knowledge bases.')
    expect(next).toHaveAttribute('href', '/knowledge-base')
    expect(within(flow()).getAllByRole('link')).toHaveLength(7)
    expect(within(flow()).getByRole('link', { name: /^Agent:/ })).toHaveAttribute('href', '/agent')
    expect(within(flow()).getByRole('link', { name: /^Chat:/ })).toHaveAttribute(
      'href',
      '/chat/new',
    )
  })

  it('marks no step once every one is done, and says each is done', async () => {
    open(busyOverview)
    await screen.findByRole('region', { name: 'Where to start' })

    expect(within(flow()).queryByRole('link', { current: 'step' })).toBeNull()
    expect(within(flow()).getByRole('link', { name: /^Chat: done, 7 chats\./ })).toBeInTheDocument()
    expect(within(flow()).getByRole('link', { name: /^Score:/ })).toHaveAttribute(
      'href',
      '/evaluation/scoring/s1',
    )
  })

  it('opens the page of the step that is clicked', async () => {
    open(emptyOverview)
    await screen.findByRole('region', { name: 'Where to start' })

    await userEvent.click(within(flow()).getByRole('link', { name: /^Agent:/ }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Agents' })).toBeInTheDocument()
  })
})

describe('the parts', () => {
  it('says what each empty part needs, with a link to make it', async () => {
    open(emptyOverview)
    await screen.findByRole('region', { name: 'Where to start' })

    expect(screen.getByText(/No agents yet\./)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Make an agent' })).toHaveAttribute('href', '/agent')
    expect(screen.getByText('No chats yet. A chat needs an agent first.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Make a knowledge base' })).toHaveAttribute(
      'href',
      '/knowledge-base',
    )
    expect(screen.getByRole('link', { name: 'Import the benchmark' })).toHaveAttribute(
      'href',
      '/evaluation',
    )
  })

  it('offers to start a chat once there is an agent, and a run once there is a dataset', async () => {
    open({
      ...emptyOverview,
      agents: { total: 1, byMode: { NAIVE: 1, HYBRID: 0, AGENTIC: 0 }, items: [] },
      evaluation: { datasets: 1, latestRun: null, latestScoring: null },
    } satisfies Overview)
    await screen.findByRole('region', { name: 'Where to start' })

    expect(screen.getByRole('link', { name: 'Start a chat' })).toHaveAttribute('href', '/chat/new')
    expect(screen.getByText(/No runs yet\./)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Start a run' })).toHaveAttribute('href', '/evaluation')
  })

  it('tags each agent with its mode, by the mode names the backend gives', async () => {
    open(busyOverview)
    const agents = await screen.findByRole('region', { name: /^3 agents/ })

    expect(within(agents).getByText('Naive 1')).toBeInTheDocument()
    const planner = within(agents).getByRole('link', { name: 'Planner Agentic' })
    expect(planner).toHaveAttribute('href', '/agent/a3')
    expect(planner).toHaveClass('text-execute-ink')
    expect(within(agents).getByRole('link', { name: 'Searcher Hybrid' })).toHaveClass(
      'text-think-ink',
    )
  })

  it('leads the chats with the latest, naming a deleted agent and an untitled chat', async () => {
    open(busyOverview)
    const chats = await screen.findByRole('region', { name: /^Carry on/ })

    const links = within(chats).getAllByRole('link')
    expect(links[0]).toHaveAttribute('href', '/chat/new')
    expect(links[1]).toHaveAttribute('href', '/chat/c1')
    expect(links[1]).toHaveTextContent('Refund rules')
    expect(links[2]).toHaveAttribute('href', '/chat/c2')
    expect(links[2]).toHaveTextContent('New chat')
    expect(links[2].closest('li')).toHaveTextContent('Deleted agent')
  })

  it('shows documents or sections as bars when their heading is pressed, and hides them again', async () => {
    open(busyOverview)
    const kbs = await screen.findByRole('region', { name: /knowledge base/i })
    expect(within(kbs).queryAllByTestId('kb-bar')).toHaveLength(0)

    const sections = within(kbs).getByRole('button', { name: 'Sections' })
    await userEvent.click(sections)
    expect(sections).toHaveAttribute('aria-pressed', 'true')
    const bars = within(kbs).getAllByTestId('kb-bar')
    expect(bars.map((bar) => bar.style.width)).toEqual(['100%', '25%'])

    await userEvent.click(within(kbs).getByRole('button', { name: 'Documents' }))
    expect(
      within(kbs)
        .getAllByTestId('kb-bar')
        .map((bar) => bar.style.width),
    ).toEqual(['100%', '20%'])

    await userEvent.click(within(kbs).getByRole('button', { name: 'Documents' }))
    expect(within(kbs).queryAllByTestId('kb-bar')).toHaveLength(0)
  })

  it('gives the latest run and scoring, its figures to two decimals', async () => {
    open(busyOverview)
    const evaluation = await screen.findByRole('region', { name: /^Latest evaluation/ })

    expect(within(evaluation).getByRole('link', { name: 'Planner' })).toHaveAttribute(
      'href',
      '/evaluation/run/r1',
    )
    expect(within(evaluation).getAllByText('Completed, 60 of 60')).toHaveLength(2)
    expect(within(evaluation).getByRole('link', { name: 'pass rate 0.46' })).toHaveAttribute(
      'href',
      '/evaluation/scoring/s1',
    )
    expect(within(evaluation).getByText(/faithfulness 0\.90, relevancy 0\.81/)).toBeInTheDocument()
    expect(within(evaluation).getByRole('link', { name: 'Compare scorings' })).toHaveAttribute(
      'href',
      '/evaluation/compare',
    )
  })

  it('names a retrieval run as such, and says when nothing is scored', async () => {
    open({
      ...busyOverview,
      evaluation: {
        ...busyOverview.evaluation,
        latestRun: {
          ...busyOverview.evaluation.latestRun!,
          kind: 'RETRIEVAL',
          agentName: null,
          ragMode: null,
        },
        latestScoring: null,
      },
    } satisfies Overview)
    const evaluation = await screen.findByRole('region', { name: /^Latest evaluation/ })

    expect(within(evaluation).getByRole('link', { name: 'Retrieval run' })).toBeInTheDocument()
    expect(within(evaluation).getByText('Not scored')).toBeInTheDocument()
  })
})
