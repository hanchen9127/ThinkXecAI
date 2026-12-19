import { Alert, Input, Modal, Select, Slider } from 'antd'
import { type ReactNode, useState } from 'react'
import { AGENT_MODELS, type Agent, type ToolVO } from '../../api/api'
import { useKnowledgeBases } from '../../hooks/useKnowledgeBases'
import { useRagModes } from '../../hooks/useRagModes'
import { useToolPacks } from '../../hooks/useToolPacks'
import { useTools } from '../../hooks/useTools'
import { cx } from '../../utils/cx'
import { countLabel, errorMessage } from '../../utils/text'
import LoadError from '../LoadError'
import Tag from '../Tag'
import {
  type AgentDraft,
  type DraftErrors,
  LIMITS,
  draftFrom,
  emptyDraft,
  validate,
} from '../agents/agentForm'

const SECTIONS = [
  { id: 'basics', label: 'Basics' },
  { id: 'model', label: 'Model' },
  { id: 'tools', label: 'Tools' },
  { id: 'knowledge', label: 'Knowledge' },
  { id: 'options', label: 'Chat options' },
] as const
type SectionId = (typeof SECTIONS)[number]['id']

/**
 * Creates an agent, or edits `agent` (V2 A4 B: a wide dialog with sections). `onSave` gets the
 * whole draft, and whether the data tool packs loaded, and throws the backend's error to show; the
 * dialog stays open until it succeeds.
 */
export default function AgentFormModal({
  agent,
  onSave,
  onClose,
}: {
  agent?: Agent
  onSave: (draft: AgentDraft, packsKnown: boolean) => Promise<void>
  onClose: () => void
}) {
  const [draft, setDraft] = useState<AgentDraft>(() => (agent ? draftFrom(agent) : emptyDraft()))
  const [section, setSection] = useState<SectionId>('basics')
  const [errors, setErrors] = useState<DraftErrors>({})
  const [saveError, setSaveError] = useState<unknown>()
  const [saving, setSaving] = useState(false)
  const change = (patch: Partial<AgentDraft>) => setDraft((d) => ({ ...d, ...patch }))
  // A new agent shows the backend's default as chosen until another is picked (ADR 071).
  const { defaultMode } = useRagModes()
  const ragMode = draft.ragMode || defaultMode?.name || ''
  const packs = useToolPacks()

  async function save() {
    const found = validate(draft)
    setErrors(found)
    if (found.name) {
      setSection('basics')
      return
    }
    setSaving(true)
    setSaveError(undefined)
    try {
      await onSave({ ...draft, ragMode }, packs.known)
    } catch (error) {
      setSaveError(error)
    } finally {
      setSaving(false)
    }
  }

  return (
    <Modal
      open
      title={agent ? `Edit ${agent.name}` : 'New agent'}
      width={800}
      okText={agent ? 'Save changes' : 'Create agent'}
      onOk={save}
      onCancel={onClose}
      confirmLoading={saving}
      destroyOnHidden
    >
      {/* A fixed height, so switching sections never resizes the dialog. */}
      <div className="-mx-6 flex h-112 border-y border-hairline">
        <nav
          aria-label="Form sections"
          className="flex w-40 shrink-0 flex-col border-r border-hairline py-3"
        >
          {SECTIONS.map(({ id, label }) => (
            <button
              key={id}
              type="button"
              aria-current={section === id ? 'step' : undefined}
              onClick={() => setSection(id)}
              className={cx(
                'cursor-pointer px-5 py-2.5 text-left',
                section === id ? 'bg-ground font-semibold text-ink' : 'text-muted hover:text-ink',
              )}
            >
              {label}
            </button>
          ))}
        </nav>
        <div className="flex min-w-0 flex-1 flex-col gap-4 overflow-y-auto px-7 py-5">
          {saveError !== undefined && (
            <Alert
              type="error"
              showIcon
              title="Couldn't save the agent."
              description={errorMessage(saveError)}
            />
          )}
          {section === 'basics' && <Basics draft={draft} errors={errors} change={change} />}
          {section === 'model' && <ModelSection draft={draft} change={change} />}
          {section === 'tools' && (
            <ToolsSection draft={{ ...draft, ragMode }} change={change} packs={packs} />
          )}
          {section === 'knowledge' && (
            <KnowledgeSection draft={{ ...draft, ragMode }} change={change} />
          )}
          {section === 'options' && <OptionsSection draft={draft} change={change} />}
        </div>
      </div>
    </Modal>
  )
}

interface SectionProps {
  draft: AgentDraft
  change: (patch: Partial<AgentDraft>) => void
}

function Field({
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

function Basics({ draft, errors, change }: SectionProps & { errors: DraftErrors }) {
  return (
    <>
      <Field id="agent-name" label="Name" error={errors.name}>
        <Input
          id="agent-name"
          variant="underlined"
          value={draft.name}
          maxLength={LIMITS.name}
          status={errors.name ? 'error' : undefined}
          aria-invalid={errors.name ? true : undefined}
          aria-describedby={errors.name ? 'agent-name-error' : undefined}
          onChange={(e) => change({ name: e.target.value })}
        />
      </Field>
      <Field id="agent-description" label="Description">
        <Input
          id="agent-description"
          variant="underlined"
          value={draft.description}
          maxLength={LIMITS.description}
          onChange={(e) => change({ description: e.target.value })}
        />
      </Field>
      <Field
        id="agent-instructions"
        label="Instructions"
        hint="Sent to the model before every conversation."
      >
        <Input.TextArea
          id="agent-instructions"
          rows={9}
          value={draft.systemPrompt}
          maxLength={LIMITS.systemPrompt}
          onChange={(e) => change({ systemPrompt: e.target.value })}
        />
      </Field>
    </>
  )
}

function ModelSection({ draft, change }: SectionProps) {
  return (
    <div className="max-w-90">
      <Field
        id="agent-model"
        label="Model"
        hint="Gemini answers only when the server has its API key."
      >
        <Select
          id="agent-model"
          value={draft.model}
          virtual={false}
          options={AGENT_MODELS.map((model) => ({ value: model, label: model }))}
          onChange={(model) => change({ model })}
        />
      </Field>
    </div>
  )
}

function ToolsSection({
  draft,
  change,
  packs,
}: SectionProps & { packs: ReturnType<typeof useToolPacks> }) {
  const { tools, error } = useTools()
  const fixed = tools.filter((tool) => tool.type === 'FIXED').map((tool) => tool.label)
  return (
    <>
      <OptionalToolsField draft={draft} change={change} tools={tools} fixed={fixed} error={error} />
      <ToolPacksField draft={draft} change={change} packs={packs} />
    </>
  )
}

function OptionalToolsField({
  draft,
  change,
  tools,
  fixed,
  error,
}: SectionProps & { tools: ToolVO[]; fixed: string[]; error: unknown }) {
  return (
    <Field
      id="agent-tools"
      label="Tools"
      hint={
        error !== undefined
          ? `Couldn't load the tools. ${errorMessage(error)}`
          : fixed.length > 0
            ? `Every agent also has: ${fixed.join(', ')}.`
            : undefined
      }
    >
      <Select
        id="agent-tools"
        mode="multiple"
        virtual={false}
        maxCount={LIMITS.listEntries}
        value={draft.allowedTools}
        placeholder="No optional tools"
        onChange={(allowedTools) => change({ allowedTools })}
        options={tools
          .filter((tool) => tool.type === 'OPTIONAL')
          .map((tool) => ({ value: tool.name, label: tool.label, description: tool.description }))}
        optionRender={(option) => (
          <span>
            <span className="block">{option.data.label}</span>
            <span className="block text-xs whitespace-normal text-muted">
              {option.data.description}
            </span>
          </span>
        )}
        tagRender={({ label, onClose }) => (
          <ClosableTag kind="tool" label={label} onClose={onClose} />
        )}
      />
    </Field>
  )
}

/**
 * One checkbox card per data tool pack the backend lists, in its order, like the RAG mode cards (ADR 095, D10).
 * A mode that offers no packs keeps them editable and says they are not used. While the packs load or after they
 * failed, the stored ones stay chosen and are shown by name.
 */
function ToolPacksField({
  draft,
  change,
  packs,
}: SectionProps & { packs: ReturnType<typeof useToolPacks> }) {
  const mode = useRagModes().find(draft.ragMode)
  const chosen = new Set(draft.allowedToolPacks)
  const toggle = (name: string) =>
    change({
      allowedToolPacks: chosen.has(name)
        ? draft.allowedToolPacks.filter((pack) => pack !== name)
        : [...draft.allowedToolPacks, name],
    })
  return (
    <fieldset className="m-0 flex flex-col gap-1 border-0 p-0">
      <legend className="mb-1 p-0 text-xs font-semibold text-muted">Data tool packs</legend>
      {packs.error !== undefined ? (
        <>
          <LoadError what="the tool packs" error={packs.error} onRetry={packs.reload} />
          <StoredPacks names={draft.allowedToolPacks} />
        </>
      ) : !packs.known ? (
        <>
          <span className="text-sm text-muted">Loading tool packs…</span>
          <StoredPacks names={draft.allowedToolPacks} />
        </>
      ) : packs.packs.length === 0 ? (
        <span className="text-sm text-muted">No data tool packs are available.</span>
      ) : (
        <div className="flex flex-col gap-1.5">
          {packs.packs.map((pack) => (
            <ChoiceCard
              key={pack.name}
              chosen={chosen.has(pack.name)}
              control={
                <input
                  type="checkbox"
                  checked={chosen.has(pack.name)}
                  onChange={() => toggle(pack.name)}
                  className="mt-0.75 shrink-0 accent-ink"
                />
              }
              title={
                <>
                  {pack.label}{' '}
                  <span className="text-xs font-normal text-muted">
                    {countLabel(pack.tools.length, 'tool', 'tools')}
                  </span>
                </>
              }
              description={pack.description}
            />
          ))}
        </div>
      )}
      {mode && !mode.offersDataToolPacks && (
        <span className="text-xs text-muted">
          Not used in {mode.label}: only Agentic offers data tool packs.
        </span>
      )}
    </fieldset>
  )
}

/** The packs an agent stores, by name, while the packs are not known. */
function StoredPacks({ names }: { names: string[] }) {
  if (names.length === 0) return null
  return (
    <span className="flex flex-wrap gap-1.5">
      {names.map((name) => (
        <Tag key={name} kind="tool">
          {name}
        </Tag>
      ))}
    </span>
  )
}

/**
 * The RAG mode first, then the knowledge bases it searches (ADR 071, 1 B). The knowledge bases need no hint of
 * their own: the chosen mode's description says how they are searched.
 */
function KnowledgeSection({ draft, change }: SectionProps) {
  const { knowledgeBases } = useKnowledgeBases()
  return (
    <>
      <RagModeField value={draft.ragMode} onChange={(ragMode) => change({ ragMode })} />
      <KnowledgeBasesField draft={draft} change={change} options={knowledgeBases} />
    </>
  )
}

/**
 * One card per mode the backend lists, in its order (ADR 071, 2 A and 3 A): native radio inputs inside labels, so
 * the arrow keys and screen readers work as for any radio group. While Naive is alone it is one chosen card.
 */
function RagModeField({ value, onChange }: { value: string; onChange: (name: string) => void }) {
  const { ragModes, loading, error, reload } = useRagModes()
  return (
    <fieldset role="radiogroup" className="m-0 flex flex-col gap-1 border-0 p-0">
      <legend className="mb-1 p-0 text-xs font-semibold text-muted">RAG mode</legend>
      {error !== undefined ? (
        <LoadError what="the RAG modes" error={error} onRetry={reload} />
      ) : loading && ragModes.length === 0 ? (
        <span className="text-sm text-muted">Loading RAG modes…</span>
      ) : (
        <div className="flex flex-col gap-1.5">
          {ragModes.map((mode) => (
            <ChoiceCard
              key={mode.name}
              chosen={mode.name === value}
              control={
                <>
                  <input
                    type="radio"
                    name="agent-rag-mode"
                    value={mode.name}
                    checked={mode.name === value}
                    onChange={() => onChange(mode.name)}
                    className="sr-only"
                  />
                  <span
                    aria-hidden="true"
                    className={cx(
                      'mt-0.5 size-3.5 shrink-0 rounded-full border',
                      mode.name === value ? 'border-4 border-ink' : 'border-field',
                    )}
                  />
                </>
              }
              title={mode.label}
              description={mode.description}
            />
          ))}
        </div>
      )}
    </fieldset>
  )
}

/**
 * A card that is one choice of a group, its input inside the label so a click anywhere on the card chooses it: the
 * RAG mode cards (radio) and the data tool pack cards (checkbox).
 */
function ChoiceCard({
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

function KnowledgeBasesField({
  draft,
  change,
  options,
}: SectionProps & { options: { id: string; name: string }[] }) {
  return (
    <Field id="agent-knowledge" label="Knowledge bases">
      <Select
        id="agent-knowledge"
        mode="multiple"
        virtual={false}
        maxCount={LIMITS.listEntries}
        value={draft.allowedKbs}
        placeholder="None"
        optionFilterProp="label"
        onChange={(allowedKbs) => change({ allowedKbs })}
        options={options.map((kb) => ({ value: kb.id, label: kb.name }))}
        tagRender={({ label, onClose }) => (
          <ClosableTag kind="knowledge" label={label} onClose={onClose} />
        )}
      />
    </Field>
  )
}

function ClosableTag({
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

function OptionsSection({ draft, change }: SectionProps) {
  const options = draft.chatOptions
  const set = (patch: Partial<AgentDraft['chatOptions']>) =>
    change({ chatOptions: { ...options, ...patch } })
  return (
    <div className="flex max-w-115 flex-col gap-5">
      <SliderField
        label="Remembered messages"
        hint="How many earlier messages the agent reads."
        value={options.messageLength}
        shown={String(options.messageLength)}
        range={LIMITS.messageLength}
        onChange={(messageLength) => set({ messageLength })}
      />
      <SliderField
        label="Temperature"
        value={options.temperature}
        shown={options.temperature.toFixed(1)}
        range={LIMITS.temperature}
        onChange={(temperature) => set({ temperature })}
      />
      <SliderField
        label="Top P"
        value={options.topP}
        shown={options.topP.toFixed(2)}
        range={LIMITS.topP}
        onChange={(topP) => set({ topP })}
      />
    </div>
  )
}

function SliderField({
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
