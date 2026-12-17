import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { BenchmarkImport } from '../api/api'
import {
  caseSummary,
  completedImport,
  completedRun,
  fixtureDataset,
  olderDataset,
  runningImport,
} from '../test/evaluation'
import { type Route, deferred, fakeApi } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'

function backend(routes: Record<string, Route> = {}) {
  return fakeApi({
    'GET /agents': [],
    'GET /knowledge-bases': [],
    'GET /chat-sessions': [],
    'GET /eval/datasets': [fixtureDataset, olderDataset],
    'GET /benchmark/import': [],
    ...routes,
  })
}

const datasetList = () => screen.getByRole('region', { name: 'Evaluation' })

afterEach(() => {
  vi.useRealTimers()
})

describe('the dataset list', () => {
  it('says the datasets are loading until they arrive', async () => {
    const list = deferred<(typeof fixtureDataset)[]>()
    backend({ 'GET /eval/datasets': () => list.promise })
    renderApp('/evaluation')

    expect(await within(datasetList()).findByText('Loading datasets…')).toBeInTheDocument()
    list.resolve([fixtureDataset])
    await within(datasetList()).findByRole('link', { name: 'fixture-2026.1' })
    expect(within(datasetList()).queryByText('Loading datasets…')).toBeNull()
  })

  it('links each dataset to its page with its number of cases, newest first', async () => {
    backend()
    renderApp('/evaluation')

    const link = await within(datasetList()).findByRole('link', { name: 'fixture-2026.1' })
    expect(link).toHaveAttribute('href', '/evaluation/d1')
    expect(within(datasetList()).getByText('Benchmark, 8 cases')).toBeInTheDocument()
    const names = within(datasetList())
      .getAllByRole('link')
      .map((a) => a.textContent)
    expect(names).toEqual(['fixture-2026.1', 'fixture-2025.4'])
  })

  it("marks the open dataset's row", async () => {
    backend()
    renderApp('/evaluation/d1')

    const link = await within(datasetList()).findByRole('link', { name: 'fixture-2026.1' })
    expect(link).toHaveAttribute('aria-current', 'page')
    expect(within(datasetList()).getByRole('link', { name: 'fixture-2025.4' })).not.toHaveAttribute(
      'aria-current',
    )
  })

  it("marks the run's dataset on a run's page", async () => {
    backend({ 'GET /eval/runs/r1': completedRun })
    renderApp('/evaluation/run/r1')

    const link = await within(datasetList()).findByRole('link', { name: 'fixture-2026.1' })
    await waitFor(() => expect(link).toHaveAttribute('aria-current', 'page'))
  })

  it('says so when there are no datasets', async () => {
    backend({ 'GET /eval/datasets': [] })
    renderApp('/evaluation')

    expect(await within(datasetList()).findByText('No datasets yet.')).toBeInTheDocument()
  })

  it('says why the datasets could not be loaded, and loads them again', async () => {
    let fail = true
    backend({
      'GET /eval/datasets': () => {
        if (fail) throw { code: 503, message: 'The database is not available.' }
        return [fixtureDataset]
      },
    })
    renderApp('/evaluation')

    const alert = await within(datasetList()).findByRole('alert')
    expect(alert).toHaveTextContent("Couldn't load the datasets. The database is not available.")
    fail = false
    await userEvent.click(within(alert).getByRole('button', { name: 'Try again' }))
    expect(
      await within(datasetList()).findByRole('link', { name: 'fixture-2026.1' }),
    ).toBeInTheDocument()
  })

  it('loads nothing while another section is open', async () => {
    const { calls } = backend()
    renderApp('/agent')

    await screen.findByRole('heading', { level: 1, name: 'Agents' })
    expect(calls.some((call) => call.path.startsWith('/eval'))).toBe(false)
  })
})

describe('the evaluation home', () => {
  const latestImport = () => screen.getByRole('region', { name: 'Latest import' })

  it("shows the backend's reason when it refuses an import", async () => {
    backend({
      'POST /benchmark/import': () => {
        throw { code: 400, message: 'THINKXECAI_DATASET_PATH is not set.' }
      },
    })
    renderApp('/evaluation')
    await screen.findByText('Nothing has been imported yet.')

    await userEvent.click(screen.getByRole('button', { name: 'Import benchmark' }))

    expect(await screen.findByRole('alert')).toHaveTextContent(
      "Couldn't start the import. THINKXECAI_DATASET_PATH is not set.",
    )
  })

  it('follows a running import until it completes, then shows its report and the new dataset', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    let datasets = [olderDataset]
    let reads = 0
    let state: BenchmarkImport = runningImport
    const { calls } = backend({
      'GET /eval/datasets': () => datasets,
      'GET /benchmark/import': [runningImport],
      'GET /benchmark/import/i1': () => {
        reads++
        return state
      },
      'GET /eval/datasets/d1/cases': [caseSummary('c3', 'q-0003'), caseSummary('c5', 'q-0005')],
    })
    renderApp('/evaluation')

    expect(
      await screen.findByRole('heading', { name: 'Importing fixture-2026.1' }),
    ).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Import benchmark' })).toBeDisabled()

    await act(() => vi.advanceTimersByTimeAsync(2000))
    await waitFor(() => expect(reads).toBe(1))
    expect(screen.getByRole('heading', { name: 'Importing fixture-2026.1' })).toBeInTheDocument()

    state = completedImport
    datasets = [fixtureDataset, olderDataset]
    await act(() => vi.advanceTimersByTimeAsync(2000))

    expect(
      await screen.findByRole('heading', { name: 'Latest import: fixture-2026.1' }),
    ).toBeInTheDocument()
    expect(
      await within(datasetList()).findByRole('link', { name: 'fixture-2026.1' }),
    ).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Import benchmark' })).toBeEnabled()

    const readsWhenDone = reads
    await act(() => vi.advanceTimersByTimeAsync(6000))
    expect(reads).toBe(readsWhenDone)
    expect(calls.filter((call) => call.path === '/eval/datasets')).toHaveLength(2)
  })

  it('does not read the import again while a read is unanswered', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const held = deferred<BenchmarkImport>()
    let reads = 0
    backend({
      'GET /benchmark/import': [runningImport],
      'GET /benchmark/import/i1': () => {
        reads++
        return reads === 1 ? held.promise : runningImport
      },
    })
    renderApp('/evaluation')
    await screen.findByRole('heading', { name: 'Importing fixture-2026.1' })

    await act(() => vi.advanceTimersByTimeAsync(6000))
    expect(reads).toBe(1)

    held.resolve(runningImport)
    await act(() => vi.advanceTimersByTimeAsync(2000))
    expect(reads).toBe(2)
  })

  it('lists each piece of evidence that did not align with its case, evidence id, and reason', async () => {
    backend({
      'GET /benchmark/import': [completedImport],
      'GET /eval/datasets/d1/cases': [caseSummary('c3', 'q-0003'), caseSummary('c5', 'q-0005')],
    })
    renderApp('/evaluation')

    const report = await screen.findByRole('region', { name: 'Latest import' })
    expect(within(report).getByText('Partial').nextElementSibling).toHaveTextContent('2')
    const rows = await waitFor(() => {
      const found = within(report).getAllByRole('row').slice(1)
      expect(found[0]).toHaveTextContent('q-0003')
      return found
    })
    expect(rows.map((row) => row.textContent)).toEqual([
      'q-0003e-2No chunk with that heading',
      'q-0005e-1Document not imported',
    ])
  })

  it('shows how many records an import stored, as the sum over all kinds', async () => {
    backend({ 'GET /benchmark/import': [completedImport] })
    renderApp('/evaluation')

    const report = await screen.findByRole('region', { name: 'Latest import' })
    expect(within(report).getByText('Records').nextElementSibling).toHaveTextContent(/^12,360$/)
  })

  it('shows no "Records" for an import from before records were imported', async () => {
    backend({
      'GET /benchmark/import': [
        { ...completedImport, report: { ...completedImport.report!, records: null } },
      ],
    })
    renderApp('/evaluation')

    const report = await screen.findByRole('region', { name: 'Latest import' })
    expect(within(report).getByText('Documents').nextElementSibling).toHaveTextContent('4')
    expect(within(report).queryByText('Records')).not.toBeInTheDocument()
  })

  it('shows why an import failed', async () => {
    backend({
      'GET /benchmark/import': [
        { ...runningImport, status: 'FAILED', reason: 'Embedding the documents: no answer.' },
      ],
    })
    renderApp('/evaluation')

    await screen.findByRole('heading', { name: 'Import of fixture-2026.1 failed' })
    expect(latestImport()).toHaveTextContent('Embedding the documents: no answer.')
  })
})
