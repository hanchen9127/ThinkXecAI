// Compile-time checks, run by `npm run typecheck` (never imported, so never bundled). They pin the
// types derived from schema.d.ts, so a broken helper cannot silently turn them into `never` or `any`.
import type {
  AGENT_MODELS,
  Agent,
  AgentModel,
  ChatMessage,
  ChatMessageMetadata,
  ChatOptionsInput,
  CreateAgentRequest,
  CreateChatMessageRequest,
  Document,
  DocumentMetadata,
  RetrievalLogEntry,
  Provenance,
  RetrievedChunk,
  TokenUsage,
  ToolType,
  ToolVO,
  UpdateChatSessionRequest,
  createAgent,
  deleteAgent,
  listAgents,
  listChatMessagesBySession,
  listRetrievalLog,
  listTools,
  uploadDocument,
} from './api'

type Equal<A, B> =
  (<T>() => T extends A ? 1 : 2) extends <T>() => T extends B ? 1 : 2 ? true : false
type Expect<T extends true> = T
type Data<F extends (...args: never[]) => Promise<unknown>> = Awaited<ReturnType<F>>

export type ApiTypeChecks = [
  Expect<Equal<Data<typeof listAgents>, Agent[]>>,
  Expect<Equal<Data<typeof createAgent>, Agent>>,
  Expect<Equal<Data<typeof deleteAgent>, null>>,
  Expect<Equal<Data<typeof listChatMessagesBySession>, ChatMessage[]>>,
  Expect<Equal<Data<typeof uploadDocument>, Document>>,
  Expect<Equal<Data<typeof listTools>, ToolVO[]>>,
  Expect<Equal<ToolType, 'FIXED' | 'OPTIONAL'>>,
  Expect<Equal<keyof ToolVO, 'name' | 'callName' | 'label' | 'description' | 'type'>>,
  Expect<Equal<AgentModel, 'deepseek-flash' | 'gemini-3.8-flash' | 'qwen3.8-flash'>>,
  // A model added to the backend fails here until the picker lists it.
  Expect<Equal<(typeof AGENT_MODELS)[number], AgentModel>>,
  Expect<Equal<Agent['id'], string>>,
  Expect<Equal<Agent['description'], string | null>>,
  Expect<Equal<ChatMessage['metadata'], ChatMessageMetadata | null>>,
  Expect<Equal<keyof ChatMessageMetadata, 'askUser' | 'toolCalls' | 'toolResponse' | 'usage'>>,
  Expect<Equal<ChatMessageMetadata['usage'], TokenUsage | undefined>>,
  Expect<Equal<keyof TokenUsage, 'promptTokens' | 'completionTokens' | 'totalTokens'>>,
  Expect<Equal<TokenUsage['totalTokens'], number>>,
  Expect<Equal<CreateAgentRequest['chatOptions'], ChatOptionsInput | undefined>>,
  Expect<Equal<ChatOptionsInput['temperature'], number | undefined>>,
  Expect<Equal<keyof UpdateChatSessionRequest, 'title'>>,
  Expect<
    Equal<CreateChatMessageRequest, { sessionId: string; requestId: string; content: string }>
  >,
  Expect<Equal<Data<typeof listRetrievalLog>, RetrievalLogEntry[]>>,
  Expect<Equal<RetrievalLogEntry['kind'], 'RETRIEVAL' | 'DATA_TOOL' | 'KNOWLEDGE_TOOL'>>,
  Expect<Equal<RetrievalLogEntry['chunks'], RetrievedChunk[]>>,
  Expect<Equal<RetrievalLogEntry['toolMessageId'], string | null>>,
  Expect<Equal<RetrievedChunk['provenance'], Provenance | null>>,
  Expect<Equal<Provenance['denseRank'], number | null>>,
  Expect<Equal<RetrievedChunk['metadata'], DocumentMetadata | null>>,
  Expect<Equal<DocumentMetadata['effectiveFrom'], string | null>>,
]
