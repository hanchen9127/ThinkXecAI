import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { type ApiCall, deferred, fakeApi } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { NAIVE, RAG_MODES, TWO_RAG_MODES } from '../test/ragModes'
import { TOOLS } from '../test/tools'

const storeAnalyst = {
  id: 'a1',
  name: 'Store analyst',
  description: 'Answers questions about orders.',
  model: 'deepseek-chat',
  ragMode: 'NAIVE',
  allowedTools: [],
  allowedKbs: [],
  chatOptions: { temperature: 0.7, topP: 1, messageLength: 10 },
  systemPrompt: null,
  createdAt: '2026-11-01T03:00:00',
  updatedAt: '2026-11-02T03:10:00',
}

function backend(extra: Record<string, (call: ApiCall) => unknown> = {}) {
  let agents: object[] = [storeAnalyst]
  const api = fakeApi({
    'GET /agents': () => agents,
    'GET /knowledge-bases': [{ id: 'k1', name: 'Store policies' }],
    'GET /chat-sessions': [],
    'GET /tools': TOOLS,
    'GET /rag-modes': RAG_MODES,
    'GET /chat-sessions/agent/a1': [{ id: 's1' }, { id: 's2' }],
    'POST /agents': ({ body }) => {
      const created = { ...storeAnalyst, ...(body as object), id: 'a2' }
      agents = [created, ...agents]
      return created
    },
    'PATCH /agents/a1': ({ body }) => {
      // Like the backend, chat options are merged field by field (ADR 015).
      const patch = body as { chatOptions?: object }
      const updated = {
        ...storeAnalyst,
        ...patch,
        chatOptions: { ...storeAnalyst.chatOptions, ...patch.chatOptions },
      }
      agents = [updated]
      return updated
    },
    'DELETE /agents/a1': () => {
      agents = []
      return null
    },
    ...extra,
  })
  return api
}

function sent(api: { calls: ApiCall[] }, method: string) {
  return api.calls.filter((c) => c.method === method)
}

async function openMenuItem(agentName: string, item: string) {
  await userEvent.click(
    await screen.findByRole('button', { name: `More actions for ${agentName}` }),
  )
  await userEvent.click(await screen.findByRole('menuitem', { name: item }))
}

describe('focus around the dialogs (Phase 14, D6)', () => {
  it('goes back to New agent when its dialog closes with Esc', async () => {
    backend()
    renderApp('/agent')

    const opener = await screen.findByRole('button', { name: 'New agent' })
    await userEvent.click(opener)
    await screen.findByRole('dialog', { name: 'New agent' })
    await userEvent.keyboard('{Escape}')

    await waitFor(() => expect(opener).toHaveFocus())
  })

  it('goes back to the menu button after a dialog opened from its menu closes', async () => {
    backend()
    renderApp('/agent/a1')

    const opener = await screen.findByRole('button', { name: 'More actions' })
    await userEvent.click(opener)
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Delete' }))
    const dialog = await screen.findByRole('dialog', { name: /Delete/ })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))

    await waitFor(() => expect(opener).toHaveFocus())
  })

  it("goes back to a list row's menu button after its Edit dialog closes", async () => {
    backend()
    renderApp('/agent')

    await openMenuItem('Store analyst', 'Edit')
    const dialog = await screen.findByRole('dialog', { name: 'Edit Store analyst' })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))

    await waitFor(() =>
      expect(screen.getByRole('button', { name: 'More actions for Store analyst' })).toHaveFocus(),
    )
  })

  it('leaves focus to the new page when saving opened one', async () => {
    backend()
    renderApp('/agent')

    await userEvent.click(await screen.findByRole('button', { name: 'New agent' }))
    const dialog = await screen.findByRole('dialog', { name: 'New agent' })
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Trip planner')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create agent' }))

    const heading = await screen.findByRole('heading', { level: 1, name: 'Trip planner' })
    await waitFor(() => expect(heading).toHaveFocus())
  })
})

describe('creating an agent', () => {
  it('sends the whole form and opens the new agent', async () => {
    const api = backend()
    renderApp('/agent')

    await userEvent.click(await screen.findByRole('button', { name: 'New agent' }))
    const dialog = await screen.findByRole('dialog', { name: 'New agent' })
    await userEvent.type(within(dialog).getByLabelText('Name'), '  Trip planner ')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create agent' }))

    expect(
      await screen.findByRole('heading', { level: 1, name: 'Trip planner' }),
    ).toBeInTheDocument()
    expect(sent(api, 'POST')[0].body).toEqual({
      name: 'Trip planner',
      model: 'deepseek-chat',
      ragMode: 'NAIVE',
      allowedTools: [],
      allowedKbs: [],
      chatOptions: { temperature: 0.7, topP: 1, messageLength: 10 },
    })
  })

  it('asks for a name before sending anything, from any section', async () => {
    const api = backend()
    renderApp('/agent')

    await userEvent.click(await screen.findByRole('button', { name: 'New agent' }))
    const dialog = await screen.findByRole('dialog', { name: 'New agent' })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Model' }))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create agent' }))

    expect(within(dialog).getByText('Enter a name.')).toBeInTheDocument()
    expect(within(dialog).getByLabelText('Name')).toHaveAttribute('aria-invalid', 'true')
    expect(within(dialog).getByRole('button', { name: 'Basics' })).toHaveAttribute(
      'aria-current',
      'step',
    )
    expect(sent(api, 'POST')).toEqual([])
  })

  it('keeps what was typed in one section while another is open', async () => {
    backend()
    renderApp('/agent')

    await userEvent.click(await screen.findByRole('button', { name: 'New agent' }))
    const dialog = await screen.findByRole('dialog', { name: 'New agent' })
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Trip planner')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Chat options' }))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Basics' }))

    expect(within(dialog).getByLabelText('Name')).toHaveValue('Trip planner')
  })

  it('offers the optional tools by label, with their descriptions, and names the rest', async () => {
    const api = backend()
    renderApp('/agent')

    await userEvent.click(await screen.findByRole('button', { name: 'New agent' }))
    const dialog = await screen.findByRole('dialog', { name: 'New agent' })
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Mailer')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Tools' }))
    expect(
      within(dialog).getByText('Every agent also has: Sample city, Date, Sample weather.'),
    ).toBeInTheDocument()
    await userEvent.click(within(dialog).getByRole('combobox'))
    // only what can be chosen: a tool every agent has is not an option
    expect(await screen.findByText('Email.')).toBeInTheDocument()
    expect(screen.queryByText('Date.')).toBeNull()
    await userEvent.click(screen.getByText('Email.'))
    expect(within(dialog).getByRole('button', { name: 'Remove Email' })).toBeInTheDocument()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create agent' }))

    await waitFor(() => expect(sent(api, 'POST')).toHaveLength(1))
    expect(sent(api, 'POST')[0].body).toMatchObject({ allowedTools: ['emailTool'] })
  })
})

describe('editing an agent', () => {
  it('sends only the changed fields', async () => {
    const api = backend()
    renderApp('/agent/a1')

    await openMenuItem('Store analyst', 'Edit')
    const dialog = await screen.findByRole('dialog', { name: 'Edit Store analyst' })
    const name = within(dialog).getByLabelText('Name')
    await userEvent.clear(name)
    await userEvent.type(name, 'Shop analyst')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Chat options' }))
    // The slider reads the legacy keyCode, which user-event does not set in jsdom.
    fireEvent.keyDown(within(dialog).getByRole('slider', { name: 'Remembered messages' }), {
      key: 'ArrowRight',
      keyCode: 39,
    })
    expect(within(dialog).getByText('11')).toBeInTheDocument()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save changes' }))

    await waitFor(() => expect(sent(api, 'PATCH')).toHaveLength(1))
    expect(sent(api, 'PATCH')[0].body).toEqual({
      name: 'Shop analyst',
      chatOptions: { messageLength: 11 },
    })
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Shop analyst' }),
    ).toBeInTheDocument()
  })

  // Scenario: The sliders stop where every model does (ADR 076)
  it('stops temperature at 1.9 and top P at 0.05, with no note', async () => {
    const api = backend()
    renderApp('/agent/a1')

    await openMenuItem('Store analyst', 'Edit')
    const dialog = await screen.findByRole('dialog', { name: 'Edit Store analyst' })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Chat options' }))
    // End and Home move a slider to its ends; the slider reads the legacy keyCode.
    fireEvent.keyDown(within(dialog).getByRole('slider', { name: 'Temperature' }), {
      key: 'End',
      keyCode: 35,
    })
    fireEvent.keyDown(within(dialog).getByRole('slider', { name: 'Top P' }), {
      key: 'Home',
      keyCode: 36,
    })
    expect(within(dialog).getByText('1.9')).toBeInTheDocument()
    expect(within(dialog).getByText('0.05')).toBeInTheDocument()
    expect(within(dialog).queryByText(/not yet used/)).toBeNull()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save changes' }))

    await waitFor(() => expect(sent(api, 'PATCH')).toHaveLength(1))
    expect(sent(api, 'PATCH')[0].body).toEqual({ chatOptions: { temperature: 1.9, topP: 0.05 } })
  })

  it('sends nothing when nothing changed', async () => {
    const api = backend()
    renderApp('/agent/a1')

    await userEvent.click(await screen.findByRole('button', { name: 'Edit' }))
    const dialog = await screen.findByRole('dialog', { name: 'Edit Store analyst' })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save changes' }))

    await waitFor(() =>
      expect(screen.queryByRole('dialog', { name: 'Edit Store analyst' })).toBeNull(),
    )
    expect(sent(api, 'PATCH')).toEqual([])
  })

  it("shows the backend's refusal and stays open", async () => {
    backend({
      'PATCH /agents/a1': () => {
        throw { code: 400, message: 'allowedTools: not an optional tool: terminate' }
      },
    })
    renderApp('/agent/a1')

    await userEvent.click(await screen.findByRole('button', { name: 'Edit' }))
    const dialog = await screen.findByRole('dialog', { name: 'Edit Store analyst' })
    await userEvent.type(within(dialog).getByLabelText('Description'), ' More.')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save changes' }))

    // what failed, then the backend's reason, which names the field (a 400)
    const alert = await within(dialog).findByRole('alert')
    expect(alert).toHaveTextContent("Couldn't save the agent.")
    expect(alert).toHaveTextContent('allowedTools: not an optional tool: terminate.')
    expect(screen.getByRole('dialog', { name: 'Edit Store analyst' })).toBeInTheDocument()
  })
})

describe('choosing a RAG mode (ADR 071)', () => {
  async function openKnowledge(
    path = '/agent',
    open = () => screen.findByRole('button', { name: 'New agent' }),
  ) {
    renderApp(path)
    await userEvent.click(await open())
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Knowledge' }))
    return dialog
  }

  // Scenario: One registered mode is one chosen card
  it('shows the one registered mode as a chosen card above the knowledge bases', async () => {
    backend({ 'GET /rag-modes': () => [NAIVE] })
    const dialog = await openKnowledge()

    const group = within(dialog).getByRole('radiogroup', { name: 'RAG mode' })
    const radios = within(group).getAllByRole('radio')
    expect(radios).toHaveLength(1)
    expect(radios[0]).toBeChecked()
    expect(radios[0].closest('label')).toHaveTextContent(
      'NaiveSearches your knowledge bases with each question, then answers.',
    )
    const knowledgeBases = within(dialog).getByLabelText('Knowledge bases')
    expect(group.compareDocumentPosition(knowledgeBases)).toBe(Node.DOCUMENT_POSITION_FOLLOWING)
    // The mode says how they are searched; the field has no hint of its own any more.
    expect(within(dialog).queryByText(/Searched before every answer/)).toBeNull()
  })

  // Scenarios: A card is chosen by clicking it; A new agent gets the default mode
  it('starts from the mode marked default, not the first listed, and sends the one clicked', async () => {
    const api = backend({ 'GET /rag-modes': () => TWO_RAG_MODES })
    const dialog = await openKnowledge()

    const simple = within(dialog).getByRole('radio', { name: /^Simple/ })
    const naive = within(dialog).getByRole('radio', { name: /^Naive/ })
    expect(naive).toBeChecked()
    expect(simple).not.toBeChecked()
    await userEvent.click(within(dialog).getByText('Simple'))
    expect(simple).toBeChecked()
    expect(naive).not.toBeChecked()

    await userEvent.click(within(dialog).getByRole('button', { name: 'Basics' }))
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Trip planner')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create agent' }))
    await waitFor(() => expect(sent(api, 'POST')).toHaveLength(1))
    expect(sent(api, 'POST')[0].body).toMatchObject({ ragMode: 'SIMPLE' })
  })

  // Scenario: An unchanged mode is not sent (and a changed one is)
  it("starts an edit from the agent's mode and sends it once changed", async () => {
    const api = backend({ 'GET /rag-modes': () => TWO_RAG_MODES })
    const dialog = await openKnowledge('/agent/a1', () =>
      screen.findByRole('button', { name: 'Edit' }),
    )

    expect(within(dialog).getByRole('radio', { name: /^Naive/ })).toBeChecked()
    await userEvent.click(within(dialog).getByRole('radio', { name: /^Simple/ }))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save changes' }))

    await waitFor(() => expect(sent(api, 'PATCH')).toHaveLength(1))
    expect(sent(api, 'PATCH')[0].body).toEqual({ ragMode: 'SIMPLE' })
  })

  it('says the modes are loading', async () => {
    const modes = deferred<unknown>()
    backend({ 'GET /rag-modes': () => modes.promise })
    const dialog = await openKnowledge()

    expect(within(dialog).getByText('Loading RAG modes…')).toBeInTheDocument()
    modes.resolve(RAG_MODES)
    expect(await within(dialog).findByRole('radio', { name: /^Naive/ })).toBeChecked()
  })

  // Scenario: The modes failed to load
  it('says the modes failed to load and leaves the mode out, so the backend default applies', async () => {
    const api = backend({
      'GET /rag-modes': () => {
        throw { code: 500, message: 'Internal server error' }
      },
    })
    const dialog = await openKnowledge()

    expect(await within(dialog).findByText(/^Couldn't load the RAG modes\./)).toBeInTheDocument()
    expect(within(dialog).queryByRole('radio')).toBeNull()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Basics' }))
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Trip planner')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create agent' }))
    await waitFor(() => expect(sent(api, 'POST')).toHaveLength(1))
    expect(sent(api, 'POST')[0].body).not.toHaveProperty('ragMode')
  })

  it('says why the modes failed in an alert and loads them again on request', async () => {
    let fail = true
    backend({
      'GET /rag-modes': () => {
        if (fail) throw { code: 500, message: 'Internal server error' }
        return RAG_MODES
      },
    })
    const dialog = await openKnowledge()

    const alert = await within(dialog).findByRole('alert')
    expect(alert).toHaveTextContent("Couldn't load the RAG modes.")
    fail = false
    await userEvent.click(within(alert).getByRole('button', { name: 'Try again' }))

    expect(await within(dialog).findByRole('radio', { name: /^Naive/ })).toBeChecked()
    expect(within(dialog).queryByRole('alert')).toBeNull()
  })
})

describe('deleting an agent', () => {
  it('puts the cursor in the name field of the delete dialog', async () => {
    backend()
    renderApp('/agent/a1')

    await userEvent.click(await screen.findByRole('button', { name: 'More actions' }))
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Delete' }))

    const dialog = await screen.findByRole('dialog', { name: 'Delete Store analyst?' })
    await waitFor(() =>
      expect(within(dialog).getByLabelText('Type Store analyst to confirm')).toHaveFocus(),
    )
  })

  it('says what happens to its chats and asks for its name', async () => {
    backend()
    renderApp('/agent/a1')

    await userEvent.click(await screen.findByRole('button', { name: 'More actions' }))
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Delete' }))
    const dialog = await screen.findByRole('dialog', { name: 'Delete Store analyst?' })

    expect(
      await within(dialog).findByText(
        "Its 2 chats stay readable, but you can't send new messages in them. This can't be undone.",
      ),
    ).toBeInTheDocument()
    const confirm = within(dialog).getByRole('button', { name: 'Delete agent' })
    expect(confirm).toBeDisabled()
    await userEvent.type(
      within(dialog).getByLabelText('Type Store analyst to confirm'),
      'store analyst',
    )
    expect(confirm).toBeDisabled()
  })

  it('deletes after the exact name, leaves its profile, and reloads the chats', async () => {
    const api = backend()
    renderApp('/agent/a1')

    await openMenuItem('Store analyst', 'Delete')
    const dialog = await screen.findByRole('dialog', { name: 'Delete Store analyst?' })
    await userEvent.type(
      within(dialog).getByLabelText('Type Store analyst to confirm'),
      'Store analyst',
    )
    await userEvent.click(within(dialog).getByRole('button', { name: 'Delete agent' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Agents' })).toBeInTheDocument()
    expect(sent(api, 'DELETE').map((c) => c.path)).toEqual(['/agents/a1'])
    await waitFor(() =>
      expect(api.calls.filter((c) => c.path === '/chat-sessions')).toHaveLength(2),
    )
  })
})
