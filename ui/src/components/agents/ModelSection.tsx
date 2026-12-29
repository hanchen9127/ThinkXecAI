import { Select } from 'antd'
import { AGENT_MODELS } from '../../api/api'
import { type SectionProps, Field } from './AgentFormFields'

export default function ModelSection({ draft, change }: SectionProps) {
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
