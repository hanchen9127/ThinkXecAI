import { Input } from 'antd'
import { type DraftErrors, LIMITS } from './agentForm'
import { type SectionProps, Field } from './AgentFormFields'

export default function Basics({ draft, errors, change }: SectionProps & { errors: DraftErrors }) {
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
