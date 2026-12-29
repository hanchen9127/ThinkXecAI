import { Link } from 'react-router'
import { useRagModes } from '../../hooks/useRagModes'
import { cx } from '../../utils/cx'
import { type Step } from './steps'
import { CARD } from './overviewStyles'

/** What the app is for, and one button for the next step; none once every step is done. */
export default function Intro({ next }: { next: Step | undefined }) {
  const { ragModes, loading } = useRagModes()
  return (
    // The intro sets the band's height; its button sits at the bottom (ADR 106, amended 2026-12-25).
    <section aria-labelledby="overview-intro" className={cx(CARD, 'col-span-2 flex flex-col')}>
      <h2 id="overview-intro" className="m-0 mb-1.5 max-w-3xl text-3xl leading-tight font-semibold">
        Build AI agents you can trust, inspect, and evaluate.
      </h2>
      <p className="m-0 mb-3 text-lg text-ink">
        Grounded in your knowledge. Transparent in execution. Measurable in performance.
      </p>
      <p className="m-0 max-w-3xl text-base leading-relaxed text-muted">
        Explore how different RAG strategies power AI agents. Trace every retrieval, inspect every
        tool call, and benchmark Naive, Hybrid, and Agentic approaches using a consistent evaluation
        framework.
      </p>
      {/* While the modes load, three empty boxes hold their place, so the band does not jump; a load that fails
          leaves them out. */}
      {loading && ragModes.length === 0 && (
        <div
          aria-hidden="true"
          data-testid="mode-placeholders"
          className="mt-4 grid grid-cols-3 gap-2.5"
        >
          {[0, 1, 2].map((index) => (
            <div key={index} className="h-24 rounded-ui border border-line bg-ground" />
          ))}
        </div>
      )}
      {ragModes.length > 0 && (
        <ul aria-label="RAG modes" className="m-0 mt-4 grid list-none grid-cols-3 gap-2.5 p-0">
          {ragModes.map((mode) => (
            <li key={mode.name} className="rounded-ui border border-line px-3 py-2.5">
              <b className="block font-semibold">{mode.label}</b>
              <span className="text-sm text-muted">{mode.description}</span>
            </li>
          ))}
        </ul>
      )}
      {next && (
        <div className="mt-auto pt-4">
          <Link
            to={next.to}
            className="inline-block rounded-ui bg-ink px-4 py-2 text-base font-semibold text-white no-underline hover:bg-ink/90"
          >
            {next.action}
          </Link>
        </div>
      )}
    </section>
  )
}
