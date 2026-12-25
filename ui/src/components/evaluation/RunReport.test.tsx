import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import RunReport from './RunReport'

const means = (notMeasured: number) => ({ measured: 3, notMeasured, metrics: null })

describe('the note on cases not measured', () => {
  it('says "its evidence" for one case and "their evidence" for more (ADR 106)', () => {
    const { rerender } = render(
      <RunReport
        report={{ k: 3, overall: means(1), byQuestionType: [] } as never}
        agentic={false}
      />,
    )
    expect(
      screen.getByText('1 case was not measured: none of its evidence aligned.'),
    ).toBeInTheDocument()

    rerender(
      <RunReport
        report={{ k: 3, overall: means(2), byQuestionType: [] } as never}
        agentic={false}
      />,
    )
    expect(
      screen.getByText('2 cases were not measured: none of their evidence aligned.'),
    ).toBeInTheDocument()
  })
})
