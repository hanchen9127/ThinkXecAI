import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it } from 'vitest'
import { completedRun, fixtureDataset } from './test/evaluation'
import { fakeApi } from './test/fakeApi'
import { emptyOverview } from './test/overview'
import { renderApp } from './test/renderApp'

function renderAt(path: string) {
  return renderApp(path)
}

beforeEach(() => {
  fakeApi({
    'GET /agents': [],
    'GET /knowledge-bases': [],
    'GET /chat-sessions': [],
    'GET /eval/datasets': [],
    'GET /benchmark/import': [],
    'GET /overview': emptyOverview,
  })
})

function currentSection() {
  const nav = screen.getByRole('navigation', { name: 'Main' })
  return Array.from(nav.querySelectorAll('[aria-current="page"]'), (link) =>
    link.getAttribute('aria-label'),
  )
}

describe('moving between pages', () => {
  const entering = () => document.querySelector('main [data-entering]')

  it('moves nothing on the first page, then fades in each page the user opens', async () => {
    renderAt('/agent')
    await screen.findByRole('heading', { level: 1, name: 'Agents' })
    expect(entering()).toBeNull()

    await userEvent.click(screen.getByRole('link', { name: 'Knowledge bases' }))
    await screen.findByRole('heading', { level: 1, name: 'Knowledge bases' })
    expect(entering()).not.toBeNull()
  })

  it('puts every page in the centred column', async () => {
    renderAt('/agent')
    const heading = await screen.findByRole('heading', { level: 1, name: 'Agents' })
    expect(heading.parentElement).toHaveClass('mx-auto', 'max-w-230')
  })
})

describe('routes', () => {
  it.each([
    ['/agent', 'Agents', 'Agents'],
    ['/chat', 'New chat', 'Chats'],
    ['/chat/5b0c', 'Chat not found', 'Chats'],
    ['/knowledge-base', 'Knowledge bases', 'Knowledge bases'],
    ['/knowledge-base/7a1e', 'Knowledge base not found', 'Knowledge bases'],
    ['/evaluation', 'Evaluation', 'Evaluation'],
    ['/evaluation/d1', 'Dataset not found', 'Evaluation'],
    ['/evaluation/run/r1', 'Run not found', 'Evaluation'],
  ])('%s shows %j with %s open in the side menu', async (path, heading, section) => {
    renderAt(path)

    expect(await screen.findByRole('heading', { level: 1, name: heading })).toBeInTheDocument()
    expect(currentSection()).toEqual([section])
    expect(screen.getByRole('region', { name: section })).toBeInTheDocument()
  })

  it('shows a not-found page for an unknown path, with no section open', async () => {
    renderAt('/settings')

    expect(
      await screen.findByRole('heading', { level: 1, name: 'Page not found' }),
    ).toBeInTheDocument()
    expect(currentSection()).toEqual([])
    expect(screen.getByRole('link', { name: 'Start a chat' })).toHaveAttribute('href', '/chat/new')
  })

  it('opens the overview at the root, marked in the side menu, with no list panel', async () => {
    renderAt('/')

    expect(await screen.findByRole('heading', { level: 1, name: 'ThinkXecAI' })).toBeInTheDocument()
    expect(currentSection()).toEqual(['Overview'])
    expect(document.querySelector('aside')).toBeNull()
  })

  it('always shows the full product name: in the list panel, and in the top bar of a narrow screen', () => {
    renderAt('/chat')

    expect(screen.getAllByText('ThinkXecAI')).toHaveLength(2)
  })
})

describe('focus (Phase 14, D6)', () => {
  it('starts the tab order with a link that skips to the page', async () => {
    renderAt('/agent')
    await screen.findByRole('heading', { level: 1, name: 'Agents' })

    await userEvent.tab()
    const skip = screen.getByRole('link', { name: 'Skip to content' })
    expect(skip).toHaveFocus()
    await userEvent.click(skip)
    expect(screen.getByRole('main')).toHaveFocus()
  })

  it('moves focus to the heading of a page the user opens, not on the first page', async () => {
    renderAt('/agent')
    const first = await screen.findByRole('heading', { level: 1, name: 'Agents' })
    expect(first).not.toHaveFocus()

    await userEvent.click(screen.getByRole('link', { name: 'Knowledge bases' }))
    const heading = await screen.findByRole('heading', { level: 1, name: 'Knowledge bases' })
    await waitFor(() => expect(heading).toHaveFocus())
  })
})

describe('the shell (ADR 063)', () => {
  const panel = () => document.querySelector('aside')!

  it('is as tall as the window and lets the list and the page scroll on their own', () => {
    const { container } = renderAt('/chat')

    expect(container.firstElementChild).toHaveClass('h-dvh', 'overflow-hidden')
    expect(panel()).toHaveClass('overflow-y-auto')
    expect(screen.getByRole('main')).toHaveClass('overflow-y-auto')
  })

  it.each(['/agent', '/chat', '/knowledge-base', '/evaluation'])(
    'shows the list alone at %s on a narrow screen, and both on a wide one',
    (path) => {
      renderAt(path)

      expect(panel()).toHaveClass('flex', 'wide:flex')
      expect(screen.getByRole('main')).toHaveClass('hidden', 'wide:flex')
    },
  )

  it.each([
    '/chat/new',
    '/chat/s1',
    '/agent/a1',
    '/knowledge-base/k1',
    '/evaluation/d1',
    '/evaluation/run/r1',
    '/settings',
  ])('shows the page alone at %s on a narrow screen, and both on a wide one', (path) => {
    renderAt(path)

    expect(panel()).toHaveClass('hidden', 'wide:flex')
    expect(screen.getByRole('main')).toHaveClass('flex', 'wide:flex')
  })

  it.each([
    ['/evaluation/d1', 'fixture-2026.1'],
    ['/evaluation/run/r1', 'Run of fixture-2026.1'],
  ])(
    'gives %s no arrow back to the list: evaluation pages are for wide screens',
    async (path, heading) => {
      fakeApi({
        'GET /agents': [],
        'GET /knowledge-bases': [],
        'GET /chat-sessions': [],
        'GET /eval/datasets': [fixtureDataset],
        'GET /eval/runs/r1': completedRun,
      })
      renderAt(path)

      await screen.findByRole('heading', { level: 1, name: heading })
      expect(screen.queryByRole('link', { name: 'Back to datasets' })).toBeNull()
    },
  )

  it('opens a new chat at /chat/new', async () => {
    renderAt('/chat/new')

    expect(await screen.findByRole('heading', { level: 1, name: 'New chat' })).toBeInTheDocument()
  })

  it('leads a new chat back to the list of chats', async () => {
    renderAt('/chat/new')

    expect(await screen.findByRole('link', { name: 'Back to chats' })).toHaveAttribute(
      'href',
      '/chat',
    )
  })
})

describe('side menu', () => {
  it('links each section to its route', () => {
    renderAt('/chat')

    expect(screen.getByRole('link', { name: 'Overview' })).toHaveAttribute('href', '/')
    expect(screen.getByRole('link', { name: 'Agents' })).toHaveAttribute('href', '/agent')
    expect(screen.getByRole('link', { name: 'Chats' })).toHaveAttribute('href', '/chat')
    expect(screen.getByRole('link', { name: 'Knowledge bases' })).toHaveAttribute(
      'href',
      '/knowledge-base',
    )
    expect(screen.getByRole('link', { name: 'Evaluation' })).toHaveAttribute('href', '/evaluation')
  })

  it('lists the sections in order, with only the open one marked', () => {
    renderAt('/chat/s1')

    const nav = screen.getByRole('navigation', { name: 'Main' })
    expect(
      within(nav)
        .getAllByRole('link')
        .map((link) => link.getAttribute('aria-label')),
    ).toEqual(['Overview', 'Agents', 'Chats', 'Knowledge bases', 'Evaluation'])
    expect(currentSection()).toEqual(['Chats'])
  })

  it('opens the section that is clicked', async () => {
    renderAt('/chat')

    await userEvent.click(screen.getByRole('link', { name: 'Knowledge bases' }))

    // Navigation waits for the next page's lazy code, so the section changes a moment after the click.
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Knowledge bases' }),
    ).toBeInTheDocument()
    expect(currentSection()).toEqual(['Knowledge bases'])
  })
})
