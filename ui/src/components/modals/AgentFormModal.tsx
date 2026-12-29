import { Alert, Modal } from 'antd'
import { useState } from 'react'
import { type Agent } from '../../api/api'
import { useRagModes } from '../../hooks/useRagModes'
import { useToolPacks } from '../../hooks/useToolPacks'
import { cx } from '../../utils/cx'
import { errorMessage } from '../../utils/text'
import {
  type AgentDraft,
  type DraftErrors,
  draftFrom,
  emptyDraft,
  validate,
} from '../agents/agentForm'
import Basics from '../agents/BasicsSection'
import ModelSection from '../agents/ModelSection'
import ToolsSection from '../agents/ToolsSection'
import KnowledgeSection from '../agents/KnowledgeSection'
import OptionsSection from '../agents/OptionsSection'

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
