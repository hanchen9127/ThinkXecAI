import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import type { EvalRunReport } from '../../api/api'
import RunReport from './RunReport'

/** A report at one k with no figures, only how many cases were measured. */
const report = (notMeasured: number): EvalRunReport['strategies'][number]['byK'][number] => ({
  k: 3,
  overall: { measured: 3, notMeasured, metrics: null },
  byQuestionType: [],
})

describe('the note on cases not measured', () => {
  it('says "its evidence" for one case and "their evidence" for more (ADR 106)', () => {
    const { rerender } = render(<RunReport report={report(1)} agentic={false} />)
    expect(
      screen.getByText('1 case was not measured: none of its evidence aligned.'),
    ).toBeInTheDocument()

    rerender(<RunReport report={report(2)} agentic={false} />)
    expect(
      screen.getByText('2 cases were not measured: none of their evidence aligned.'),
    ).toBeInTheDocument()
  })
})
