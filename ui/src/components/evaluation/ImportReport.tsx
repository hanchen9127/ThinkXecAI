import { useCallback, useMemo } from 'react'
import { type BenchmarkImport, listEvalCases } from '../../api/api'
import { useRemoteData } from '../../hooks/useRemoteData'
import { UNALIGNED_REASONS } from './evaluation'

type Report = NonNullable<BenchmarkImport['report']>

/**
 * A completed import's report (element 3 A): six figures, then each piece of evidence that did not
 * align. "Records" is the sum over all kinds, left out when the report is from before records were
 * imported. The report names cases by id; their external ids come from the dataset's case list.
 */
export default function ImportReport({
  report,
  datasetId,
}: {
  report: Report
  datasetId: string | null
}) {
  const externalIds = useExternalIds(report.unaligned.length > 0 ? datasetId : null)
  const figures: [string, number][] = [
    ['Knowledge bases', report.knowledgeBases],
    ['Documents', report.documents],
    ...(report.records ? [['Records', sum(report.records)] satisfies [string, number]] : []),
    ['Cases', report.cases],
    ['Aligned', report.alignedCases],
    ['Partial', report.partialCases],
  ]

  return (
    <div className="flex flex-col gap-5">
      <dl className="m-0 grid auto-cols-fr grid-flow-col gap-3 border-b border-hairline pb-4.5">
        {figures.map(([label, value]) => (
          <div key={label} className="flex flex-col-reverse">
            <dt className="text-xs text-muted">{label}</dt>
            <dd
              className={
                label === 'Partial' && value > 0
                  ? 'm-0 text-2xl font-semibold text-danger'
                  : 'm-0 text-2xl font-semibold'
              }
            >
              {value.toLocaleString('en')}
            </dd>
          </div>
        ))}
      </dl>
      {report.unaligned.length === 0 ? (
        <p className="m-0 text-muted">Every piece of evidence aligned.</p>
      ) : (
        <div className="flex flex-col gap-2">
          <h3 className="m-0 text-base font-medium">Evidence that did not align</h3>
          <table className="w-full border-collapse text-sm">
            <thead>
              <tr className="text-left text-muted">
                <th className="w-px border-b border-line px-3 py-2 font-medium">Case</th>
                <th className="w-px border-b border-line px-3 py-2 font-medium">Evidence</th>
                <th className="border-b border-line px-3 py-2 font-medium">Reason</th>
              </tr>
            </thead>
            <tbody>
              {report.unaligned.map((piece) => (
                <tr key={`${piece.caseId}/${piece.evidenceId}`}>
                  <td className="border-b border-hairline px-3 py-2 font-mono text-xs whitespace-nowrap">
                    {externalIds.get(piece.caseId) ?? piece.caseId}
                  </td>
                  <td className="border-b border-hairline px-3 py-2 font-mono text-xs whitespace-nowrap">
                    {piece.evidenceId}
                  </td>
                  <td className="border-b border-hairline px-3 py-2">
                    {UNALIGNED_REASONS[piece.reason]}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}

function sum(counts: Record<string, number>): number {
  return Object.values(counts).reduce((total, count) => total + count, 0)
}

/** Case id → external id, read from the dataset's cases; empty until they arrive. */
function useExternalIds(datasetId: string | null): Map<string, string> {
  const load = useCallback(() => listEvalCases(datasetId!), [datasetId])
  const { data } = useRemoteData(datasetId ? load : null)
  return useMemo(() => new Map((data ?? []).map((c) => [c.id, c.externalId])), [data])
}
