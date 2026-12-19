import type { CaseConditionEntry } from '../../api/api'

/**
 * The case conditions a question's run started with, as one quiet line on its band after any retrieval line
 * (ADR 096; option A of 2026-12-19): each field and its values, a value this message corrected followed by the one
 * it replaced, and the ids it cleared struck through. When the message could not be read, the conditions so far
 * end with a note in danger ink (option B).
 */
export default function CaseConditionsLine({ entry }: { entry: CaseConditionEntry }) {
  const corrected = new Map(
    entry.changes
      .filter((change) => change.action === 'SET' && change.replaces !== null)
      .map((change) => [change.field, change.replaces]),
  )
  const cleared = entry.changes.filter((change) => change.action === 'CLEAR')
  const parts = [
    ...entry.conditions.map((condition) => (
      <span key={`v:${condition.field}`}>
        <span className="text-ink">
          {condition.field} {condition.values.join(', ')}
        </span>
        {corrected.has(condition.field) && ` (corrected from ${corrected.get(condition.field)})`}
      </span>
    )),
    ...cleared.map((change) => (
      <span key={`c:${change.field}:${change.value}`}>
        <s>
          {change.field} {change.value}
        </s>{' '}
        cleared
      </span>
    )),
  ]
  return (
    <p className="m-0 flex items-start gap-1.5 pl-5 text-sm text-muted">
      <svg
        aria-hidden="true"
        width="12"
        height="12"
        viewBox="0 0 12 12"
        fill="none"
        className="mt-1 shrink-0 stroke-muted"
        strokeWidth="1.3"
      >
        <path d="M2 3h8M2 6h8M2 9h5" />
      </svg>
      <span>
        {entry.failed ? 'Conditions so far: ' : 'Conditions: '}
        {parts.length === 0
          ? 'none given yet'
          : parts.flatMap((part, i) => (i === 0 ? [part] : ['; ', part]))}
        {entry.failed && <span className="text-danger"> (not read from this message)</span>}
      </span>
    </p>
  )
}
