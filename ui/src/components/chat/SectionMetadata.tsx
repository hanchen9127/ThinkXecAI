import type { DocumentMetadata } from '../../api/api'

/** What the section's document says about itself (ADR 091), as it was at retrieval; empty fields are left out. */
export default function SectionMetadata({ metadata }: { metadata: DocumentMetadata }) {
  const fields = [
    ['Document type', metadata.docType],
    ['Effective from', metadata.effectiveFrom],
    ['Effective to', metadata.effectiveTo],
    ['API versions', metadata.apiVersions.map(versionText).join(', ')],
    ['Error codes', metadata.errorCodes.join(', ')],
  ].filter(([, value]) => value)
  if (fields.length === 0) return null
  return (
    <dl className="m-0 mt-1 flex flex-col gap-1 text-sm">
      {fields.map(([label, value]) => (
        <div key={label} className="flex gap-3">
          <dt className="w-29.5 shrink-0 text-muted">{label}</dt>
          <dd className="m-0 min-w-0 flex-1 break-words">{value}</dd>
        </div>
      ))}
    </dl>
  )
}

function versionText(version: string) {
  return version === 'all_supported' ? 'All supported' : version
}
