package com.thinkxecai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exports the OpenAPI document generated from the controllers to backend/target/openapi.json. CI
 * regenerates the frontend's API types from that file and fails when they drift from ui/src/api.
 * The assertions check that the document lists exactly the specified endpoints and describes
 * response fields the way Jackson writes them.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OpenApiExportTest {

    static final Path OUTPUT = Path.of("target", "openapi.json");

    /** Every JSON endpoint in tech-stack.md (SSE is not JSON and is not described). */
    private static final Map<String, List<String>> ENDPOINTS = new TreeMap<>(Map.ofEntries(
            Map.entry("/api/agents", List.of("get", "post")),
            Map.entry("/api/agents/{agentId}", List.of("delete", "patch")),
            Map.entry("/api/chat-sessions", List.of("get", "post")),
            Map.entry("/api/chat-sessions/{chatSessionId}", List.of("delete", "get", "patch")),
            Map.entry("/api/chat-sessions/{chatSessionId}/stop", List.of("post")),
            Map.entry("/api/chat-sessions/agent/{agentId}", List.of("get")),
            Map.entry("/api/chat-messages", List.of("post")),
            Map.entry("/api/chat-messages/{chatMessageId}", List.of("delete")),
            Map.entry("/api/chat-messages/session/{sessionId}", List.of("get")),
            Map.entry("/api/knowledge-bases", List.of("get", "post")),
            Map.entry("/api/knowledge-bases/{knowledgeBaseId}", List.of("delete", "patch")),
            Map.entry("/api/knowledge-bases/{knowledgeBaseId}/re-embed", List.of("post")),
            Map.entry("/api/documents", List.of("get", "post")),
            Map.entry("/api/documents/{documentId}", List.of("delete", "patch")),
            Map.entry("/api/documents/kb/{kbId}", List.of("get")),
            Map.entry("/api/documents/upload", List.of("post")),
            Map.entry("/api/tools", List.of("get")),
            Map.entry("/api/tool-packs", List.of("get")),
            Map.entry("/api/rag-modes", List.of("get")),
            Map.entry("/api/retrieval-log/session/{sessionId}", List.of("get")),
            Map.entry("/api/case-conditions/session/{sessionId}", List.of("get")),
            Map.entry("/api/benchmark/import", List.of("get", "post")),
            Map.entry("/api/benchmark/import/{importId}", List.of("get")),
            Map.entry("/api/eval/runs", List.of("get", "post")),
            Map.entry("/api/eval/datasets", List.of("get")),
            Map.entry("/api/eval/datasets/{datasetId}", List.of("get")),
            Map.entry("/api/eval/datasets/{datasetId}/cases", List.of("get")),
            Map.entry("/api/eval/cases/{caseId}", List.of("get")),
            Map.entry("/api/eval/strategies", List.of("get")),
            Map.entry("/api/eval/runs/{runId}", List.of("get")),
            Map.entry("/api/eval/runs/{runId}/stop", List.of("post")),
            Map.entry("/api/eval/runs/{runId}/report", List.of("get")),
            Map.entry("/api/eval/runs/{runId}/results", List.of("get")),
            Map.entry("/api/eval/runs/{runId}/scorings", List.of("get", "post")),
            Map.entry("/api/eval/scorings/{scoringId}", List.of("get")),
            Map.entry("/api/eval/scorings/{scoringId}/report", List.of("get")),
            Map.entry("/api/eval/scorings/{scoringId}/results", List.of("get")),
            Map.entry("/api/eval/scorings/{scoringId}/waiting", List.of("get")),
            Map.entry("/api/eval/scorings/{scoringId}/waiting/{itemId}", List.of("post")),
            Map.entry("/api/eval/scorings/{scoringId}/stop", List.of("post")),
            Map.entry("/api/eval/scorings/{scoringId}/resume", List.of("post"))));

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private JsonNode document;

    @BeforeEach
    void exportTheOpenApiDocument() throws Exception {
        String body = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        document = objectMapper.readTree(body);

        Files.createDirectories(OUTPUT.getParent());
        Files.writeString(OUTPUT, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(document) + "\n");
    }

    @Test
    void describesExactlyTheSpecifiedEndpoints() {
        Map<String, List<String>> described = new TreeMap<>();
        document.get("paths").properties().forEach(path -> {
            List<String> methods = new ArrayList<>();
            path.getValue().fieldNames().forEachRemaining(methods::add);
            described.put(path.getKey(), methods.stream().sorted().toList());
        });

        assertThat(described).isEqualTo(ENDPOINTS);
    }

    @Test
    void responseFieldsAreRequiredAndNullOnlyWhereAnnotated() {
        JsonNode agent = schema("AgentVO");
        assertThat(names(agent.get("required"))).containsExactlyInAnyOrderElementsOf(names(agent.get("properties")));
        assertThat(agent.at("/properties/name/type").asText()).isEqualTo("string");
        assertThat(names(agent.at("/properties/description/type"))).containsExactly("string", "null");

        JsonNode message = schema("ChatMessageVO");
        assertThat(message.at("/properties/metadata/oneOf/0/$ref").asText()).isEqualTo("#/components/schemas/ChatMessageMetadata");
        assertThat(message.at("/properties/metadata/oneOf/1/type").asText()).isEqualTo("null");
        // the null belongs to the field, not to the shared type it refers to
        JsonNode metadata = schema("ChatMessageMetadata");
        assertThat(names(metadata.get("type"))).containsExactly("object");
        assertThat(names(metadata.get("properties"))).containsExactlyInAnyOrder("toolCalls", "toolResponse", "usage",
                "askUser");
        assertThat(names(schema("AskUserMetadata").get("required"))).containsExactlyInAnyOrder("missingFields", "question");
        assertThat(names(schema("TokenUsage").get("required"))).containsExactlyInAnyOrder("promptTokens", "completionTokens", "totalTokens");

        assertThat(names(schema("ChatOptions").get("required"))).containsExactlyInAnyOrder("temperature", "topP", "messageLength");

        assertThat(names(agent.at("/properties/model/enum"))).containsExactly("deepseek-chat", "gemini-3.8-flash", "qwen3.8-flash");
        assertThat(names(schema("ApiResponseVoid").get("required"))).containsExactlyInAnyOrder("code", "message", "data");

        JsonNode tool = schema("ToolVO");
        assertThat(names(tool.get("required"))).containsExactlyInAnyOrder("name", "callName", "label", "description", "type");
        assertThat(names(tool.at("/properties/type/enum"))).containsExactly("FIXED", "OPTIONAL");

        // A mode name is any registered name, so it is a plain string, never an enum (ADR 071).
        assertThat(agent.at("/properties/ragMode/type").asText()).isEqualTo("string");
        assertThat(agent.at("/properties/ragMode/enum").isMissingNode()).isTrue();
        JsonNode ragMode = schema("RagModeVO");
        assertThat(names(ragMode.get("required"))).containsExactlyInAnyOrder("name", "label", "description", "isDefault",
                "offersDataToolPacks");
        assertThat(ragMode.at("/properties/isDefault/type").asText()).isEqualTo("boolean");
        assertThat(ragMode.at("/properties/offersDataToolPacks/type").asText()).isEqualTo("boolean");

        // The retrieval log (ADR 074): every field present; only the data-tool fields, the strategy, and the
        // stages a strategy may not run can be null.
        JsonNode log = schema("RetrievalLogVO");
        assertThat(names(log.get("required"))).containsExactlyInAnyOrder("id", "sessionId", "triggerMessageId",
                "toolMessageId", "kind", "mode", "strategy", "toolName", "query", "filters", "kbIds", "chunks",
                "recordIds", "durationMs", "createdAt");
        assertThat(names(log.at("/properties/kind/enum"))).containsExactly("RETRIEVAL", "DATA_TOOL", "KNOWLEDGE_TOOL");
        assertThat(names(log.at("/properties/toolMessageId/type"))).containsExactly("string", "null");
        assertThat(names(log.at("/properties/query/type"))).containsExactly("string");
        assertThat(log.at("/properties/chunks/items/$ref").asText()).isEqualTo("#/components/schemas/RetrievedChunkVO");
        JsonNode chunk = schema("RetrievedChunkVO");
        assertThat(names(chunk.get("required"))).containsExactlyInAnyOrder("chunkId", "documentId", "kbId", "title",
                "content", "documentName", "kbName", "rank", "provenance", "metadata");
        // A section a knowledge tool read has no provenance; the field is nullable as the metadata is.
        assertThat(chunk.at("/properties/provenance").toString().replace("ProvenanceVO", "X"))
                .isEqualTo(chunk.at("/properties/metadata").toString().replace("DocumentMetadataVO", "X"));
        // Case conditions (ADR 096): every field present; only a correction's old value can be null.
        JsonNode entry = schema("CaseConditionEntryVO");
        assertThat(names(entry.get("required"))).containsExactlyInAnyOrder("messageId", "failed", "changes",
                "conditions");
        JsonNode change = schema("ConditionChangeVO");
        assertThat(names(change.get("required"))).containsExactlyInAnyOrder("field", "kind", "value", "action",
                "replaces");
        assertThat(names(change.at("/properties/kind/enum"))).containsExactly("SCOPE", "ID", "VALUE");
        assertThat(names(change.at("/properties/action/enum"))).containsExactly("SET", "CLEAR");
        assertThat(names(change.at("/properties/replaces/type"))).containsExactly("string", "null");
        assertThat(names(schema("ConditionValueVO").get("required"))).containsExactlyInAnyOrder("field", "values");
        JsonNode documentMetadata = schema("DocumentMetadataVO");
        assertThat(names(documentMetadata.get("required"))).containsExactlyInAnyOrder("docType", "effectiveFrom",
                "effectiveTo", "apiVersions", "errorCodes");
        assertThat(names(documentMetadata.at("/properties/docType/type"))).containsExactly("string", "null");
        // The benchmark import (ADR 077): every field present; only what a running or failed import lacks is null.
        JsonNode benchmarkImport = schema("BenchmarkImportVO");
        assertThat(names(benchmarkImport.get("required"))).containsExactlyInAnyOrder("id", "releaseId", "datasetId",
                "status", "reason", "report", "startedAt", "finishedAt");
        assertThat(names(benchmarkImport.at("/properties/status/enum"))).containsExactly("RUNNING", "COMPLETED", "FAILED");
        assertThat(names(benchmarkImport.at("/properties/releaseId/type"))).containsExactly("string");
        assertThat(names(benchmarkImport.at("/properties/datasetId/type"))).containsExactly("string", "null");
        assertThat(names(benchmarkImport.at("/properties/reason/type"))).containsExactly("string", "null");
        assertThat(names(benchmarkImport.at("/properties/finishedAt/type"))).containsExactly("string", "null");
        assertThat(benchmarkImport.at("/properties/report/oneOf/0/$ref").asText())
                .isEqualTo("#/components/schemas/BenchmarkImportReportVO");
        assertThat(names(schema("BenchmarkImportReportVO").get("required"))).containsExactlyInAnyOrder("knowledgeBases",
                "documents", "cases", "alignedCases", "partialCases", "unaligned", "records");
        assertThat(names(schema("BenchmarkImportReportVO").at("/properties/records/type"))).containsExactly("object", "null");
        assertThat(schema("BenchmarkImportReportVO").at("/properties/records/additionalProperties/type").asText())
                .isEqualTo("integer");
        JsonNode unaligned = schema("UnalignedEvidenceVO");
        assertThat(names(unaligned.get("required"))).containsExactlyInAnyOrder("caseId", "evidenceId", "reason");
        assertThat(names(unaligned.at("/properties/reason/enum"))).containsExactly("NOT_IN_CHUNK_INDEX",
                "DOCUMENT_NOT_IMPORTED", "NO_CHUNK_WITH_HEADING", "SEVERAL_CHUNKS_WITH_HEADING");

        // Evaluation runs (ADR 079): every field present; only what a run lacks before reading it, a hand-made
        // dataset's release, and a finished run's fields can be null. "kValues", as the request names it.
        JsonNode run = schema("EvalRunVO");
        assertThat(names(run.get("required"))).containsExactlyInAnyOrder("id", "datasetId", "releaseId",
                "manifestSha256", "kind", "agent", "repeats", "strategies", "strategySettings", "kValues", "filters",
                "embeddingIdentity", "knowledgeBases", "status", "reason", "casesTotal", "casesDone", "startedAt", "finishedAt");
        assertThat(names(run.at("/properties/status/enum"))).containsExactly("RUNNING", "COMPLETED", "FAILED", "STOPPED");
        // An Agentic run's agent (ADR 097): null for a retrieval run, complete when given.
        assertThat(names(run.at("/properties/kind/enum"))).containsExactly("RETRIEVAL", "AGENT");
        assertThat(run.at("/properties/agent/oneOf/0/$ref").asText()).isEqualTo("#/components/schemas/EvalRunAgentVO");
        assertThat(names(schema("EvalRunAgentVO").get("required"))).containsExactlyInAnyOrder("id", "name", "ragMode",
                "model", "toolPacks", "maxModelCalls", "maxToolCalls");
        // A fixed pipeline has no limits on model and tool calls (ADR 100).
        assertThat(names(schema("EvalRunAgentVO").at("/properties/maxModelCalls/type"))).containsExactly("integer",
                "null");
        assertThat(names(schema("ChatSessionVO").at("/properties/evalRunId/type"))).containsExactly("string", "null");
        assertThat(names(run.at("/properties/kValues/type"))).containsExactly("array");
        assertThat(names(run.at("/properties/reason/type"))).containsExactly("string", "null");
        assertThat(names(run.at("/properties/strategySettings/type"))).containsExactly("object", "null");
        assertThat(names(run.at("/properties/strategySettings/additionalProperties/additionalProperties/type")))
                .containsExactly("integer");
        assertThat(names(run.at("/properties/knowledgeBases/type"))).containsExactly("array", "null");
        assertThat(run.at("/properties/embeddingIdentity/oneOf/0/$ref").asText())
                .isEqualTo("#/components/schemas/EmbeddingIdentity");
        assertThat(names(schema("EvalRunFiltersVO").at("/properties/splits/type"))).containsExactly("array", "null");
        assertThat(names(schema("KbChunkCountVO").get("required"))).containsExactlyInAnyOrder("kbId", "kbName", "chunks");
        // The report: metrics by name, so a new metric needs no schema change.
        assertThat(names(schema("EvalRunReportVO").get("required"))).containsExactlyInAnyOrder("runId", "status",
                "strategies", "agentic");
        // An Agentic run's figures (ADR 097): null for a retrieval run; a mean is null without a value to average.
        assertThat(schema("EvalRunReportVO").at("/properties/agentic/oneOf/0/$ref").asText())
                .isEqualTo("#/components/schemas/AgenticReportVO");
        assertThat(names(schema("AgenticFiguresVO").get("required"))).containsExactlyInAnyOrder("cases", "failed",
                "outcomes", "modelCalls", "toolCalls", "maxPromptTokens", "totalTokens", "toolResultChars", "sections",
                "records", "sd");
        // The spread over an agent run's repeats (ADR 100): null for a retrieval run or one repeat.
        assertThat(names(schema("MeansVO").get("required"))).containsExactlyInAnyOrder("measured", "notMeasured",
                "metrics", "sd");
        assertThat(names(schema("MeansVO").at("/properties/sd/type"))).containsExactly("object", "null");
        assertThat(names(schema("AgenticFiguresVO").at("/properties/totalTokens/type"))).containsExactly("number", "null");
        assertThat(names(schema("SetMeansVO").at("/properties/recall/type"))).containsExactly("number", "null");
        assertThat(names(schema("OutcomeCountVO").at("/properties/outcome/enum"))).containsExactly("ANSWERED",
                "TERMINATED", "ASKED_USER", "MAX_STEPS", "MODEL_CALLS", "FAILED");
        assertThat(names(schema("MeansVO").at("/properties/metrics/type"))).containsExactly("object", "null");
        assertThat(names(schema("MeansVO").at("/properties/metrics/additionalProperties/type")))
                .containsExactly("number");
        assertThat(names(schema("KReportVO").get("required"))).containsExactlyInAnyOrder("k", "overall",
                "byQuestionType");
        assertThat(names(schema("QuestionTypeMeansVO").at("/properties/questionType/enum"))).contains("MULTI_HOP");

        // Datasets and cases: only an imported dataset's release, a case's answer-level text, and the evidence's
        // chunk or reason can be null; a chunk no longer stored keeps its id with null names.
        JsonNode dataset = schema("EvalDatasetVO");
        assertThat(names(dataset.get("required"))).containsExactlyInAnyOrder("id", "name", "source", "releaseId",
                "manifestSha256", "createdAt", "knowledgeBases", "cases", "alignedCases", "partialCases");
        assertThat(names(dataset.at("/properties/source/enum"))).containsExactly("BENCHMARK", "MANUAL");
        assertThat(names(dataset.at("/properties/releaseId/type"))).containsExactly("string", "null");
        assertThat(names(schema("EvalCaseSummaryVO").get("required"))).containsExactlyInAnyOrder("id", "externalId",
                "question", "questionType", "difficulty", "split", "source", "alignmentStatus", "documentEvidence",
                "alignedEvidence");
        assertThat(names(schema("EvalCaseSummaryVO").at("/properties/alignmentStatus/enum")))
                .containsExactly("ALIGNED", "PARTIAL");
        JsonNode evalCase = schema("EvalCaseVO");
        assertThat(names(evalCase.at("/properties/asOf/type"))).containsExactly("string", "null");
        assertThat(names(evalCase.at("/properties/question/type"))).containsExactly("string");
        JsonNode evidence = schema("EvidenceVO");
        assertThat(evidence.at("/properties/chunk/oneOf/0/$ref").asText()).isEqualTo("#/components/schemas/ChunkRefVO");
        assertThat(names(evidence.at("/properties/reason/type"))).containsExactly("string", "null");
        JsonNode chunkRef = schema("ChunkRefVO");
        assertThat(names(chunkRef.get("required"))).containsExactlyInAnyOrder("chunkId", "title", "documentName",
                "kbName");
        assertThat(names(chunkRef.at("/properties/chunkId/type"))).containsExactly("string");
        assertThat(names(chunkRef.at("/properties/title/type"))).containsExactly("string", "null");

        // Per-case results (ADR 080): metrics by name, null when the case was not measured; a relevant section's
        // rank is null when it is not in the top k.
        JsonNode caseResult = schema("CaseResultVO");
        assertThat(names(caseResult.get("required"))).containsExactlyInAnyOrder("caseId", "repeat", "externalId",
                "question", "questionType", "difficulty", "split", "measured", "metrics", "relevant", "ranked",
                "agentic");
        assertThat(caseResult.at("/properties/agentic/oneOf/0/$ref").asText())
                .isEqualTo("#/components/schemas/AgenticCaseVO");
        JsonNode agenticCase = schema("AgenticCaseVO");
        assertThat(names(agenticCase.get("required"))).containsExactlyInAnyOrder("outcome", "reason", "modelCalls",
                "toolCalls", "maxPromptTokens", "totalTokens", "toolResultChars", "sections", "records",
                "returnedRecords", "expectedRecords", "sessionId", "turns");
        assertThat(agenticCase.at("/properties/records/oneOf/0/$ref").asText())
                .isEqualTo("#/components/schemas/SetScores");
        assertThat(names(agenticCase.at("/properties/sessionId/type"))).containsExactly("string", "null");
        assertThat(names(caseResult.at("/properties/metrics/type"))).containsExactly("object", "null");
        assertThat(names(schema("RelevantSectionVO").at("/properties/rank/type"))).containsExactly("integer", "null");
        assertThat(names(schema("RankedSectionVO").get("required"))).containsExactlyInAnyOrder("rank", "chunk",
                "relevant");
        assertThat(names(schema("EvalCaseResultsVO").get("required"))).containsExactlyInAnyOrder("runId", "strategy",
                "k", "missesOnly", "cases");

        JsonNode provenance = schema("ProvenanceVO");
        assertThat(names(provenance.get("required"))).containsExactlyInAnyOrder("denseRank", "keywordRank",
                "fusedScore", "rerankScore");
        assertThat(names(provenance.at("/properties/denseRank/type"))).containsExactly("integer", "null");
        assertThat(names(schema("MetadataFilterVO").at("/properties/effectiveAt/type"))).containsExactly("string", "null");
    }

    @Test
    void requestSchemasKeepTheirValidationRules() {
        assertThat(names(schema("CreateAgentRequest").get("required"))).containsExactlyInAnyOrder("name", "model");
        assertThat(schema("CreateAgentRequest").at("/properties/chatOptions/$ref").asText())
                .isEqualTo("#/components/schemas/ChatOptionsInput");
        assertThat(schema("ChatOptionsInput").has("required")).isFalse();
        assertThat(names(schema("CreateAgentRequest").at("/properties/model/enum"))).containsExactly("deepseek-chat", "gemini-3.8-flash", "qwen3.8-flash");
        // An update sends only the fields it changes, so none is required; mixed swagger versions once made
        // UpdateAgentRequest.model required and gave every model property an empty default.
        assertThat(schema("UpdateAgentRequest").has("required")).isFalse();
        for (String agentSchema : List.of("AgentVO", "CreateAgentRequest", "UpdateAgentRequest")) {
            assertThat(schema(agentSchema).at("/properties/model").has("default")).as(agentSchema).isFalse();
        }
        assertThat(schema("UpdateChatSessionRequest").get("properties").has("agentId")).isFalse();
        assertThat(schema("CreateDocumentRequest").get("properties").has("metadata")).isFalse();
        assertThat(schema("CreateAgentRequest").at("/properties/name/maxLength").asInt()).isEqualTo(200);
        assertThat(schema("CreateAgentRequest").at("/properties/allowedKbs/maxItems").asInt()).isEqualTo(50);
        assertThat(schema("CreateChatMessageRequest").at("/properties/content/maxLength").asInt()).isEqualTo(20_000);
        JsonNode startRun = schema("StartEvalRunRequest");
        assertThat(names(startRun.get("required"))).containsExactly("datasetId");
        assertThat(startRun.at("/properties/agentId/format").asText()).isEqualTo("uuid");
        assertThat(startRun.at("/properties/kValues/minItems").asInt()).isEqualTo(1);
        assertThat(startRun.at("/properties/kValues/items/maximum").asInt()).isEqualTo(20);
        assertThat(names(startRun.at("/properties/splits/items/enum"))).containsExactly("DEV", "TEST");
    }

    private JsonNode schema(String name) {
        JsonNode schema = document.at("/components/schemas/" + name);
        assertThat(schema.isMissingNode()).as("schema %s", name).isFalse();
        return schema;
    }

    /** Field names of an object node, or the text values of an array node. */
    private static List<String> names(JsonNode node) {
        List<String> names = new ArrayList<>();
        if (node == null || node.isMissingNode()) {
            return names;
        }
        if (node.isArray()) {
            node.forEach(element -> names.add(element.asText()));
        } else if (node.isObject()) {
            node.fieldNames().forEachRemaining(names::add);
        } else {
            names.add(node.asText());
        }
        return names;
    }

}
