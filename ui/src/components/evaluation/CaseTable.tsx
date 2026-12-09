import { Fragment, useCallback, useState } from 'react'
import { type EvalCaseSummary, getEvalCase } from '../../api/api'
import { useRemoteData } from '../../hooks/useRemoteData'
import { cx } from '../../utils/cx'
import LoadError from '../LoadError'
import { QUESTION_TYPES, SPLITS, UNALIGNED_REASONS } from './evaluation'

const CELL = 'border-b border-hairline px-3 py-2.5 align-top'

/**
 * The case list (element 6 A) with the case detail opening under its row (element 7 B). A partial
 * case is marked. One case is open at a time.
 */
export default function CaseTable({ cases }: { cases: EvalCaseSummary[] }) {
  const [openId, setOpenId] = useState<string>()

  return (
    <table className="w-full border-separate border-spacing-0 overflow-hidden rounded-ui border border-line bg-surface text-sm">
      <thead>
        <tr className="text-left text-muted">
          <th className="w-px border-b border-line px-3 py-2 font-medium">Case</th>
          <th className="border-b border-line px-3 py-2 font-medium">Question</th>
          <th className="w-32 border-b border-line px-3 py-2 font-medium">Type</th>
          <th className="w-14 border-b border-line px-3 py-2 font-medium">
            <abbr title="Difficulty" className="no-underline">
              Diff.
            </abbr>
          </th>
          <th className="w-14 border-b border-line px-3 py-2 font-medium">Split</th>
        </tr>
      </thead>
      <tbody>
        {cases.map((c) => {
          const open = c.id === openId
          const partial = c.alignmentStatus === 'PARTIAL'
          return (
            <Fragment key={c.id}>
              <tr className={cx(open && 'bg-ground')}>
                <td className={cx(CELL, open && 'border-b-0')}>
                  <span
                    className={cx('font-mono text-xs whitespace-nowrap', partial && 'text-danger')}
                  >
                    {c.externalId}
                  </span>
                  {partial && (
                    <span className="mt-1 block w-fit rounded-xs border border-danger/30 px-1.5 text-xs text-danger">
                      Partial
                    </span>
                  )}
                </td>
                <td className={cx(CELL, open && 'border-b-0')}>
                  <button
                    type="button"
                    aria-expanded={open}
                    onClick={() => setOpenId(open ? undefined : c.id)}
                    className={cx(
                      'cursor-pointer border-0 bg-transparent p-0 text-left text-ink hover:underline',
                      open && 'font-medium',
                    )}
                  >
                    {c.question}
                  </button>
                </td>
                <td className={cx(CELL, 'text-muted', open && 'border-b-0')}>
                  {QUESTION_TYPES[c.questionType]}
                </td>
                <td className={cx(CELL, 'font-mono text-xs', open && 'border-b-0')}>
                  {c.difficulty}
                </td>
                <td className={cx(CELL, open && 'border-b-0')}>{SPLITS[c.split]}</td>
              </tr>
              {open && (
                <tr className="bg-ground">
                  <td colSpan={5} className="border-b border-hairline px-3 pt-1 pb-4">
                    <CaseDetail caseId={c.id} />
                  </td>
                </tr>
              )}
            </Fragment>
          )
        })}
      </tbody>
    </table>
  )
}

function reasonText(reason: string): string {
  return reason in UNALIGNED_REASONS
    ? UNALIGNED_REASONS[reason as keyof typeof UNALIGNED_REASONS].toLowerCase()
    : reason
}

/** A case's reference answer and evidence, read when it is opened. */
function CaseDetail({ caseId }: { caseId: string }) {
  const load = useCallback(() => getEvalCase(caseId), [caseId])
  const { data: evalCase, error, reload } = useRemoteData(load)

  if (error !== undefined) return <LoadError what="the case" error={error} onRetry={reload} />
  if (!evalCase) return <p className="m-0 pl-26 text-muted">Loading the case…</p>
  return (
    <section aria-label={`Case ${evalCase.externalId}`} className="flex flex-col gap-3 pl-26">
      <div>
        <h3 className="m-0 mb-0.5 text-xs font-normal text-muted">Reference answer</h3>
        <p className="m-0">{evalCase.referenceAnswer ?? 'None given.'}</p>
      </div>
      <div>
        <h3 className="m-0 mb-1 text-xs font-normal text-muted">Evidence</h3>
        <ul className="m-0 flex list-none flex-col gap-1.5 p-0">
          {evalCase.documents.map((piece) => (
            <li key={piece.evidenceId} className="flex gap-2.5">
              <span className="min-w-12 shrink-0 font-mono text-xs leading-5 whitespace-nowrap">
                {piece.evidenceId}
              </span>
              <span className="min-w-0">
                {piece.section}{' '}
                {piece.reason !== null ? (
                  <span className="text-danger">
                    <span className="text-muted">
                      in <span className="font-mono text-xs">{piece.docId}</span>.
                    </span>{' '}
                    Not aligned: {reasonText(piece.reason)}
                  </span>
                ) : piece.chunk?.documentName ? (
                  <span className="text-muted">
                    in {piece.chunk.documentName}, {piece.chunk.kbName}
                  </span>
                ) : (
                  <span className="text-muted">Its section is no longer stored.</span>
                )}
              </span>
            </li>
          ))}
        </ul>
      </div>
    </section>
  )
}
