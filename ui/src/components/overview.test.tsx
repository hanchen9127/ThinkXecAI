import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { Overview } from '../api/api'
import { deferred, fakeApi, type Route } from '../test/fakeApi'
import { busyOverview, emptyOverview } from '../test/overview'
import { RAG_MODES } from '../test/ragModes'
import { renderApp } from '../test/renderApp'
import { formatApiTimestamp, formatListTime } from '../utils/time'

function open(overview: Route, ragModes: Route = RAG_MODES) {
  const api = fakeApi({
    'GET /overview': overview,
    'GET /rag-modes': ragModes,
    'GET /agents': [],
    'GET /knowledge-bases': [],
    'GET /chat-sessions': [],
    'GET /eval/datasets': [],
    'GET /benchmark/import': [],
  })
  renderApp('/')
  return api
}

const whereToStart = () => screen.getByRole('region', { name: 'Where to start' })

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

describe('while it loads', () => {
  it('says the overview is loading until the summary comes', async () => {
    const answer = deferred<Overview>()
    open(() => answer.promise)

    expect(await screen.findByText('Loading the overview…')).toBeInTheDocument()
    answer.resolve(busyOverview)
    expect(await screen.findByRole('region', { name: 'Where to start' })).toBeInTheDocument()
    expect(screen.queryByText('Loading the overview…')).toBeNull()
  })
})

describe('where to start', () => {
  it('marks the knowledge base next in a new app, linking each step to its page', async () => {
    open(emptyOverview)
    await screen.findByRole('region', { name: 'Where to start' })

    const next = within(whereToStart()).getByRole('link', { current: 'step' })
    expect(next).toHaveAccessibleName('1. Knowledge base: do this next. Opens Knowledge bases.')
    expect(next).toHaveAttribute('href', '/knowledge-base')
    expect(next).toHaveTextContent('Do this next')
    expect(within(whereToStart()).getAllByRole('link')).toHaveLength(7)
    expect(within(whereToStart()).getByRole('link', { name: /^6\. Run:/ })).toHaveTextContent(
      'Ask an agent every question',
    )
    expect(within(whereToStart()).getByRole('link', { name: /^3\. Agent:/ })).toHaveAttribute(
      'href',
      '/agent',
    )
    expect(within(whereToStart()).getByRole('link', { name: /^4\. Chat:/ })).toHaveAttribute(
      'href',
      '/chat/new',
    )
  })

  it('lists the first four steps under Chat and the last three under Evaluate', async () => {
    open(emptyOverview)
    await screen.findByRole('region', { name: 'Where to start' })

    const names = (lane: string) =>
      within(within(whereToStart()).getByRole('list', { name: lane }))
        .getAllByRole('link')
        .map((link) => link.getAttribute('aria-label')?.split(':')[0])
    expect(names('Chat')).toEqual(['1. Knowledge base', '2. Documents', '3. Agent', '4. Chat'])
    expect(names('Evaluate, once an agent exists')).toEqual([
      '5. Import benchmark',
      '6. Run',
      '7. Score',
    ])
  })

  it('marks no step once every one is done, and says each is done', async () => {
    open(busyOverview)
    await screen.findByRole('region', { name: 'Where to start' })

    expect(within(whereToStart()).queryByRole('link', { current: 'step' })).toBeNull()
    const chat = within(whereToStart()).getByRole('link', { name: /^4\. Chat: done, 7 chats\./ })
    expect(chat).toHaveTextContent('✓ 7 chats')
    expect(chat).not.toHaveTextContent('Do this next')
    expect(within(whereToStart()).getByRole('link', { name: /^7\. Score:/ })).toHaveAttribute(
      'href',
      '/evaluation/scoring/s1',
    )
  })

  it('opens the page of the step that is clicked', async () => {
    open(emptyOverview)
    await screen.findByRole('region', { name: 'Where to start' })

    await userEvent.click(within(whereToStart()).getByRole('link', { name: /^3\. Agent:/ }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Agents' })).toBeInTheDocument()
  })
})

// Scenario: Five chats (ADR 106, amended 2026-12-25)
describe('Carry on with five chats', () => {
  const chat = (n: number) => ({
    id: `c${n}`,
    title: `Chat number ${n} with a title long enough to be cut`,
    agentId: 'a3',
    agentName: 'Planner',
    updatedAt: `2026-12-2${n}T09:00:00Z`,
  })

  it('lists all five in order, a third of the card each, the latest shaded, full titles on hover', async () => {
    open({
      ...busyOverview,
      chats: { total: 5, recent: [5, 4, 3, 2, 1].map(chat) },
    } satisfies Overview)
    const chats = await screen.findByRole('region', { name: /^Carry on/ })

    const list = within(chats).getByRole('list', { name: 'Latest chats' })
    const items = within(list).getAllByRole('listitem')
    expect(items.map((item) => item.querySelector('a')?.getAttribute('href'))).toEqual([
      '/chat/c5',
      '/chat/c4',
      '/chat/c3',
      '/chat/c2',
      '/chat/c1',
    ])
    for (const item of items) expect(item).toHaveClass('h-1/3', 'shrink-0')
    expect(items[0].querySelector('a')).toHaveClass('bg-ground')
    expect(items[1].querySelector('a')).not.toHaveClass('bg-ground')
    expect(within(items[0]).getByText(chat(5).title)).toHaveAttribute('title', chat(5).title)
    expect(within(items[0]).getByTitle('Planner')).toBeInTheDocument()
  })
})

// Scenario: No chats
describe('Carry on with no chats', () => {
  it('centres its note as one line, keeping the space before the link', async () => {
    open({ ...busyOverview, chats: { total: 0, recent: [] } } satisfies Overview)
    await screen.findByRole('region', { name: 'Where to start' })

    const link = screen
      .getAllByRole('link', { name: 'Start a chat' })
      .find((each) => each.closest('p') !== null)!
    expect(link.parentElement?.tagName).toBe('SPAN')
    expect(link.parentElement).toHaveTextContent(/^No chats yet\. Start a chat$/)
    expect(link.closest('p')).toHaveClass('flex', 'items-center', 'justify-center')
  })
})

describe('the intro', () => {
  const intro = () =>
    screen.getByRole('region', { name: 'Build AI agents you can trust, inspect, and evaluate.' })

  it('says what the app is for, with a button for the first step in a new app', async () => {
    open(emptyOverview)
    await screen.findByRole('region', { name: 'Where to start' })

    expect(intro()).toHaveTextContent('Grounded in your knowledge.')
    expect(intro()).toHaveTextContent('benchmark Naive, Hybrid, and Agentic approaches')
    expect(within(intro()).getByRole('link')).toHaveAccessibleName('Make a knowledge base')
    expect(within(intro()).getByRole('link')).toHaveAttribute('href', '/knowledge-base')
  })

  // Scenario: The intro names the modes (ADR 106, amended 2026-12-25)
  it('shows a box for each mode, in the backend order, with the button at the bottom', async () => {
    open(emptyOverview)
    await screen.findByRole('region', { name: 'Where to start' })
    const modes = await within(intro()).findByRole('list', { name: 'RAG modes' })

    const boxes = within(modes).getAllByRole('listitem')
    expect(boxes.map((box) => box.querySelector('b')?.textContent)).toEqual(
      RAG_MODES.map((mode) => mode.label),
    )
    expect(boxes[2]).toHaveTextContent(RAG_MODES[2].description)
    // The button sits at the bottom of a column the band's height, level with the last chat.
    expect(intro()).toHaveClass('flex', 'flex-col')
    expect(within(intro()).getByRole('link').parentElement).toHaveClass('mt-auto')
  })

  // Scenario: The modes are loading
  it("holds the modes' place with three empty boxes while they load", async () => {
    const modes = deferred<typeof RAG_MODES>()
    open(emptyOverview, () => modes.promise)
    await screen.findByRole('region', { name: 'Where to start' })

    const placeholders = within(intro()).getByTestId('mode-placeholders')
    expect(placeholders).toHaveAttribute('aria-hidden', 'true')
    expect(placeholders.children).toHaveLength(3)

    modes.resolve(RAG_MODES)
    expect(await within(intro()).findByRole('list', { name: 'RAG modes' })).toBeInTheDocument()
    expect(within(intro()).queryByTestId('mode-placeholders')).toBeNull()
  })

  it('leaves the modes out when they cannot be read', async () => {
    open(emptyOverview, () => {
      throw { code: 500, message: 'Internal server error' }
    })
    await screen.findByRole('region', { name: 'Where to start' })

    await expect.poll(() => within(intro()).queryByTestId('mode-placeholders')).toBeNull()
    expect(within(intro()).queryByRole('list', { name: 'RAG modes' })).toBeNull()
    expect(within(intro()).getByRole('link')).toHaveAccessibleName('Make a knowledge base')
  })

  it('names the next step later on, such as scoring the latest run', async () => {
    open({
      ...busyOverview,
      evaluation: { ...busyOverview.evaluation, latestScoring: null },
    } satisfies Overview)
    await screen.findByRole('region', { name: 'Where to start' })

    expect(within(intro()).getByRole('link', { name: 'Score the latest run' })).toHaveAttribute(
      'href',
      '/evaluation/run/r1',
    )
  })

  const withRun = (latestRun: Partial<NonNullable<Overview['evaluation']['latestRun']>>) =>
    ({
      ...busyOverview,
      evaluation: {
        ...busyOverview.evaluation,
        latestRun: { ...busyOverview.evaluation.latestRun!, ...latestRun },
        latestScoring: null,
      },
    }) satisfies Overview

  it('opens the latest run while it is still running, rather than offering to score it', async () => {
    open(withRun({ status: 'RUNNING' }))
    await screen.findByRole('region', { name: 'Where to start' })

    expect(within(intro()).getByRole('link', { name: 'Open the latest run' })).toHaveAttribute(
      'href',
      '/evaluation/run/r1',
    )
    expect(within(whereToStart()).getByRole('link', { name: /^7\. Score:/ })).toHaveAttribute(
      'href',
      '/evaluation/run/r1',
    )
  })

  it.each([
    ['a retrieval run', { kind: 'RETRIEVAL' as const }],
    ['a failed agent run', { status: 'FAILED' as const }],
    ['a stopped agent run', { status: 'STOPPED' as const }],
  ])(
    'offers to start an agent run when the latest is %s, which cannot be scored',
    async (_, run) => {
      open(withRun(run))
      await screen.findByRole('region', { name: 'Where to start' })

      expect(within(intro()).getByRole('link', { name: 'Start an agent run' })).toHaveAttribute(
        'href',
        '/evaluation',
      )
      expect(within(whereToStart()).getByRole('link', { name: /^7\. Score:/ })).toHaveAttribute(
        'href',
        '/evaluation',
      )
    },
  )

  it('has no button once every step is done', async () => {
    open(busyOverview)
    await screen.findByRole('region', { name: 'Where to start' })

    expect(within(intro()).queryByRole('link')).toBeNull()
  })
})

describe('the number tiles', () => {
  const tile = (label: string) => screen.getByRole('link', { name: new RegExp(`^${label}: `) })

  it('counts each section, with a note, and opens it', async () => {
    open(busyOverview)
    await screen.findByRole('region', { name: 'Where to start' })

    expect(tile('Agents')).toHaveAccessibleName('Agents: 3, Naive 1, Hybrid 1, Agentic 1')
    expect(within(tile('Agents')).getByText('3')).toBeInTheDocument()
    expect(within(tile('Agents')).getByText('Naive 1, Hybrid 1, Agentic 1')).toBeInTheDocument()
    expect(tile('Agents')).toHaveAttribute('href', '/agent')
    expect(tile('Chats')).toHaveAccessibleName(/^Chats: 7, Latest /)
    expect(tile('Chats')).toHaveAttribute('href', '/chat')
    expect(tile('Knowledge bases')).toHaveAccessibleName(
      'Knowledge bases: 2, 12 documents, 500 sections',
    )
    expect(within(tile('Knowledge bases')).getByText('2')).toBeInTheDocument()
    expect(
      within(tile('Knowledge bases')).getByText('12 documents, 500 sections'),
    ).toBeInTheDocument()
    expect(tile('Knowledge bases')).toHaveAttribute('href', '/knowledge-base')
    expect(tile('Evaluation sets')).toHaveAccessibleName(/^Evaluation sets: 1, Latest run /)
    expect(tile('Evaluation sets')).toHaveAttribute('href', '/evaluation')
  })

  it('says what is missing in a new app, and when a set has no runs', async () => {
    open(emptyOverview)
    await screen.findByRole('region', { name: 'Where to start' })

    expect(tile('Agents')).toHaveAccessibleName('Agents: 0, None yet')
    expect(tile('Chats')).toHaveAccessibleName('Chats: 0, None yet')
    expect(tile('Knowledge bases')).toHaveAccessibleName('Knowledge bases: 0, None yet')
    expect(within(tile('Knowledge bases')).getByText('None yet')).toBeInTheDocument()
    expect(tile('Evaluation sets')).toHaveAccessibleName(
      'Evaluation sets: 0, Benchmark not imported',
    )
  })

  it('leaves out modes with no agents', async () => {
    open({
      ...emptyOverview,
      agents: { total: 2, byMode: { NAIVE: 0, HYBRID: 2, AGENTIC: 0 }, items: [] },
      evaluation: { datasets: 1, latestRun: null, latestScoring: null },
    } satisfies Overview)
    await screen.findByRole('region', { name: 'Where to start' })

    expect(tile('Agents')).toHaveAccessibleName('Agents: 2, Hybrid 2')
    expect(tile('Evaluation sets')).toHaveAccessibleName('Evaluation sets: 1, No runs yet')
  })
})

describe('the parts', () => {
  it('says what each empty part needs, with a link to make it', async () => {
    open(emptyOverview)
    await screen.findByRole('region', { name: 'Where to start' })

    expect(screen.getByText(/No agents yet\./)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Make an agent' })).toHaveAttribute('href', '/agent')
    // Stretched to the intro's height, the note sits in the middle of the card.
    expect(screen.getByText('No chats yet. A chat needs an agent first.')).toHaveClass(
      'flex',
      'items-center',
      'justify-center',
    )
    expect(
      screen
        .getAllByRole('link', { name: 'Make a knowledge base' })
        .map((link) => link.getAttribute('href')),
    ).toEqual(['/knowledge-base', '/knowledge-base'])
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
    const plain = within(agents).getByRole('link', { name: 'Plain Naive' })
    expect(plain).toHaveAttribute('href', '/agent/a1')
    expect(plain).toHaveClass('text-ink')
  })

  it('splits the mode bar by the share of agents in each mode, leaving out modes with none', async () => {
    open({
      ...busyOverview,
      agents: { ...busyOverview.agents, total: 4, byMode: { NAIVE: 1, HYBRID: 0, AGENTIC: 3 } },
    } satisfies Overview)
    const bar = await screen.findByRole('img', { name: 'Agents by mode' })

    expect(
      Array.from(bar.querySelectorAll<HTMLElement>(':scope > span'), (part) => part.style.width),
    ).toEqual(['25%', '75%'])
    const legend = bar.nextElementSibling as HTMLElement
    expect(legend).toHaveTextContent('Naive 1Agentic 3')
    expect(legend).not.toHaveTextContent('Hybrid')
  })

  it('shows a list time, with the full time on hover', async () => {
    const at = '2026-12-25T09:00:00'
    open({
      ...busyOverview,
      chats: {
        ...busyOverview.chats,
        recent: [{ ...busyOverview.chats.recent[0], updatedAt: at }],
      },
    })
    const chats = await screen.findByRole('region', { name: /^Carry on/ })
    const time = chats.querySelector('time')

    expect(time).toHaveTextContent(formatListTime(at))
    expect(time).not.toHaveTextContent(at)
    expect(time).toHaveAttribute('title', formatApiTimestamp(at))
  })

  it('leads the chats with the latest, naming a deleted agent and an untitled chat', async () => {
    open(busyOverview)
    const chats = await screen.findByRole('region', { name: /^Carry on/ })
    // The card is as tall as the intro beside it: the row stretches both (ADR 106, amended 2026-12-25).
    expect(chats.parentElement).toHaveClass('grid')
    expect(chats.parentElement?.className).not.toMatch(/items-/)
    // Each part is a card on the page's ground.
    expect(chats).toHaveClass('rounded-ui', 'border', 'border-line', 'bg-surface')
    // Its heading carries the card's link at the far end.
    const heading = within(chats).getByRole('heading', { name: /^Carry on/ })
    expect(heading).toHaveClass('flex', 'justify-between', 'font-semibold')
    expect(within(heading).getByRole('link', { name: 'New chat' })).toHaveClass(
      'text-ink',
      'hover:underline',
    )
    // Three chats share the card's height at once, and the rest scroll inside it.
    const list = within(chats).getByRole('list', { name: 'Latest chats' })
    // basis-0: the list adds nothing to the row's height, so the intro sets it.
    expect(list).toHaveClass('flex-1', 'basis-0', 'min-h-48', 'overflow-y-auto')
    expect(within(list).getAllByRole('listitem')[0]).toHaveClass('h-1/3', 'shrink-0')

    const links = within(chats).getAllByRole('link')
    expect(links[0]).toHaveAttribute('href', '/chat/new')
    expect(links[1]).toHaveAttribute('href', '/chat/c1')
    expect(links[1]).toHaveTextContent('Refund rules')
    expect(links[1]).toHaveTextContent('Planner')
    expect(links[1].querySelector('time')).toHaveAttribute('datetime', '2026-12-25T09:00:00Z')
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

  it('draws empty bars for a column of zeros', async () => {
    open({
      ...busyOverview,
      knowledgeBases: {
        total: 2,
        documents: 0,
        items: [
          { id: 'k1', name: 'Handbook', documents: 0, sections: 0 },
          { id: 'k2', name: 'Notes', documents: 0, sections: 0 },
        ],
      },
    } satisfies Overview)
    const kbs = await screen.findByRole('region', { name: /knowledge base/i })
    // A zero is a muted "none", not a 0.
    const zeros = within(kbs).getAllByText('none')
    expect(zeros).toHaveLength(4)
    zeros.forEach((zero) => expect(zero).toHaveClass('text-muted'))

    await userEvent.click(within(kbs).getByRole('button', { name: 'Sections' }))
    expect(
      within(kbs)
        .getAllByTestId('kb-bar')
        .map((bar) => bar.style.width),
    ).toEqual(['0%', '0%'])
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
      '/evaluation/d1',
    )
    expect(within(evaluation).getByRole('row', { name: /^Run/ })).toHaveTextContent(
      'Planner Agentic, fixture-2026.1',
    )
    expect(within(evaluation).queryByRole('link', { name: 'an earlier run' })).toBeNull()
    // The date sits on its own line under the status, in the same cell (ADR 106).
    const status = within(evaluation).getAllByText('Completed, 60 of 60')[0]
    expect(status.parentElement?.querySelector('time')).not.toBeNull()
    // The run's and the scoring's status each stay on one line, whatever the column's width.
    for (const each of within(evaluation).getAllByText(/^Completed, \d+ of \d+$/)) {
      expect(each).toHaveClass('block', 'whitespace-nowrap')
    }
    expect(
      within(evaluation).getByRole('row', { name: /^Run/ }).querySelectorAll('td'),
    ).toHaveLength(2)
  })

  it('names the run a scoring belongs to when it is not the latest run', async () => {
    open({
      ...busyOverview,
      evaluation: {
        ...busyOverview.evaluation,
        latestScoring: { ...busyOverview.evaluation.latestScoring!, runId: 'r0' },
      },
    } satisfies Overview)
    const evaluation = await screen.findByRole('region', { name: /^Latest evaluation/ })

    expect(within(evaluation).getByRole('link', { name: 'an earlier run' })).toHaveAttribute(
      'href',
      '/evaluation/run/r0',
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
    const runCell = within(evaluation).getByRole('link', { name: 'Retrieval run' }).closest('td')!
    expect(runCell.textContent).toBe('Retrieval run, fixture-2026.1')
    expect(within(evaluation).getByText('Not scored')).toBeInTheDocument()
  })
})
