import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { CaseConditionEntry } from '../api/api'
import { type Route, fakeApi } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'

// Case conditions and the question to the user in the chat (ADR 096, spec web-chat): the line on a question's
// band, its marks, a message that could not be read, and a run that asked.

const agent = {
  id: 'a1',
  name: 'Investigator',
  description: null,
  model: 'deepseek-flash',
  ragMode: 'AGENTIC',
  allowedTools: [],
  allowedToolPacks: ['payment_platform'],
  allowedKbs: [],
  chatOptions: { temperature: 0.7, topP: 1, messageLength: 10 },
  systemPrompt: null,
  createdAt: '2026-11-01T03:00:00',
  updatedAt: '2026-11-01T03:00:00',
}
const message = (
  id: string,
  role: string,
  content: string | null,
  second: number,
  metadata: object | null = null,
) => {
  const at = `2026-12-19T09:12:${String(second).padStart(2, '0')}`
  return { id, sessionId: 's1', seq: second, role, content, metadata, createdAt: at, updatedAt: at }
}
const QUESTION = 'Sorry, it is production, not sandbox.'
const answered = [message('m1', 'user', QUESTION, 1), message('m2', 'assistant', 'Checked.', 3)]

const entry = (fields: Partial<CaseConditionEntry>): CaseConditionEntry => ({
  messageId: 'm1',
  failed: false,
  changes: [],
  conditions: [],
  ...fields,
})

function backend(conditions: Route, messages: Route = answered, ragMode = 'AGENTIC') {
  return fakeApi({
    'GET /agents': [{ ...agent, ragMode }],
    'GET /knowledge-bases': [],
    'GET /chat-sessions': [
      {
        id: 's1',
        title: 'Webhooks',
        agentId: 'a1',
        createdAt: '2026-12-19T09:12:00',
        updatedAt: '2026-12-19T09:12:05',
      },
    ],
    'GET /chat-messages/session/s1': messages,
    'GET /retrieval-log/session/s1': [],
    'GET /case-conditions/session/s1': conditions,
  })
}

async function openChat(text = QUESTION) {
  renderApp('/chat/s1')
  return screen.findByText(text)
}

function band(question: HTMLElement): HTMLElement {
  const found = question.closest<HTMLElement>('.rounded-ui')
  if (!found) throw new Error('The question has no band')
  return found
}

describe('case conditions on the band', () => {
  // Scenario: A correction on the band
  it('marks a corrected value with the one it replaced and strikes a cleared id', async () => {
    backend([
      entry({
        changes: [
          {
            field: 'environment',
            kind: 'SCOPE',
            value: 'production',
            action: 'SET',
            replaces: 'sandbox',
          },
          { field: 'paymentId', kind: 'ID', value: 'pay_A1', action: 'CLEAR', replaces: null },
        ],
        conditions: [
          { field: 'accountId', values: ['acct_7'] },
          { field: 'environment', values: ['production'] },
        ],
      }),
    ])
    const question = await openChat()

    const line = await within(band(question)).findByText(/^Conditions:/)
    expect(line).toHaveTextContent(
      'Conditions: accountId acct_7; environment production (corrected from sandbox); paymentId pay_A1 cleared',
    )
    expect(line.querySelector('s')).toHaveTextContent(/^paymentId pay_A1$/)
    expect(within(line).getByText('environment production')).toHaveClass('text-ink')
  })

  it('lists every id of a kind and marks no value this message set for the first time', async () => {
    backend([
      entry({
        changes: [
          { field: 'paymentId', kind: 'ID', value: 'pay_2', action: 'SET', replaces: null },
        ],
        conditions: [{ field: 'paymentId', values: ['pay_1', 'pay_2'] }],
      }),
    ])
    const question = await openChat()

    const line = await within(band(question)).findByText(/^Conditions:/)
    expect(line).toHaveTextContent(/^Conditions: paymentId pay_1, pay_2$/)
    expect(line.querySelector('s')).toBeNull()
  })

  it('says when nothing has been given yet', async () => {
    backend([entry({})])
    const question = await openChat()

    expect(await within(band(question)).findByText(/^Conditions:/)).toHaveTextContent(
      /^Conditions: none given yet$/,
    )
  })

  // Scenario: The extraction failed
  it('notes in danger ink that a message could not be read, after the conditions so far', async () => {
    backend([entry({ failed: true, conditions: [{ field: 'accountId', values: ['acct_7'] }] })])
    const question = await openChat()

    const line = await within(band(question)).findByText(/^Conditions so far:/)
    expect(line).toHaveTextContent(
      /^Conditions so far: accountId acct_7 \(not read from this message\)$/,
    )
    expect(within(line).getByText(/not read from this message/)).toHaveClass('text-danger')
  })

  // Scenario: A Hybrid question
  it('shows no conditions for a question without an entry', async () => {
    const api = backend([], answered, 'HYBRID')
    const question = await openChat()

    await waitFor(() =>
      expect(api.calls.some((call) => call.path === '/case-conditions/session/s1')).toBe(true),
    )
    expect(band(question)).toHaveTextContent(new RegExp(`^>${QUESTION}$`))
  })

  // Scenario: The conditions cannot be loaded
  it('shows the history without conditions when they fail to load', async () => {
    backend(() => {
      throw { code: 500, message: 'Internal server error' }
    })
    const question = await openChat()

    expect(await screen.findByText('Checked.')).toBeInTheDocument()
    expect(band(question)).toHaveTextContent(new RegExp(`^>${QUESTION}$`))
    expect(screen.queryByRole('alert')).toBeNull()
  })
})

describe('a question to the user', () => {
  const call = (id: string, name: string, args: string) => ({
    id,
    type: 'function',
    name,
    arguments: args,
  })
  const result = (id: string, name: string, data: string, failure: string | null = null) => ({
    toolResponse: { id, name, responseData: data, failure },
  })
  const asked = (askCalls: ReturnType<typeof call>[], results: ReturnType<typeof message>[]) => [
    message('m1', 'user', 'Why did my webhook fail?', 1),
    message('m2', 'assistant', '', 2, {
      toolCalls: [call('c1', 'get_account', '{"accountId": "acct_7"}'), ...askCalls],
    }),
    message('m3', 'tool', null, 3, result('c1', 'get_account', '{"plan": "basic"}')),
    ...results,
    message('m5', 'assistant', 'Which environment, sandbox or production?', 4, {
      askUser: {
        missingFields: ['environment'],
        question: 'Which environment, sandbox or production?',
      },
    }),
  ]

  // Scenario: A run that asked
  it('is the run’s reply with its missing fields, and its ask_user call is no step', async () => {
    backend(
      [],
      asked(
        [call('c2', 'ask_user', '{"missingFields": ["environment"], "question": "Which?"}')],
        [message('m4', 'tool', null, 3, result('c2', 'ask_user', '"Question sent to the user."'))],
      ),
    )
    await openChat('Why did my webhook fail?')

    const run = screen.getByRole('article', { name: 'Investigator' })
    const reply = await within(run).findByText('Which environment, sandbox or production?')
    const block = reply.closest<HTMLElement>('.border-think')
    expect(block).not.toBeNull()
    expect(within(block!).getByText('Question for you')).toBeInTheDocument()
    expect(within(run).getByText('Missing:')).toHaveTextContent(/^Missing:environment$/)
    expect(run.querySelector('.border-ink')).toBeNull()

    await userEvent.click(within(run).getByRole('button', { name: 'Show steps' }))
    expect(run).toHaveTextContent('get_account')
    expect(run).not.toHaveTextContent('ask_user')
  })

  it('keeps an ask_user call that failed as a step', async () => {
    backend(
      [],
      asked(
        [call('c2', 'ask_user', '{"missingFields": [], "question": "Which?"}')],
        [
          message(
            'm4',
            'tool',
            null,
            3,
            result('c2', 'ask_user', '"missingFields must not be empty."', 'INVALID_ARGUMENTS'),
          ),
        ],
      ),
    )
    await openChat('Why did my webhook fail?')

    const run = screen.getByRole('article', { name: 'Investigator' })
    await within(run).findByText('Which environment, sandbox or production?')
    await userEvent.click(within(run).getByRole('button', { name: 'Show steps' }))
    expect(run).toHaveTextContent('ask_user')
  })

  it('keeps the text of a reply that only asked as a Think step', async () => {
    backend(
      [],
      [
        message('m1', 'user', 'Why did my webhook fail?', 1),
        message('m2', 'assistant', 'I need the environment first.', 2, {
          toolCalls: [
            call('c2', 'ask_user', '{"missingFields": ["environment"], "question": "Which?"}'),
          ],
        }),
        message('m3', 'tool', null, 3, result('c2', 'ask_user', '"Question sent to the user."')),
        message('m4', 'assistant', 'Which environment, sandbox or production?', 4, {
          askUser: {
            missingFields: ['environment'],
            question: 'Which environment, sandbox or production?',
          },
        }),
      ],
    )
    await openChat('Why did my webhook fail?')

    const run = screen.getByRole('article', { name: 'Investigator' })
    await within(run).findByText('Which environment, sandbox or production?')
    await userEvent.click(within(run).getByRole('button', { name: 'Show steps' }))
    const steps = within(run).getAllByRole('listitem')
    expect(steps).toHaveLength(1)
    expect(steps[0]).toHaveTextContent(/^Think/)
    expect(steps[0]).toHaveTextContent('I need the environment first.')
    expect(run).not.toHaveTextContent('ask_user')
  })
})
