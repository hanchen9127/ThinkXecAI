import { Select } from 'antd'
import { useKnowledgeBases } from '../../hooks/useKnowledgeBases'
import { useRagModes } from '../../hooks/useRagModes'
import { cx } from '../../utils/cx'
import LoadError from '../LoadError'
import { LIMITS } from './agentForm'
import { type SectionProps, Field, ChoiceCard, ClosableTag } from './AgentFormFields'

/**
 * The RAG mode first, then the knowledge bases it searches (ADR 071, 1 B). The knowledge bases need no hint of
 * their own: the chosen mode's description says how they are searched.
 */
export default function KnowledgeSection({ draft, change }: SectionProps) {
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
