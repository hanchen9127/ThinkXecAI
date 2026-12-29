import { getOverview } from '../../api/api'
import { useRemoteData } from '../../hooks/useRemoteData'
import LoadError from '../LoadError'
import { overviewSteps } from '../overview/steps'
import Intro from '../overview/Intro'
import Chats from '../overview/Chats'
import Tiles from '../overview/Tiles'
import WhereToStart from '../overview/WhereToStart'
import Agents from '../overview/Agents'
import KnowledgeBases from '../overview/KnowledgeBases'
import Evaluation from '../overview/Evaluation'

/**
 * `/` (ADR 105, amended): an intro naming the next step beside the latest chats, four number tiles, then the steps
 * as a numbered list beside the agents, knowledge bases and latest evaluation, all from one `GET /api/overview`.
 */
export default function OverviewView() {
  const overview = useRemoteData(getOverview)
  const data = overview.data
  const steps = data && overviewSteps(data)
  return (
    <div className="mx-auto flex w-full max-w-7xl flex-col gap-4.5 px-10 py-8">
      <h1 className="m-0 text-xl font-semibold">ThinkXecAI</h1>
      {overview.error !== undefined && (
        <LoadError what="the overview" error={overview.error} onRetry={overview.reload} />
      )}
      {overview.loading && !data && <p className="m-0 text-muted">Loading the overview…</p>}
      {data && steps && (
        <>
          {/* The intro and the Carry on card share the row's height (ADR 106, amended 2026-12-25). */}
          <div className="grid grid-cols-3 gap-4.5">
            <Intro next={steps.find((step) => step.next)} />
            <Chats chats={data.chats} hasAgents={data.agents.total > 0} />
          </div>
          <Tiles overview={data} />
          <div className="grid grid-cols-2 items-start gap-4.5">
            <WhereToStart steps={steps} />
            <div className="flex min-w-0 flex-col gap-4.5">
              <Agents agents={data.agents} />
              <KnowledgeBases kbs={data.knowledgeBases} />
              <Evaluation evaluation={data.evaluation} />
            </div>
          </div>
        </>
      )}
    </div>
  )
}
