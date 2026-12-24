import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { type ChatMessage, createChatMessage, listChatMessagesBySession } from '../api/api'
import { useRemoteData } from './useRemoteData'
import { useRequestIds } from './useRequestIds'

/**
 * One chat's messages and sending a user message to it (which starts an agent run). Messages the
 * agent pushes over SSE are added with `receive`; a message that also comes with a reload of the
 * history appears once (by id, ISSUE-007).
 */
export function useChatMessages(sessionId: string) {
  const load = useMemo(() => () => listChatMessagesBySession(sessionId), [sessionId])
  const { data, loading, error, reload } = useRemoteData(load)
  const [received, setReceived] = useState<ChatMessage[]>([])

  const messages = useMemo(() => {
    const byId = new Map<string, ChatMessage>()
    for (const message of [...(data ?? []), ...received]) {
      if (!byId.has(message.id)) byId.set(message.id, message)
    }
    return [...byId.values()]
  }, [data, received])
  // The highest number heard from a load or the stream. A sent message's own number is left out: a reply saved
  // before it while the stream was down would be skipped by a catch-up after it (ADR 103).
  const heard = useRef(0)
  useEffect(() => {
    for (const message of data ?? []) heard.current = Math.max(heard.current, message.seq)
  }, [data])

  const add = useCallback((message: ChatMessage) => {
    setReceived((current) =>
      current.some((m) => m.id === message.id) ? current : [...current, message],
    )
  }, [])

  /** Adds a message the stream or a catch-up brought. */
  const receive = useCallback(
    (message: ChatMessage) => {
      heard.current = Math.max(heard.current, message.seq)
      add(message)
    },
    [add],
  )

  /**
   * Loads what was saved after the highest number heard, or every message when none was: what a reconnect may
   * have missed (ADR 103). If that fails, the whole history is loaded again.
   */
  const catchUp = useCallback(() => {
    const highest = heard.current
    listChatMessagesBySession(sessionId, highest === 0 ? undefined : highest).then(
      (missed) => missed.forEach(receive),
      () => reload(),
    )
  }, [sessionId, receive, reload])

  const requestIds = useRequestIds()

  /**
   * Sends a user message. The same send made again after a failure reuses its request id, so a message saved
   * before its answer was lost is not saved twice (ADR 102). `attempt` names the send: a message typed in the
   * composer by default; Try again names the run it answers, so it is a new message even when a typed send of the
   * same question failed, and clicked again after its own failure it reuses its own id.
   */
  const send = useCallback(
    async (content: string, attempt = 'composer') => {
      const key = `${sessionId}\n${attempt}\n${content}`
      const message = await createChatMessage({
        sessionId,
        requestId: requestIds.idFor(key),
        content,
      })
      requestIds.sent(key)
      add(message)
      return message
    },
    [sessionId, add, requestIds],
  )

  return { messages, loading, error, reload, catchUp, send, receive }
}
