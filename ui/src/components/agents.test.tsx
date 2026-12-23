import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { type Route, deferred, fakeApi } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { RAG_MODES } from '../test/ragModes'
import { TOOL_PACKS } from '../test/toolPacks'
import { TOOLS } from '../test/tools'

const storeAnalyst = {
  id: 'a1',
  name: 'Store analyst',
  description: 'Answers questions about orders and stock.',
  model: 'deepseek-flash',
  ragMode: 'NAIVE',
  allowedTools: ['dataBaseTool', 'emailTool'],
  allowedToolPacks: [],
  allowedKbs: ['k1'],
  chatOptions: { temperature: 0.7, topP: 1, messageLength: 10 },
  systemPrompt: 'You are a careful analyst.\nPrefer data over guesses.',
  createdAt: '2026-11-01T03:00:00',
  updatedAt: '2026-11-02T03:10:00',
}
const tripPlanner = {
  ...storeAnalyst,
  id: 'a2',
  name: 'Trip planner',
  description: null,
  model: 'qwen3.8-flash',
  allowedTools: [],
  allowedKbs: [],
  systemPrompt: null,
}

function backend(
  agents: object[] = [storeAnalyst, tripPlanner],
  tools: Route = TOOLS,
  ragModes: Route = RAG_MODES,
  toolPacks: Route = TOOL_PACKS,
) {
  return fakeApi({
    'GET /agents': agents,
    'GET /knowledge-bases': [{ id: 'k1', name: 'Store policies' }],
    'GET /chat-sessions': [],
    'GET /tools': tools,
    'GET /rag-modes': ragModes,
    'GET /tool-packs': toolPacks,
  })
}

function agentList() {
  return screen.getByRole('region', { name: 'Agents' })
}

describe('agent list', () => {
  it('summarises each agent as model and counts', async () => {
    backend()
    renderApp('/agent')

    const list = agentList()
    expect(await within(list).findByRole('link', { name: 'Store analyst' })).toHaveAttribute(
      'href',
      '/agent/a1',
    )
    // the two it chose and the three every agent has, as the profile lists them (ADR 065)
    expect(within(list).getByRole('button', { name: '5 tools' })).toHaveAttribute(
      'aria-expanded',
      'false',
    )
    expect(within(list).getByRole('button', { name: '1 knowledge base' })).toBeInTheDocument()
    expect(within(list).getByRole('button', { name: '5 tools' })).toHaveClass('h-6')
    expect(within(list).getByRole('button', { name: '3 tools' })).toBeInTheDocument()
    expect(within(list).getByText('no knowledge bases')).not.toHaveAttribute('aria-expanded')
    expect(within(list).queryByRole('button', { name: 'no knowledge bases' })).toBeNull()
  })

  it('opens a count into names and folds it again', async () => {
    backend()
    renderApp('/agent')
    const tools = await within(agentList()).findByRole('button', { name: '5 tools' })

    await userEvent.click(tools)

    expect(tools).toHaveAttribute('aria-expanded', 'true')
    const names = screen.getByRole('list', { name: 'Tools of Store analyst' })
    expect(
      within(names)
        .getAllByRole('listitem')
        .map((li) => li.textContent),
    ).toEqual(['Database', 'Email', 'Sample city', 'Date', 'Sample weather'])

    await userEvent.click(tools)

    expect(screen.queryByRole('list', { name: 'Tools of Store analyst' })).toBeNull()
  })

  it('names the knowledge bases, not their ids', async () => {
    backend()
    renderApp('/agent')

    await userEvent.click(
      await within(agentList()).findByRole('button', { name: '1 knowledge base' }),
    )

    expect(
      screen.getByRole('list', { name: 'Knowledge bases of Store analyst' }),
    ).toHaveTextContent('Store policies')
  })

  it('names a knowledge base missing from the list as unknown', async () => {
    backend([{ ...storeAnalyst, allowedKbs: ['k1', 'gone'] }])
    renderApp('/agent')

    await userEvent.click(
      await within(agentList()).findByRole('button', { name: '2 knowledge bases' }),
    )

    const names = screen.getByRole('list', { name: 'Knowledge bases of Store analyst' })
    expect(
      within(names)
        .getAllByRole('listitem')
        .map((li) => li.textContent),
    ).toEqual(['Store policies', 'Unknown knowledge base'])
  })

  it('marks the open agent', async () => {
    backend()
    renderApp('/agent/a2')

    expect(await within(agentList()).findByRole('link', { name: 'Trip planner' })).toHaveAttribute(
      'aria-current',
      'page',
    )
    expect(within(agentList()).getByRole('link', { name: 'Store analyst' })).not.toHaveAttribute(
      'aria-current',
    )
  })

  it('says so when there are no agents', async () => {
    backend([])
    renderApp('/agent')

    expect(await within(agentList()).findByText('No agents yet.')).toBeInTheDocument()
  })

  it('shows why the list failed and loads it again on request', async () => {
    let fail = true
    fakeApi({
      'GET /agents': () => {
        if (fail) throw { code: 500, message: 'Internal server error' }
        return [storeAnalyst]
      },
      'GET /knowledge-bases': [],
      'GET /chat-sessions': [],
    })
    renderApp('/agent')

    expect(await within(agentList()).findByRole('alert')).toHaveTextContent(
      "Couldn't load agents. The server ran into a problem. Try again; if it keeps happening, check the server log.",
    )
    fail = false
    await userEvent.click(within(agentList()).getByRole('button', { name: 'Try again' }))

    expect(
      await within(agentList()).findByRole('link', { name: 'Store analyst' }),
    ).toBeInTheDocument()
  })
})

describe('agent profile', () => {
  it('leads back to the list of agents, and stacks each value under its label on a narrow screen', async () => {
    backend()
    renderApp('/agent/a1')

    const back = await screen.findByRole('link', { name: 'Back to agents' })
    expect(back).toHaveAttribute('href', '/agent')
    expect(back.closest('header')).toHaveClass('sticky', 'wide:static')
    const label = within(screen.getByRole('region', { name: 'Setup' })).getByText('Model')
    expect(label).toHaveClass('w-full', 'wide:w-50')
  })

  it('shows how the agent is set up', async () => {
    backend()
    renderApp('/agent/a1')

    expect(
      await screen.findByRole('heading', { level: 1, name: 'Store analyst' }),
    ).toBeInTheDocument()
    const setup = screen.getByRole('region', { name: 'Setup' })
    const row = (term: string) => within(setup).getByText(term).nextElementSibling
    expect(row('Model')).toHaveTextContent('deepseek-flash')
    // chosen tools first, then every agent's, all by label (ADR 065)
    expect(row('Tools')).toHaveTextContent('DatabaseEmailSample cityDateSample weather')
    expect(within(row('Tools') as HTMLElement).getByText('Database')).not.toHaveAttribute(
      'data-always',
    )
    expect(within(row('Tools') as HTMLElement).getByText('Date')).toHaveAttribute('data-always')
    expect(row('Knowledge bases')).toHaveTextContent('Store policies')
    expect(row('Remembered messages')).toHaveTextContent('The last 10')
    // Scenario: The profile of an agent (no not-yet-used note since ADR 076)
    expect(row('Temperature, top P')).toHaveTextContent(/^0\.7, 1\.00$/)
    expect(row('Instructions')).toHaveTextContent(
      'You are a careful analyst. Prefer data over guesses.',
    )
    expect(within(setup).getByText(/^Updated /)).toHaveTextContent('Updated Nov 2, 2026')
  })

  // Scenario: A Naive agent's profile
  it('shows the RAG mode after the model, with its description, and not in the list', async () => {
    backend()
    renderApp('/agent/a1')

    const setup = await screen.findByRole('region', { name: 'Setup' })
    const mode = within(setup).getByText('RAG mode')
    expect(within(setup).getByText('Model').closest('div')?.nextElementSibling).toBe(
      mode.closest('div'),
    )
    expect(
      await within(mode.nextElementSibling as HTMLElement).findByText('Naive'),
    ).toBeInTheDocument()
    expect(mode.nextElementSibling).toHaveTextContent(
      'NaiveSearches your knowledge bases with each question, then answers.',
    )
    expect(within(agentList()).queryByText(/Naive/)).toBeNull()
  })

  // Scenario: The name stands in for the label
  it('names the mode by its stored name until the modes load', async () => {
    const modes = deferred<unknown>()
    backend(undefined, TOOLS, () => modes.promise)
    renderApp('/agent/a1')

    const setup = await screen.findByRole('region', { name: 'Setup' })
    const value = () => within(setup).getByText('RAG mode').nextElementSibling
    expect(value()).toHaveTextContent(/^NAIVE$/)

    modes.resolve(RAG_MODES)
    expect(await within(setup).findByText('Naive')).toBeInTheDocument()
  })

  it('says None for no knowledge bases and no instructions', async () => {
    backend()
    renderApp('/agent/a2')

    const setup = await screen.findByRole('region', { name: 'Setup' })
    expect(within(setup).getByText('Knowledge bases').nextElementSibling).toHaveTextContent('None')
    expect(within(setup).getByText('Instructions').nextElementSibling).toHaveTextContent('None')
    expect(within(setup).getByText('Data tool packs').nextElementSibling).toHaveTextContent(
      /^None$/,
    )
    expect(within(setup).getByText('Tools').nextElementSibling).toHaveTextContent(
      /^Sample cityDateSample weather$/,
    )
  })

  it('says the tools are loading, not that there are none, and counts none in the list', async () => {
    const tools = deferred<unknown>()
    backend(undefined, () => tools.promise)
    renderApp('/agent/a2')

    const setup = await screen.findByRole('region', { name: 'Setup' })
    expect(within(setup).getByText('Tools').nextElementSibling).toHaveTextContent('Loading tools…')
    // A count now would leave out the tools every agent has.
    expect(within(agentList()).queryByRole('button', { name: /tools?$/ })).toBeNull()

    tools.resolve(TOOLS)
    expect(await within(agentList()).findAllByRole('button', { name: /tools$/ })).toHaveLength(2)
  })

  it('says the tools failed to load and loads them again on request', async () => {
    let fail = true
    backend(undefined, () => {
      if (fail) throw { code: 500, message: 'Internal server error' }
      return TOOLS
    })
    renderApp('/agent/a2')

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent("Couldn't load the tools.")
    expect(within(agentList()).queryByRole('button', { name: /tools?$/ })).toBeNull()

    fail = false
    await userEvent.click(within(alert).getByRole('button', { name: 'Try again' }))
    const setup = screen.getByRole('region', { name: 'Setup' })
    expect(await within(setup).findByText('Sample city')).toBeInTheDocument()
  })

  // Scenarios: An Agentic agent's profile; Opening a pack's tools
  it("shows an Agentic agent's pack with its count, which opens its tools by group", async () => {
    backend([{ ...storeAnalyst, ragMode: 'AGENTIC', allowedToolPacks: ['payment_platform'] }])
    renderApp('/agent/a1')

    const setup = await screen.findByRole('region', { name: 'Setup' })
    const row = within(setup).getByText('Data tool packs').nextElementSibling as HTMLElement
    expect(await within(row).findByText('Payment platform')).toBeInTheDocument()
    expect(row).not.toHaveTextContent('Not used')
    const count = within(row).getByRole('button', { name: '20 tools' })
    expect(count).toHaveAttribute('aria-expanded', 'false')
    await userEvent.click(count)

    const tools = within(row).getByLabelText('Payment platform tools')
    expect(count).toHaveAttribute('aria-expanded', 'true')
    const groups = ['query_accounts', 'query_payments', 'query_webhooks', 'get_runtime_state']
    expect(
      within(tools)
        .getAllByRole('term')
        .map((term) => term.textContent),
    ).toEqual(groups)
    expect(
      within(tools)
        .getAllByRole('definition')
        .map((names) => names.textContent),
    ).toEqual(
      groups.map((group) =>
        TOOL_PACKS[0].tools
          .filter((tool) => tool.group === group)
          .map((tool) => tool.name)
          .join(', '),
      ),
    )
    await userEvent.click(count)
    expect(count).toHaveAttribute('aria-expanded', 'false')
    expect(within(row).queryAllByRole('term')).toHaveLength(0)
  })

  it('says a pack is not used in a mode that offers none', async () => {
    backend([{ ...storeAnalyst, ragMode: 'HYBRID', allowedToolPacks: ['payment_platform'] }])
    renderApp('/agent/a1')

    const setup = await screen.findByRole('region', { name: 'Setup' })
    const row = within(setup).getByText('Data tool packs').nextElementSibling as HTMLElement
    expect(await within(row).findByText('Payment platform')).toBeInTheDocument()
    expect(within(row).getByText('Not used in Hybrid')).toBeInTheDocument()
  })

  it('shows the stored pack names until the packs load', async () => {
    backend(
      [{ ...storeAnalyst, ragMode: 'AGENTIC', allowedToolPacks: ['payment_platform'] }],
      TOOLS,
      RAG_MODES,
      () => new Promise(() => {}),
    )
    renderApp('/agent/a1')

    const setup = await screen.findByRole('region', { name: 'Setup' })
    const row = within(setup).getByText('Data tool packs').nextElementSibling as HTMLElement
    expect(within(row).getByText('payment_platform')).toBeInTheDocument()
    expect(within(row).queryByRole('button')).toBeNull()
  })

  it('starts a chat with this agent chosen', async () => {
    backend()
    renderApp('/agent/a1')

    expect(await screen.findByRole('link', { name: 'Start chat' })).toHaveAttribute(
      'href',
      '/chat/new?agent=a1',
    )
  })

  it('says so when the agent does not exist', async () => {
    backend()
    renderApp('/agent/gone')

    expect(await screen.findByRole('heading', { name: 'Agent not found' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Back to agents' })).toHaveAttribute('href', '/agent')
  })

  it('opens when its name is clicked in the list', async () => {
    backend()
    renderApp('/agent')

    await userEvent.click(await within(agentList()).findByRole('link', { name: 'Trip planner' }))

    expect(screen.getByRole('heading', { level: 1, name: 'Trip planner' })).toBeInTheDocument()
  })
})
