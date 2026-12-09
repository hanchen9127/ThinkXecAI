import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { completedRun, fixtureCases, fixtureDataset, partialCase } from '../test/evaluation'
import { type Route, deferred, fakeApi } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'

function backend(routes: Record<string, Route> = {}) {
  return fakeApi({
    'GET /agents': [],
    'GET /knowledge-bases': [],
    'GET /chat-sessions': [],
    'GET /eval/datasets': [fixtureDataset],
    'GET /eval/datasets/d1/cases': fixtureCases,
    'GET /eval/runs?datasetId=d1': [],
    'GET /eval/strategies': ['naive', 'hybrid'],
    'GET /eval/runs/r9': { ...completedRun, id: 'r9', status: 'RUNNING', casesDone: 0 },
    ...routes,
  })
}

/** The dataset's page, once it has loaded. */
async function openDataset(path = '/evaluation/d1') {
  renderApp(path)
  await screen.findByRole('heading', { level: 1, name: 'fixture-2026.1' })
}

const cases = () => screen.getByRole('region', { name: 'Cases' })
const runs = () => screen.getByRole('region', { name: 'Runs' })
const form = () => screen.getByRole('form', { name: 'New run' })
const caseIds = () =>
  within(cases())
    .getAllByRole('row')
    .slice(1)
    .map((row) => row.querySelector('td')?.textContent)

describe("a dataset's page", () => {
  it('shows where the dataset comes from and its counts', async () => {
    backend({ 'GET /eval/runs?datasetId=d1': [completedRun] })
    await openDataset()

    await screen.findByRole('heading', { level: 1, name: 'fixture-2026.1' })
    expect(screen.getByText(/release/)).toHaveTextContent(
      'Benchmark, release fixture-2026.1, imported Dec 9, 2026. Runs search fixture-2026.1 · handbook.',
    )
    const figure = (label: string) => screen.getByText(label, { selector: 'dt' }).nextElementSibling
    expect(figure('Cases')).toHaveTextContent('8')
    expect(figure('Partial')).toHaveTextContent('2')
    await waitFor(() => expect(figure('Runs')).toHaveTextContent('1'))
  })

  it('says so for an unknown dataset', async () => {
    backend()
    renderApp('/evaluation/zz')

    expect(
      await screen.findByRole('heading', { level: 1, name: 'Dataset not found' }),
    ).toBeInTheDocument()
  })

  it("lists the cases with each filter value's count in the dataset", async () => {
    backend()
    await openDataset()

    await waitFor(() => expect(caseIds()).toEqual(['q-0001', 'q-0002', 'q-0003Partial', 'q-0004']))
    expect(within(cases()).getByText('4 of 8 cases')).toBeInTheDocument()
    expect(within(cases()).getByRole('checkbox', { name: 'Multi-hop 2' })).not.toBeChecked()
    expect(within(cases()).getByRole('checkbox', { name: 'Test 2' })).toBeInTheDocument()
    expect(within(cases()).getByRole('checkbox', { name: 'Dev 2' })).toBeInTheDocument()
    expect(within(cases()).queryByRole('checkbox', { name: /Multi-source/ })).toBeNull()
  })

  it('asks the backend for the chosen split and shows only its cases', async () => {
    const { calls } = backend({
      'GET /eval/datasets/d1/cases?splits=TEST': fixtureCases.filter((c) => c.split === 'TEST'),
    })
    await openDataset()
    await waitFor(() => expect(caseIds()).toHaveLength(4))

    await userEvent.click(within(cases()).getByRole('checkbox', { name: 'Test 2' }))

    await waitFor(() => expect(caseIds()).toEqual(['q-0002', 'q-0003Partial']))
    expect(within(cases()).getByText('2 of 8 cases')).toBeInTheDocument()
    expect(calls.map((call) => call.path)).toContain('/eval/datasets/d1/cases?splits=TEST')
    // The counts stay those of the whole dataset.
    expect(within(cases()).getByRole('checkbox', { name: 'Dev 2' })).toBeInTheDocument()
  })

  it('asks for the chosen question type and difficulty together', async () => {
    const { calls } = backend({
      'GET /eval/datasets/d1/cases?questionTypes=MULTI_HOP': fixtureCases.filter(
        (c) => c.questionType === 'MULTI_HOP',
      ),
      'GET /eval/datasets/d1/cases?questionTypes=MULTI_HOP&difficulties=4': fixtureCases.filter(
        (c) => c.questionType === 'MULTI_HOP' && c.difficulty === 4,
      ),
    })
    await openDataset()
    await waitFor(() => expect(caseIds()).toHaveLength(4))

    await userEvent.click(within(cases()).getByRole('checkbox', { name: 'Multi-hop 2' }))
    await waitFor(() => expect(caseIds()).toEqual(['q-0002', 'q-0003Partial']))
    await userEvent.click(within(cases()).getByRole('checkbox', { name: '4 1' }))

    await waitFor(() => expect(caseIds()).toEqual(['q-0002']))
    expect(within(cases()).getByText('1 of 8 cases')).toBeInTheDocument()
    expect(calls.map((call) => call.path)).toContain(
      '/eval/datasets/d1/cases?questionTypes=MULTI_HOP&difficulties=4',
    )
  })

  it('shows a piece of evidence that did not align, with its section and reason', async () => {
    backend({ 'GET /eval/cases/c3': partialCase })
    await openDataset()

    await userEvent.click(await within(cases()).findByRole('button', { name: 'Question q-0003' }))

    const detail = await screen.findByRole('region', { name: 'Case q-0003' })
    expect(detail).toHaveTextContent('Events carry an envelope with a version field.')
    const pieces = within(detail).getAllByRole('listitem')
    expect(pieces[0]).toHaveTextContent('e-1Webhooks > Payload in Webhook guide, handbook')
    expect(pieces[1]).toHaveTextContent(
      'e-2Webhooks > Migration in webhooks. Not aligned: no chunk with that heading',
    )
    expect(within(cases()).getByRole('button', { name: 'Question q-0003' })).toHaveAttribute(
      'aria-expanded',
      'true',
    )
  })
})

describe('starting a run', () => {
  it('chooses every registered strategy and k 3, 5, and 10 at first', async () => {
    backend()
    await openDataset()

    expect(await within(form()).findByRole('checkbox', { name: 'naive' })).toBeChecked()
    expect(within(form()).getByRole('checkbox', { name: 'hybrid' })).toBeChecked()
    const pressed = within(form())
      .getAllByRole('button', { pressed: true })
      .map((button) => button.textContent)
    expect(pressed).toEqual(['3', '5', '10'])
    expect(within(form()).getByRole('radio', { name: 'All 8' })).toBeChecked()
  })

  it("opens the new run's page", async () => {
    const { calls } = backend({
      'POST /eval/runs': { ...completedRun, id: 'r9', status: 'RUNNING', casesDone: 0 },
    })
    await openDataset()
    await within(form()).findByRole('checkbox', { name: 'hybrid' })

    await userEvent.click(within(form()).getByRole('checkbox', { name: 'hybrid' }))
    await userEvent.click(within(form()).getByRole('button', { name: 'Start run' }))

    expect(
      await screen.findByRole('heading', { level: 1, name: 'Run of fixture-2026.1' }),
    ).toBeInTheDocument()
    expect(calls.find((call) => call.method === 'POST')?.body).toEqual({
      datasetId: 'd1',
      strategies: ['naive'],
      kValues: [3, 5, 10],
    })
  })

  it('sends the case filters when the run is over the cases they show', async () => {
    const { calls } = backend({
      'GET /eval/datasets/d1/cases?splits=TEST': fixtureCases.filter((c) => c.split === 'TEST'),
      'POST /eval/runs': { ...completedRun, id: 'r9', status: 'RUNNING', casesDone: 0 },
    })
    await openDataset()
    await userEvent.click(await within(cases()).findByRole('checkbox', { name: 'Test 2' }))

    await userEvent.click(
      await within(form()).findByRole('radio', { name: 'The 2 the case filters show' }),
    )
    await userEvent.click(within(form()).getByRole('button', { name: 'Start run' }))

    await screen.findByRole('heading', { level: 1, name: 'Run of fixture-2026.1' })
    expect(calls.find((call) => call.method === 'POST')?.body).toMatchObject({ splits: ['TEST'] })
  })

  it('keeps the filtered scope, and waits to start, while the filtered cases are counted again', async () => {
    const recount = deferred<typeof fixtureCases>()
    backend({
      'GET /eval/datasets/d1/cases?splits=TEST': fixtureCases.filter((c) => c.split === 'TEST'),
      'GET /eval/datasets/d1/cases?splits=TEST&splits=DEV': () => recount.promise,
    })
    await openDataset()
    await userEvent.click(await within(cases()).findByRole('checkbox', { name: 'Test 2' }))
    await userEvent.click(
      await within(form()).findByRole('radio', { name: 'The 2 the case filters show' }),
    )

    await userEvent.click(within(cases()).getByRole('checkbox', { name: 'Dev 2' }))

    const counting = within(form()).getByRole('radio', {
      name: 'The cases the filters show (counting…)',
    })
    expect(counting).toBeChecked()
    expect(within(form()).getByRole('button', { name: 'Start run' })).toBeDisabled()
    recount.resolve(fixtureCases)
    expect(
      await within(form()).findByRole('radio', { name: 'The 4 the case filters show' }),
    ).toBeChecked()
    expect(within(form()).getByRole('button', { name: 'Start run' })).toBeEnabled()
  })

  it("shows the backend's reason and keeps the choices when a run is refused", async () => {
    backend({
      'POST /eval/runs': () => {
        throw { code: 409, message: 'A benchmark import is running; start the run when it ends.' }
      },
    })
    await openDataset()
    await within(form()).findByRole('checkbox', { name: 'hybrid' })
    await userEvent.click(within(form()).getByRole('checkbox', { name: 'hybrid' }))
    await userEvent.click(within(form()).getByRole('button', { name: '20' }))

    await userEvent.click(within(form()).getByRole('button', { name: 'Start run' }))

    expect(await within(form()).findByRole('alert')).toHaveTextContent(
      "Couldn't start the run. A benchmark import is running; start the run when it ends.",
    )
    expect(within(form()).getByRole('checkbox', { name: 'hybrid' })).not.toBeChecked()
    expect(within(form()).getByRole('button', { name: '20' })).toHaveAttribute(
      'aria-pressed',
      'true',
    )
    expect(screen.getByRole('heading', { level: 1, name: 'fixture-2026.1' })).toBeInTheDocument()
  })
})

describe("a dataset's runs", () => {
  it('lists a stopped run with how many cases it finished, as a link to its page', async () => {
    backend({
      'GET /eval/runs?datasetId=d1': [
        {
          ...completedRun,
          status: 'STOPPED',
          casesDone: 3,
          filters: { questionTypes: ['MULTI_HOP'], splits: null, difficulties: [4, 5] },
        },
      ],
    })
    await openDataset()

    const row = (await within(runs()).findAllByRole('row'))[1]
    expect(
      within(row)
        .getAllByRole('cell')
        .map((cell) => cell.textContent),
    ).toEqual([
      expect.stringContaining('Dec 9, 2026'),
      'Stopped',
      'naive',
      '3, 5, 10',
      'Multi-hop; difficulty 4, 5',
      '3 of 8 cases',
    ])
    expect(within(row).getByRole('link')).toHaveAttribute('href', '/evaluation/run/r1')
  })

  it('says so when the dataset has no runs', async () => {
    backend()
    await openDataset()

    expect(await within(runs()).findByText('No runs yet.')).toBeInTheDocument()
  })
})
