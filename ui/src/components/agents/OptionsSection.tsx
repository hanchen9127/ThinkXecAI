import { type AgentDraft, LIMITS } from './agentForm'
import { type SectionProps, SliderField } from './AgentFormFields'

export default function OptionsSection({ draft, change }: SectionProps) {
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
