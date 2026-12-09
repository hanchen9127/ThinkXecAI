import { act, renderHook } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { usePolling } from './usePolling'

afterEach(() => {
  vi.useRealTimers()
})

describe('usePolling', () => {
  it('polls again on the next tick after a poll that fails', async () => {
    vi.useFakeTimers()
    const poll = vi
      .fn<() => Promise<unknown>>()
      .mockRejectedValueOnce(new Error('down'))
      .mockResolvedValue(undefined)
    renderHook(() => usePolling(poll, true, 2000))

    await act(() => vi.advanceTimersByTimeAsync(2000))
    expect(poll).toHaveBeenCalledTimes(1)
    await act(() => vi.advanceTimersByTimeAsync(2000))
    expect(poll).toHaveBeenCalledTimes(2)
  })
})
