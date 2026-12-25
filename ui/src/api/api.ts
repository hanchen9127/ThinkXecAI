import { BASE_URL, http, path } from './http'
import type { components, paths } from './schema'

// Request and response types are derived from schema.d.ts, which is generated from the backend's
// OpenAPI document (`npm run gen:api`). CI regenerates it and fails when it, or this file, no longer
// matches the backend. Only endpoints the document does not describe yet are typed by hand below.

// ---------------------------------------------------------------------------
// Type helpers
// ---------------------------------------------------------------------------

type Schemas = components['schemas']

type JsonContent<T> = T extends { content: { 'application/json': infer C } } ? C : never

/** The `data` of a successful response to `method` on `path` (the envelope is unwrapped by http.ts). */
type ResponseData<P extends keyof paths, M extends keyof paths[P]> = paths[P][M] extends {
  responses: { 200: infer R }
}
  ? JsonContent<R> extends { data: infer D }
    ? D
    : never
  : never

/** The JSON request body of `method` on `path`. */
type RequestBody<P extends keyof paths, M extends keyof paths[P]> = paths[P][M] extends {
  requestBody?: infer B
}
  ? JsonContent<B>
  : never

// ---------------------------------------------------------------------------
// Shared types
// ---------------------------------------------------------------------------

export type AgentModel = Schemas['AgentVO']['model']
/** The models an agent can use, in the order a picker shows them (Gemini last: it needs a key, ADR 050). */
export const AGENT_MODELS = [
  'deepseek-flash',
  'qwen3.8-flash',
  'gemini-3.8-flash',
] as const satisfies readonly AgentModel[]

/** Chat options as stored and returned: all fields present. */
export type ChatOptions = Schemas['ChatOptions']

/** Chat options in requests: any field may be left out. */
export type ChatOptionsInput = Schemas['ChatOptionsInput']

export type ChatMessageRole = Schemas['ChatMessageVO']['role']

export type ToolVO = Schemas['ToolVO']
/** A set of data tools an agent can allow as one, with its tools by group (ADR 094). */
export type ToolPack = Schemas['ToolPackVO']
export type ToolType = ToolVO['type']

/** A RAG mode an agent may store, with its label, description, and the default mark (ADR 071). */
export type RagMode = Schemas['RagModeVO']

// ---------------------------------------------------------------------------
// Agent
// ---------------------------------------------------------------------------

export type Agent = Schemas['AgentVO']
export type CreateAgentRequest = RequestBody<'/api/agents', 'post'>
export type UpdateAgentRequest = RequestBody<'/api/agents/{agentId}', 'patch'>

export function listAgents() {
  return http.get<ResponseData<'/api/agents', 'get'>>('/agents')
}

export function createAgent(request: CreateAgentRequest) {
  return http.post<ResponseData<'/api/agents', 'post'>>('/agents', request)
}

export function updateAgent(agentId: string, request: UpdateAgentRequest) {
  return http.patch<ResponseData<'/api/agents/{agentId}', 'patch'>>(
    path`/agents/${agentId}`,
    request,
  )
}

// Delete endpoints always return data: null; the document can only say "no content type" (unknown).
export function deleteAgent(agentId: string) {
  return http.delete<null>(path`/agents/${agentId}`)
}

// ---------------------------------------------------------------------------
// Chat session
// ---------------------------------------------------------------------------

export type ChatSession = Schemas['ChatSessionVO']
export type CreateChatSessionRequest = RequestBody<'/api/chat-sessions', 'post'>
/** Only the title can change; the agent is fixed when the session is created. */
export type UpdateChatSessionRequest = RequestBody<'/api/chat-sessions/{chatSessionId}', 'patch'>

export function listChatSessions() {
  return http.get<ResponseData<'/api/chat-sessions', 'get'>>('/chat-sessions')
}

export function getChatSession(chatSessionId: string) {
  return http.get<ResponseData<'/api/chat-sessions/{chatSessionId}', 'get'>>(
    path`/chat-sessions/${chatSessionId}`,
  )
}

export function listChatSessionsByAgent(agentId: string) {
  return http.get<ResponseData<'/api/chat-sessions/agent/{agentId}', 'get'>>(
    path`/chat-sessions/agent/${agentId}`,
  )
}

export function createChatSession(request: CreateChatSessionRequest) {
  return http.post<ResponseData<'/api/chat-sessions', 'post'>>('/chat-sessions', request)
}

export function updateChatSession(chatSessionId: string, request: UpdateChatSessionRequest) {
  return http.patch<ResponseData<'/api/chat-sessions/{chatSessionId}', 'patch'>>(
    path`/chat-sessions/${chatSessionId}`,
    request,
  )
}

/**
 * Stops the session's running run and those queued behind it, between steps (ADR 060). Answers
 * whether it had any; if not, no notice will follow.
 */
export function stopChatSession(chatSessionId: string) {
  return http.post<ResponseData<'/api/chat-sessions/{chatSessionId}/stop', 'post'>>(
    path`/chat-sessions/${chatSessionId}/stop`,
  )
}

export function deleteChatSession(chatSessionId: string, options?: { keepalive?: boolean }) {
  return http.delete<null>(path`/chat-sessions/${chatSessionId}`, options)
}

// ---------------------------------------------------------------------------
// Chat message
// ---------------------------------------------------------------------------

export type ToolCallMetadata = Schemas['ToolCallMetadata']
export type ToolResponseMetadata = Schemas['ToolResponseMetadata']
/** The tokens one model call used, stored with the reply it produced; not shown in the chat (ADR 076). */
export type TokenUsage = Schemas['TokenUsage']
/**
 * Assistant messages that request tools carry toolCalls; tool messages carry toolResponse; a model's
 * reply carries its call's usage when the provider reported it.
 */
export type ChatMessageMetadata = Schemas['ChatMessageMetadata']
export type ChatMessage = Schemas['ChatMessageVO']
/** Always a user message; assistant, tool, and system messages come only from the agent runtime. */
export type CreateChatMessageRequest = RequestBody<'/api/chat-messages', 'post'>

/** A chat's messages in the order they were saved; with `after`, only those numbered above it (ADR 103). */
export function listChatMessagesBySession(sessionId: string, after?: number) {
  return http.get<ResponseData<'/api/chat-messages/session/{sessionId}', 'get'>>(
    path`/chat-messages/session/${sessionId}`,
    { after },
  )
}

export function createChatMessage(request: CreateChatMessageRequest) {
  return http.post<ResponseData<'/api/chat-messages', 'post'>>('/chat-messages', request)
}

export function deleteChatMessage(chatMessageId: string) {
  return http.delete<null>(path`/chat-messages/${chatMessageId}`)
}

// ---------------------------------------------------------------------------
// Knowledge base
// ---------------------------------------------------------------------------

export type KnowledgeBase = Schemas['KnowledgeBaseVO']
export type CreateKnowledgeBaseRequest = RequestBody<'/api/knowledge-bases', 'post'>
export type UpdateKnowledgeBaseRequest = RequestBody<
  '/api/knowledge-bases/{knowledgeBaseId}',
  'patch'
>

export function listKnowledgeBases() {
  return http.get<ResponseData<'/api/knowledge-bases', 'get'>>('/knowledge-bases')
}

export function createKnowledgeBase(request: CreateKnowledgeBaseRequest) {
  return http.post<ResponseData<'/api/knowledge-bases', 'post'>>('/knowledge-bases', request)
}

export function updateKnowledgeBase(knowledgeBaseId: string, request: UpdateKnowledgeBaseRequest) {
  return http.patch<ResponseData<'/api/knowledge-bases/{knowledgeBaseId}', 'patch'>>(
    path`/knowledge-bases/${knowledgeBaseId}`,
    request,
  )
}

export function deleteKnowledgeBase(knowledgeBaseId: string) {
  return http.delete<null>(path`/knowledge-bases/${knowledgeBaseId}`)
}

// ---------------------------------------------------------------------------
// Document
// ---------------------------------------------------------------------------

export type Document = Schemas['DocumentVO']
/** metadata is server-managed (it holds the stored file path), so requests cannot set it. */
export type CreateDocumentRequest = RequestBody<'/api/documents', 'post'>
export type UpdateDocumentRequest = RequestBody<'/api/documents/{documentId}', 'patch'>

export function listDocuments() {
  return http.get<ResponseData<'/api/documents', 'get'>>('/documents')
}

export function listDocumentsByKb(kbId: string) {
  return http.get<ResponseData<'/api/documents/kb/{kbId}', 'get'>>(path`/documents/kb/${kbId}`)
}

export function createDocument(request: CreateDocumentRequest) {
  return http.post<ResponseData<'/api/documents', 'post'>>('/documents', request)
}

/** One Markdown file (.md / .markdown, UTF-8, at most 1 MB, at least one heading); returns the created document. */
export function uploadDocument(kbId: string, file: File) {
  const formData = new FormData()
  formData.append('kbId', kbId)
  formData.append('file', file)
  return http.postForm<ResponseData<'/api/documents/upload', 'post'>>('/documents/upload', formData)
}

export function updateDocument(documentId: string, request: UpdateDocumentRequest) {
  return http.patch<ResponseData<'/api/documents/{documentId}', 'patch'>>(
    path`/documents/${documentId}`,
    request,
  )
}

export function deleteDocument(documentId: string, options?: { keepalive?: boolean }) {
  return http.delete<null>(path`/documents/${documentId}`, options)
}

// ---------------------------------------------------------------------------
// Tools
// ---------------------------------------------------------------------------

/** Every tool people are shown, fixed and optional, with its label (ADR 065). */
export function listTools() {
  return http.get<ResponseData<'/api/tools', 'get'>>('/tools')
}

/** The data tool packs, in the order the form offers them (ADR 094). */
export function listToolPacks() {
  return http.get<ResponseData<'/api/tool-packs', 'get'>>('/tool-packs')
}

// ---------------------------------------------------------------------------
// RAG modes
// ---------------------------------------------------------------------------

/** The registered modes, in the order the form offers them (ADR 071). */
export function listRagModes() {
  return http.get<ResponseData<'/api/rag-modes', 'get'>>('/rag-modes')
}

// ---------------------------------------------------------------------------
// Retrieval log
// ---------------------------------------------------------------------------

/** One retrieval a run made, with every section as the model saw it (ADR 074). */
export type RetrievalLogEntry = Schemas['RetrievalLogVO']
export type RetrievedChunk = Schemas['RetrievedChunkVO']
export type DocumentMetadata = Schemas['DocumentMetadataVO']
/** How a searched section was found; null for a section a knowledge tool read. */
export type Provenance = Schemas['ProvenanceVO']

/** A session's retrievals, oldest first. */
export function listRetrievalLog(sessionId: string) {
  return http.get<ResponseData<'/api/retrieval-log/session/{sessionId}', 'get'>>(
    path`/retrieval-log/session/${sessionId}`,
  )
}

/** What one user message gave as case conditions, and the conditions after it (ADR 096). */
export type CaseConditionEntry = Schemas['CaseConditionEntryVO']

/** A session's case conditions by user message read, oldest first; empty for a session never read. */
export function listCaseConditions(sessionId: string) {
  return http.get<ResponseData<'/api/case-conditions/session/{sessionId}', 'get'>>(
    path`/case-conditions/session/${sessionId}`,
  )
}

// ---------------------------------------------------------------------------
// Evaluation (ADR 076, 077, 079, 080)
// ---------------------------------------------------------------------------

export type BenchmarkImport = Schemas['BenchmarkImportVO']
export type UnalignedEvidence = Schemas['UnalignedEvidenceVO']
export type EvalDataset = Schemas['EvalDatasetVO']
export type EvalCaseSummary = Schemas['EvalCaseSummaryVO']
export type EvalCase = Schemas['EvalCaseVO']
export type EvalRun = Schemas['EvalRunVO']
export type EvalRunReport = Schemas['EvalRunReportVO']
export type EvalMeans = Schemas['MeansVO']
export type EvalCaseResult = Schemas['CaseResultVO']
export type EvalScoring = Schemas['EvalScoringVO']
export type EvalScoringReport = Schemas['EvalScoringReportVO']
export type EvalScoredCase = Schemas['EvalScoredCaseVO']
export type EvalWaitingItem = Schemas['EvalWaitingItemVO']
export type EvalComparison = Schemas['EvalComparisonVO']
export type ComparedScoring = Schemas['ComparedScoringVO']
export type ComparedFigures = Schemas['ComparedFiguresVO']
export type ChunkRef = Schemas['ChunkRefVO']
export type QuestionType = EvalCaseSummary['questionType']
export type Split = EvalCaseSummary['split']
export type StartEvalRunRequest = RequestBody<'/api/eval/runs', 'post'>

/** A case filter; a filter left out does not restrict. */
export interface EvalCaseFilters {
  questionTypes?: QuestionType[]
  splits?: Split[]
  difficulties?: number[]
}

/** Every import, the latest started first. */
export function listBenchmarkImports() {
  return http.get<ResponseData<'/api/benchmark/import', 'get'>>('/benchmark/import')
}

/** Starts importing the release in the backend's dataset folder; answers at once, `RUNNING`. */
export function startBenchmarkImport() {
  return http.post<ResponseData<'/api/benchmark/import', 'post'>>('/benchmark/import')
}

export function getBenchmarkImport(importId: string) {
  return http.get<ResponseData<'/api/benchmark/import/{importId}', 'get'>>(
    path`/benchmark/import/${importId}`,
  )
}

/** The datasets, newest first, with their case counts. */
export function listEvalDatasets() {
  return http.get<ResponseData<'/api/eval/datasets', 'get'>>('/eval/datasets')
}

/** A dataset's cases by external id, those the filters allow. */
export function listEvalCases(datasetId: string, filters: EvalCaseFilters = {}) {
  return http.get<ResponseData<'/api/eval/datasets/{datasetId}/cases', 'get'>>(
    path`/eval/datasets/${datasetId}/cases`,
    { ...filters },
  )
}

/** One case with its reference answer and each piece of evidence. */
export function getEvalCase(caseId: string) {
  return http.get<ResponseData<'/api/eval/cases/{caseId}', 'get'>>(path`/eval/cases/${caseId}`)
}

/** The registered retrieval strategies' names. */
export function listEvalStrategies() {
  return http.get<ResponseData<'/api/eval/strategies', 'get'>>('/eval/strategies')
}

/** A dataset's runs, the latest started first. */
export function listEvalRuns(datasetId: string) {
  return http.get<ResponseData<'/api/eval/runs', 'get'>>('/eval/runs', { datasetId })
}

/** Stops a running run before its next case; answers with the run as it is then. */
export function stopEvalRun(runId: string) {
  return http.post<ResponseData<'/api/eval/runs/{runId}/stop', 'post'>>(
    path`/eval/runs/${runId}/stop`,
  )
}

/** The means of a completed or stopped run, by strategy, k, and question type. */
export function getEvalRunReport(runId: string) {
  return http.get<ResponseData<'/api/eval/runs/{runId}/report', 'get'>>(
    path`/eval/runs/${runId}/report`,
  )
}

/** Each case's result at one strategy and k; `missesOnly` keeps the measured cases with recall 0. */
export function getEvalRunResults(
  runId: string,
  query: { strategy: string; k: number; missesOnly: boolean },
) {
  return http.get<ResponseData<'/api/eval/runs/{runId}/results', 'get'>>(
    path`/eval/runs/${runId}/results`,
    query,
  )
}

/** Starts a run; it answers at once, `RUNNING`, and goes on in the background. */
export function startEvalRun(request: StartEvalRunRequest) {
  return http.post<ResponseData<'/api/eval/runs', 'post'>>('/eval/runs', request)
}

export function getEvalRun(runId: string) {
  return http.get<ResponseData<'/api/eval/runs/{runId}', 'get'>>(path`/eval/runs/${runId}`)
}

/** A run's answer scorings, the latest started first. */
export function listEvalScorings(runId: string) {
  return http.get<ResponseData<'/api/eval/runs/{runId}/scorings', 'get'>>(
    path`/eval/runs/${runId}/scorings`,
  )
}

/** Starts scoring a completed agent run; it answers at once, `RUNNING`, and goes on in the background. */
export function startEvalScoring(runId: string) {
  return http.post<ResponseData<'/api/eval/runs/{runId}/scorings', 'post'>>(
    path`/eval/runs/${runId}/scorings`,
  )
}

export function getEvalScoring(scoringId: string) {
  return http.get<ResponseData<'/api/eval/scorings/{scoringId}', 'get'>>(
    path`/eval/scorings/${scoringId}`,
  )
}

/** A completed scoring's figures, overall and by question type, from the verdicts given so far. */
export function getEvalScoringReport(scoringId: string) {
  return http.get<ResponseData<'/api/eval/scorings/{scoringId}/report', 'get'>>(
    path`/eval/scorings/${scoringId}/report`,
  )
}

/** A completed scoring's cases, by external id, with their verdicts, claims and scores. */
export function getEvalScoringResults(scoringId: string) {
  return http.get<ResponseData<'/api/eval/scorings/{scoringId}/results', 'get'>>(
    path`/eval/scorings/${scoringId}/results`,
  )
}

/** What waits for a judge: each answer not yet judged, then each disputed statement. */
export function listEvalScoringWaiting(scoringId: string) {
  return http.get<ResponseData<'/api/eval/scorings/{scoringId}/waiting', 'get'>>(
    path`/eval/scorings/${scoringId}/waiting`,
  )
}

/** Everything the overview page shows, in one read (ADR 105). */
export type Overview = ResponseData<'/api/overview', 'get'>

export function getOverview() {
  return http.get<Overview>('/overview')
}

/** Two or three completed scorings of one dataset, side by side over the cases all of them scored. */
export function getEvalComparison(scoringIds: readonly string[]) {
  return http.get<ResponseData<'/api/eval/comparisons', 'get'>>('/eval/comparisons', {
    scorings: scoringIds,
  })
}

// ---------------------------------------------------------------------------
// SSE (not described by OpenAPI, so typed by hand)
// ---------------------------------------------------------------------------

export type SseMessageType =
  | 'AI_GENERATED_CONTENT'
  | 'AI_TEXT'
  | 'AI_PLANNING'
  | 'AI_THINKING'
  | 'AI_EXECUTING'
  | 'AI_DONE'

export interface SseMessagePayload {
  message: ChatMessage | null
  statusText: string | null
  done: boolean
}

export interface SseMessageEvent {
  type: SseMessageType
  payload: SseMessagePayload
  metadata: {
    chatMessageId: string | null
  }
}

export function getSseUrl(chatSessionId: string): string {
  return BASE_URL.replace(/\/api$/, '') + path`/sse/connect/${chatSessionId}`
}
