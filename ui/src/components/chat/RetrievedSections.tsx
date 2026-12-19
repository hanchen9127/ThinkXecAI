import { Drawer } from 'antd'
import { useEffect, useId, useRef, useState } from 'react'
import type { RetrievalLogEntry, RetrievedChunk } from '../../api/api'
import { cx } from '../../utils/cx'
import Expandable from '../Expandable'
import SectionMetadata from './SectionMetadata'
import SectionPath from './SectionPath'
import { type Stages, rankText, rerankText, stagesOf } from './provenance'

/**
 * What went with a question to the model (ADR 074): a quiet line after a document mark, and Show, which opens
 * a table of the sections in place. Rows hold no text, so a long section never stretches the chat; a row opens
 * its section in a side panel from the right, without a mask, so the sections stay in view; the panel may cover
 * the stage columns, whose values its path repeats (ADR 091).
 */
export default function RetrievedSections({
  entry,
  line,
}: {
  entry: RetrievalLogEntry
  line: string
}) {
  const [shown, setShown] = useState(false)
  const chunks = entry.chunks
  return (
    <div className="flex flex-col gap-2 pl-5">
      <p className="m-0 flex flex-wrap items-center gap-1.5 text-sm text-muted">
        <svg
          aria-hidden="true"
          width="11"
          height="12"
          viewBox="0 0 11 12"
          fill="none"
          className="shrink-0 stroke-muted"
          strokeWidth="1.3"
        >
          <path d="M1.5 1.5h6l2 2v7h-8z" />
        </svg>
        <span>{line}</span>
        {chunks.length > 0 && (
          <button
            type="button"
            aria-expanded={shown}
            onClick={() => setShown(!shown)}
            className="cursor-pointer text-ink underline"
          >
            {shown ? 'Hide' : 'Show'}
          </button>
        )}
      </p>
      {chunks.length > 0 && (
        <Expandable open={shown} motion="slide">
          <SectionsTable chunks={chunks} />
        </Expandable>
      )}
    </div>
  )
}

/**
 * The sections of one log row as a table, each opening in the side panel (ADR 074, 091). `order` heads the first
 * column: a search's rank, or a read's place in the document.
 */
export function SectionsTable({
  chunks,
  order = 'rank',
}: {
  chunks: RetrievedChunk[]
  order?: 'rank' | 'document'
}) {
  // The index of the section in the panel; null when it is closed.
  const [current, setCurrent] = useState<number | null>(null)
  const rows = useRef<(HTMLButtonElement | null)[]>([])
  // The row to focus once the panel has closed: the one it showed last.
  const [returnTo, setReturnTo] = useState<number | null>(null)
  const stages = stagesOf(chunks)
  const id = useId()
  const section = current === null ? undefined : chunks[current]
  // "Order" needs more room than "#".
  const first = order === 'rank' ? 'w-5.5' : 'w-11'

  useEffect(() => {
    if (returnTo === null) return
    // After the panel's own focus handling on close.
    const timer = setTimeout(() => {
      rows.current[returnTo]?.focus()
      setReturnTo(null)
    })
    return () => clearTimeout(timer)
  }, [returnTo])

  function close() {
    setReturnTo(current)
    setCurrent(null)
  }

  function step(by: number) {
    setCurrent((i) => (i === null ? i : (i + by + chunks.length) % chunks.length))
  }

  return (
    <>
      <div className="overflow-hidden rounded-ui border border-line bg-surface">
        <div aria-hidden="true" className="flex gap-2 px-3 py-1.75 text-xs text-muted">
          <span className={cx(first, 'shrink-0')}>{order === 'rank' ? '#' : 'Order'}</span>
          <span className="min-w-0 flex-1">Section</span>
          {stageValues(stages).map(({ name }) => (
            <span key={name} className="w-14 shrink-0 text-right">
              {name}
            </span>
          ))}
        </div>
        <ul aria-label="Retrieved sections" className="m-0 list-none p-0">
          {chunks.map((chunk, i) => (
            <li key={chunk.chunkId} className="border-t border-hairline">
              <button
                ref={(button) => {
                  rows.current[i] = button
                }}
                type="button"
                aria-label={chunk.title}
                aria-describedby={`${id}-${i}`}
                aria-pressed={current === i}
                onClick={() => (current === i ? close() : setCurrent(i))}
                className={cx(
                  'flex w-full cursor-pointer gap-2 border-0 px-3 py-2.25 text-left text-sm text-ink hover:bg-ground',
                  current === i ? 'bg-ground' : 'bg-transparent',
                )}
              >
                <span className={cx(first, 'shrink-0 font-mono text-xs leading-5')}>
                  {chunk.rank}
                </span>
                <span className="flex min-w-0 flex-1 flex-col">
                  <span className="font-semibold break-words">{chunk.title}</span>
                  <span id={`${id}-${i}`} className="break-words text-muted">
                    {source(chunk)}
                    {/* The column headers are not read out: name each value. */}
                    <span className="sr-only">
                      {stageValues(stages, chunk)
                        .filter(({ value }) => value !== undefined)
                        .map(({ name, value }) => `, ${name.toLowerCase()} ${value}`)
                        .join('')}
                    </span>
                  </span>
                </span>
                {stageValues(stages, chunk).map(({ name, value }) => (
                  <span key={name} className="w-14 shrink-0 text-right font-mono text-xs leading-5">
                    {value}
                  </span>
                ))}
              </button>
            </li>
          ))}
        </ul>
      </div>
      <Drawer
        open={section !== undefined}
        onClose={close}
        placement="right"
        size={480}
        mask={false}
        closable={false}
        aria-label={section?.title ?? 'Section'}
        styles={{ body: { padding: 0 } }}
      >
        {section && current !== null && (
          <div className="box-border flex h-full flex-col gap-2.5 p-5 text-ink">
            <div className="flex items-baseline justify-between gap-3">
              <span className="font-mono text-xs text-muted">
                Section {current + 1} of {chunks.length}
              </span>
              <button
                type="button"
                onClick={close}
                className="cursor-pointer text-sm text-ink underline"
              >
                Close
              </button>
            </div>
            <h2 className="m-0 text-lg font-semibold break-words">{section.title}</h2>
            <p className="m-0 text-sm break-words text-muted">{source(section)}</p>
            <SectionPath chunk={section} stages={stages} />
            {/* One scroll area, so a long metadata list cannot squeeze out the text; keyed, so each section
              starts at its top. */}
            <div
              key={section.chunkId}
              className="flex min-h-0 flex-1 flex-col gap-2.5 overflow-y-auto"
            >
              {section.metadata && <SectionMetadata metadata={section.metadata} />}
              {/* Plain text, as the model saw it: not Markdown, so nothing in it can load or run. */}
              <p className="m-0 border-t border-hairline pt-2.5 text-sm leading-relaxed break-words whitespace-pre-wrap">
                {section.content}
              </p>
            </div>
            <div className="flex gap-3.5 border-t border-hairline pt-2.5">
              <button
                type="button"
                onClick={() => step(-1)}
                className="cursor-pointer text-sm text-ink underline"
              >
                Previous
              </button>
              <button
                type="button"
                onClick={() => step(1)}
                className="cursor-pointer text-sm text-ink underline"
              >
                Next
              </button>
            </div>
          </div>
        )}
      </Drawer>
    </>
  )
}

/** "returns.md · Store policies" */
function source(chunk: RetrievedChunk) {
  return `${chunk.documentName} · ${chunk.kbName}`
}

/** The table's stage columns, in order, with the section's value in each when there is a section. */
function stageValues(stages: Stages, chunk?: RetrievedChunk) {
  const provenance = chunk?.provenance
  return [
    { name: 'Dense', ran: stages.searched, value: rankText(provenance?.denseRank ?? null) },
    { name: 'Keyword', ran: stages.fused, value: rankText(provenance?.keywordRank ?? null) },
    { name: 'Re-rank', ran: stages.reranked, value: rerankText(provenance?.rerankScore ?? null) },
  ].filter(({ ran }) => ran)
}
