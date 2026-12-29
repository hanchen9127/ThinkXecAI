import { Slider } from 'antd'
import { type ReactNode } from 'react'
import { cx } from '../../utils/cx'
import Tag from '../Tag'
import { type AgentDraft } from './agentForm'

export interface SectionProps {
  draft: AgentDraft
  change: (patch: Partial<AgentDraft>) => void
}

export function Field({
  id,
  label,
  hint,
  error,
  children,
}: {
  id: string
  label: string
  hint?: string
  error?: string
  children: ReactNode
}) {
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id} className="text-xs font-semibold text-muted">
        {label}
      </label>
      {children}
      {error && (
        <span id={`${id}-error`} className="text-xs text-danger">
          {error}
        </span>
      )}
      {hint && <span className="text-xs text-muted">{hint}</span>}
    </div>
  )
}

/**
 * A card that is one choice of a group, its input inside the label so a click anywhere on the card chooses it: the
 * RAG mode cards (radio) and the data tool pack cards (checkbox).
 */
export function ChoiceCard({
  chosen,
  control,
  title,
  description,
}: {
  chosen: boolean
  control: ReactNode
  title: ReactNode
  description: string
}) {
  return (
    <label
      className={cx(
        'flex cursor-pointer items-start gap-2.5 rounded-ui border bg-surface px-3 py-2',
        'has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-ink',
        chosen ? 'border-ink ring-1 ring-ink' : 'border-line hover:border-field',
      )}
    >
      {control}
      <span className="flex min-w-0 flex-col">
        <span className="font-semibold text-ink">{title}</span>
        <span className="text-xs text-muted">{description}</span>
      </span>
    </label>
  )
}

export function ClosableTag({
  kind,
  label,
  onClose,
}: {
  kind: 'tool' | 'knowledge'
  label: ReactNode
  onClose: () => void
}) {
  return (
    <span className="my-0.5 me-1 inline-flex items-center gap-1">
      <Tag kind={kind}>{label}</Tag>
      <button
        type="button"
        aria-label={`Remove ${typeof label === 'string' ? label : 'item'}`}
        onMouseDown={(e) => e.preventDefault()}
        onClick={onClose}
        className="cursor-pointer text-xs text-muted hover:text-ink"
      >
        ×
      </button>
    </span>
  )
}

export function SliderField({
  label,
  hint,
  value,
  shown,
  range,
  onChange,
}: {
  label: string
  hint?: string
  value: number
  shown: string
  range: { min: number; max: number; step: number }
  onChange: (value: number) => void
}) {
  return (
    <div>
      <div className="flex justify-between">
        <span className="font-semibold">{label}</span>
        <span>{shown}</span>
      </div>
      <Slider
        {...range}
        value={value}
        onChange={onChange}
        ariaLabelForHandle={label}
        tooltip={{ open: false }}
      />
      {hint && <span className="text-xs text-muted">{hint}</span>}
    </div>
  )
}
