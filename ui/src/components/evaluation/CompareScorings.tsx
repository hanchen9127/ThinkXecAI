import { Button } from 'antd'
import { useCallback, useMemo, useState } from 'react'
import { useNavigate } from 'react-router'
import {
  type EvalRun,
  type EvalScoring,
  getEvalScoringReport,
  listEvalScorings,
} from '../../api/api'
import { useRagModes } from '../../hooks/useRagModes'
import { useRemoteData } from '../../hooks/useRemoteData'
import { cx } from '../../utils/cx'
import { formatApiTimestamp } from '../../utils/time'
import LoadError from '../LoadError'
import { formatMetric } from './evaluation'

const CELL = 'border-b border-hairline px-3 py-2.5 align-top'
const HEAD = 'border-b border-line px-3 py-2 font-medium'

interface Choice {
  scoring: EvalScoring
  run: EvalRun
}

/** The address of the comparison of these scorings, in the order given. */
function comparisonPath(scoringIds: readonly string[]): string {
  return `/evaluation/compare?${new URLSearchParams({ scorings: scoringIds.join(',') })}`
}

/**
 * A dataset's completed scorings, each with a tick, and opening the comparison of two or three of them
 * (element 1 A, ADR 101). Any completed scoring of a completed agent run can be picked, older ones too.
 */
export default function CompareScorings({ runs }: { runs: EvalRun[] }) {
  const agentRuns = useMemo(
    () => runs.filter((run) => run.kind === 'AGENT' && run.status === 'COMPLETED'),
    [runs],
  )
  const load = useCallback(
    () =>
      Promise.all(
        agentRuns.map((run) =>
          listEvalScorings(run.id).then((scorings) =>
            scorings
              .filter((scoring) => scoring.status === 'COMPLETED')
              .map((scoring): Choice => ({ scoring, run })),
          ),
        ),
      ).then((lists) =>
        lists.flat().sort((a, b) => b.scoring.startedAt.localeCompare(a.scoring.startedAt)),
      ),
    [agentRuns],
  )
  const choices = useRemoteData(agentRuns.length > 0 ? load : null)
  const [picked, setPicked] = useState<string[]>([])
  const navigate = useNavigate()
  const modes = useRagModes()

  if (agentRuns.length === 0) return null

  const toggle = (id: string) =>
    setPicked((current) =>
      current.includes(id) ? current.filter((one) => one !== id) : [...current, id],
    )
  const ready = picked.length >= 2 && picked.length <= 3
  const hint =
    picked.length < 2
      ? 'Pick two or three scorings to compare.'
      : picked.length > 3
        ? 'Pick at most three scorings.'
        : undefined

  return (
    <section aria-labelledby="compare-heading" className="flex flex-col gap-2.5">
      <h2 id="compare-heading" className="m-0 text-lg font-semibold">
        Compare scorings
      </h2>
      {choices.data === undefined ? (
        choices.error !== undefined ? (
          <LoadError what="the scorings" error={choices.error} onRetry={choices.reload} />
        ) : (
          <p className="m-0 text-sm text-muted">Loading the scorings…</p>
        )
      ) : choices.data.length === 0 ? (
        <p className="m-0 text-sm text-muted">
          No completed scoring yet. Score a completed agent run from its page.
        </p>
      ) : (
        <>
          <table className="w-full border-separate border-spacing-0 overflow-hidden rounded-ui border border-line bg-surface text-sm">
            <thead>
              <tr className="text-left text-muted">
                <th className={HEAD}>
                  <span className="sr-only">Pick</span>
                </th>
                <th className={HEAD}>Agent</th>
                <th className={HEAD}>Mode</th>
                <th className={HEAD}>Model</th>
                <th className={cx(HEAD, 'text-right')}>Pass rate of all cases</th>
                <th className={HEAD}>Scored</th>
              </tr>
            </thead>
            <tbody>
              {choices.data.map(({ scoring, run }) => {
                const agent = run.agent
                const mode = agent ? (modes.find(agent.ragMode)?.label ?? agent.ragMode) : '–'
                const scored = formatApiTimestamp(scoring.finishedAt ?? scoring.startedAt)
                return (
                  <tr key={scoring.id}>
                    <td className={CELL}>
                      <input
                        type="checkbox"
                        checked={picked.includes(scoring.id)}
                        onChange={() => toggle(scoring.id)}
                        aria-label={`Pick the scoring of ${agent?.name ?? 'the run'}, ${mode}, ${scored}`}
                        className="size-4 accent-ink"
                      />
                    </td>
                    <td className={CELL}>{agent?.name ?? '–'}</td>
                    <td className={CELL}>{mode}</td>
                    <td className={CELL}>{agent?.model ?? '–'}</td>
                    <td className={cx(CELL, 'text-right font-mono text-xs')}>
                      <PassRateAllCases scoringId={scoring.id} />
                    </td>
                    <td className={cx(CELL, 'text-muted')}>{scored}</td>
                  </tr>
                )
              })}
            </tbody>
          </table>
          <div className="flex items-center gap-3">
            <Button
              type="primary"
              disabled={!ready}
              onClick={() => navigate(comparisonPath(picked))}
            >
              {ready ? `Compare ${picked.length} scorings` : 'Compare'}
            </Button>
            {hint && <span className="text-sm text-muted">{hint}</span>}
          </div>
        </>
      )}
    </section>
  )
}

/** A completed scoring's pass rate over every case, read from its report. */
function PassRateAllCases({ scoringId }: { scoringId: string }) {
  const load = useCallback(() => getEvalScoringReport(scoringId), [scoringId])
  const { data } = useRemoteData(load)
  return <>{formatMetric(data?.overall.passRateAllCases ?? undefined)}</>
}
