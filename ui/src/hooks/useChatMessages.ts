import { useCallback, useMemo, useState } from 'react'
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

  const receive = useCallback((message: ChatMessage) => {
    setReceived((current) =>
      current.some((m) => m.id === message.id) ? current : [...current, message],
    )
  }, [])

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
      receive(message)
      return message
    },
    [sessionId, receive, requestIds],
  )

  return { messages, loading, error, reload, send, receive }
}
