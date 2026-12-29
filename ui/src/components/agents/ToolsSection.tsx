import { Select } from 'antd'
import { type ToolVO } from '../../api/api'
import { useRagModes } from '../../hooks/useRagModes'
import { useToolPacks } from '../../hooks/useToolPacks'
import { useTools } from '../../hooks/useTools'
import { countLabel, errorMessage } from '../../utils/text'
import LoadError from '../LoadError'
import Tag from '../Tag'
import { LIMITS } from './agentForm'
import { type SectionProps, Field, ChoiceCard, ClosableTag } from './AgentFormFields'

export default function ToolsSection({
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
