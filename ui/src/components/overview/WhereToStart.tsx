import { Link } from 'react-router'
import { cx } from '../../utils/cx'
import { type Step } from './steps'
import { CARD, HEAD, LANES } from './overviewStyles'

export default function WhereToStart({ steps }: { steps: Step[] }) {
  return (
    <section aria-labelledby="where-to-start" className={CARD}>
      <h2 id="where-to-start" className={cx(HEAD, 'mb-1')}>
        Where to start
      </h2>
      {(['chat', 'evaluate'] as const).map((lane) => (
        <div key={lane}>
          <p id={`lane-${lane}`} className="m-0 mt-3 mb-1 text-base text-muted">
            {LANES[lane]}
          </p>
          <ol aria-labelledby={`lane-${lane}`} className="m-0 list-none p-0">
            {steps
              .filter((step) => step.lane === lane)
              .map((step) => (
                <li key={step.id}>
                  <StepRow step={step} number={steps.indexOf(step) + 1} />
                </li>
              ))}
          </ol>
        </div>
      ))}
    </section>
  )
}

function StepRow({ step, number }: { step: Step; number: number }) {
  return (
    <Link
      to={step.to}
      aria-label={`${number}. ${step.title}: ${step.next ? 'do this next' : step.done ? `done, ${step.state}` : step.state}. Opens ${step.opens}.`}
      aria-current={step.next ? 'step' : undefined}
      className={cx(
        '-mx-2.5 flex items-center gap-2.5 rounded-ui border border-transparent px-2.5 py-2.5 text-ink no-underline',
        'transition-colors hover:border-ink hover:bg-ground motion-reduce:transition-none',
        'focus-visible:border-ink focus-visible:bg-ground focus-visible:outline-2 focus-visible:outline-ink',
      )}
    >
      <span className="w-7 shrink-0 text-base text-muted">{number}</span>
      <span className="min-w-0 flex-1">
        <b className="block text-base font-semibold">{step.title}</b>
        <span className="block text-base text-muted">{step.description}</span>
      </span>
      <span
        className={cx(
          'shrink-0 text-sm whitespace-nowrap',
          step.next
            ? 'rounded-full border-2 border-ink px-2.5 py-0.5 font-semibold'
            : step.done
              ? 'text-ink'
              : 'text-muted',
        )}
      >
        {step.next ? 'Do this next' : step.done ? `✓ ${step.state}` : step.state}
      </span>
    </Link>
  )
}
