import { type Step } from './steps'

export const CARD = 'rounded-ui border border-line bg-surface px-5.5 py-5'
export const HEAD = 'm-0 flex items-baseline justify-between gap-3 text-lg font-semibold'
export const LINK = 'text-ink underline-offset-2 hover:underline'

export const LANES: Record<Step['lane'], string> = {
  chat: 'Chat',
  evaluate: 'Evaluate, once an agent exists',
}
