package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceArtifact;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceLink;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceLinkRepository;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class RagAgentOpsRuntimeRecorder {

    private final RunInspectorRuntimePersistenceService runtimePersistenceService;
    private final AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;
    private final AgentOpsEvidenceLinkRepository evidenceLinkRepository;
    private final AgentOpsJsonService jsonService;
    private final ClaimGroundingEvaluationService groundingEvaluationService;

    public Mono<Void> recordCompletedRun(RagRuntimeCommand command) {
        if (command == null || command.runId() == null || command.answer() == null) {
            return Mono.empty();
        }
        OffsetDateTime completedAt = command.completedAt() == null ? OffsetDateTime.now(ZoneOffset.UTC) : command.completedAt();
        ClaimGroundingEvaluationService.ClaimGroundingResult groundingResult = groundingEvaluationService.evaluate(
                command.answer(),
                safeCitations(command.answer().sourceCitations()),
                preferredGroundingDocuments(command)
        );
        List<RunInspectorRuntimePersistenceService.TraceEventCommand> traceEvents = traceEvents(command, completedAt);
        List<RunInspectorRuntimePersistenceService.SignalValueCommand> signals = signalValues(command, completedAt, groundingResult.summary());
        return runtimePersistenceService.recordRuntime(signals, traceEvents)
                .thenMany(Flux.fromIterable(safeCitations(command.answer().sourceCitations()))
                        .index()
                        .concatMap(tuple -> persistCitation(command, tuple.getT1().intValue() + 1, tuple.getT2(), completedAt)))
                .thenMany(Flux.fromIterable(groundingResult.decisions())
                        .concatMap(decision -> persistClaim(command, decision, completedAt)))
                .then()
                .doOnError(error -> log.warn(
                        "Не удалось сохранить выполнение RAG в AgentOps для запуска {}: {}",
                        command.runId(),
                        error.getMessage(),
                        error
                ));
    }

    private List<RunInspectorRuntimePersistenceService.TraceEventCommand> traceEvents(RagRuntimeCommand command, OffsetDateTime completedAt) {
        OffsetDateTime startedAt = command.startedAt();
        Long durationMs = command.durationMs() == null ? command.answer().durationMs() : command.durationMs();
        OffsetDateTime generationStarted = durationMs == null ? null : completedAt.minusNanos(durationMs * 1_000_000);
        OffsetDateTime runStarted = startedAt == null ? generationStarted : startedAt;
        List<Document> retrievedDocuments = safeDocuments(command.retrievedDocuments());
        List<Document> rerankedDocuments = safeDocuments(command.rerankedDocuments());
        List<SourceCitation> citations = safeCitations(command.answer().sourceCitations());

        Map<String, Object> retrievalPayload = new LinkedHashMap<>();
        retrievalPayload.put("query", command.query());
        retrievalPayload.put("retrievedDocumentCount", retrievedDocuments.size());
        retrievalPayload.put("source", "rag_pipeline");

        Map<String, Object> rerankPayload = new LinkedHashMap<>();
        rerankPayload.put("query", command.query());
        rerankPayload.put("retrievedDocumentCount", retrievedDocuments.size());
        rerankPayload.put("rerankedDocumentCount", rerankedDocuments.size());
        rerankPayload.put("source", "rag_pipeline");

        Map<String, Object> generationPayload = new LinkedHashMap<>();
        generationPayload.put("query", command.query());
        generationPayload.put("answer", command.answer().answer());
        generationPayload.put("citationCount", citations.size());
        generationPayload.put("retrievedDocumentCount", retrievedDocuments.size());
        generationPayload.put("rerankedDocumentCount", rerankedDocuments.size());
        generationPayload.put("finalPromptPreview", preview(command.finalPrompt(), 1200));

        return List.of(
                RunInspectorRuntimePersistenceService.TraceEventCommand.builder()
                        .runId(command.runId())
                        .scorecardId(command.scorecardId())
                        .scenarioId(command.scenarioId())
                        .modelVersionId(command.modelVersionId())
                        .eventType("rag_retrieval")
                        .name("RAG-ретривал")
                        .status("success")
                        .startedAt(runStarted)
                        .completedAt(runStarted)
                        .offsetMs(0L)
                        .agentName(command.agentName())
                        .modelName(firstNonBlank(command.answer().modelName(), command.modelName()))
                        .toolName("retriever")
                        .payload(retrievalPayload)
                        .build(),
                RunInspectorRuntimePersistenceService.TraceEventCommand.builder()
                        .runId(command.runId())
                        .scorecardId(command.scorecardId())
                        .scenarioId(command.scenarioId())
                        .modelVersionId(command.modelVersionId())
                        .eventType("rag_reranking")
                        .name("RAG-реранжирование")
                        .status("success")
                        .startedAt(runStarted)
                        .completedAt(runStarted)
                        .offsetMs(1L)
                        .agentName(command.agentName())
                        .modelName(firstNonBlank(command.answer().modelName(), command.modelName()))
                        .toolName("reranker")
                        .payload(rerankPayload)
                        .build(),
                RunInspectorRuntimePersistenceService.TraceEventCommand.builder()
                        .runId(command.runId())
                        .scorecardId(command.scorecardId())
                        .scenarioId(command.scenarioId())
                        .modelVersionId(command.modelVersionId())
                        .eventType("rag_generation")
                        .name("Генерация RAG-ответа")
                        .status("success")
                        .startedAt(runStarted)
                        .completedAt(completedAt)
                        .offsetMs(2L)
                        .durationMs(durationMs)
                        .agentName(command.agentName())
                        .modelName(firstNonBlank(command.answer().modelName(), command.modelName()))
                        .inputTokens(null)
                        .outputTokens(command.answer().totalTokens())
                        .payload(generationPayload)
                        .build()
        );
    }

    private List<RunInspectorRuntimePersistenceService.SignalValueCommand> signalValues(
            RagRuntimeCommand command,
            OffsetDateTime observedAt,
            ClaimGroundingEvaluationService.ClaimGroundingSummary groundingSummary
    ) {
        RagAnswer answer = command.answer();
        List<Document> retrieved = safeDocuments(command.retrievedDocuments());
        List<Document> reranked = safeDocuments(command.rerankedDocuments());
        int citationCount = safeCitations(answer.sourceCitations()).size();
        int claimCount = groundingSummary == null || groundingSummary.claimCount() <= 0
                ? estimateClaimCount(answer.answer())
                : groundingSummary.claimCount();
        long retrievedContextTokens = estimateTokens(retrieved.stream()
                .map(Document::getText)
                .filter(text -> text != null && !text.isBlank())
                .reduce("", (left, right) -> left + "\n" + right));
        long answerTokens = estimateTokens(answer.answer());

        List<RunInspectorRuntimePersistenceService.SignalValueCommand> signals = new java.util.ArrayList<>(List.of(
                signal(command, "retrieved_document_count", retrieved.size(), BigDecimal.valueOf(retrieved.size()), "count", "retrieval", List.of("retrieval_precision_at_k"), observedAt),
                signal(command, "reranked_document_count", reranked.size(), BigDecimal.valueOf(reranked.size()), "count", "reranking", List.of("reranking_quality_ndcg_at_k"), observedAt),
                signal(command, "citation_count", citationCount, BigDecimal.valueOf(citationCount), "count", "rag_answer", List.of("citation_coverage"), observedAt),
                signal(command, "answer_claim_count", claimCount, BigDecimal.valueOf(claimCount), "count", "rag_answer", List.of("groundedness", "citation_coverage", "unsupported_claim_rate"), observedAt),
                signal(command, "retrieved_context_token_count", retrievedContextTokens, BigDecimal.valueOf(retrievedContextTokens), "tokens", "rag_context", List.of("context_utilization"), observedAt),
                signal(command, "used_context_token_count", answerTokens, BigDecimal.valueOf(answerTokens), "tokens", "rag_answer", List.of("context_utilization"), observedAt),
                signal(command, "answer_latency_ms", answer.durationMs(), number(answer.durationMs()), "ms", "rag_generation", List.of("answer_latency_p95_ms"), observedAt),
                signal(command, "total_tokens", answer.totalTokens(), number(answer.totalTokens()), "tokens", "llm_telemetry", List.of("token_cost"), observedAt)
        ));
        if (groundingSummary != null) {
            signals.add(signal(command, "supported_claim_count", groundingSummary.supportedClaimCount(), BigDecimal.valueOf(groundingSummary.supportedClaimCount()), "count", "claim_grounding", List.of("groundedness"), observedAt));
            signals.add(signal(command, "partial_claim_count", groundingSummary.partialClaimCount(), BigDecimal.valueOf(groundingSummary.partialClaimCount()), "count", "claim_grounding", List.of("groundedness"), observedAt));
            signals.add(signal(command, "unsupported_claim_count", groundingSummary.unsupportedClaimCount(), BigDecimal.valueOf(groundingSummary.unsupportedClaimCount()), "count", "claim_grounding", List.of("unsupported_claim_rate"), observedAt));
            signals.add(signal(command, "contradicted_claim_count", groundingSummary.contradictedClaimCount(), BigDecimal.valueOf(groundingSummary.contradictedClaimCount()), "count", "claim_grounding", List.of("cross_source_consistency"), observedAt));
            signals.add(signal(command, "claim_grounding_score", groundingSummary.groundingAccuracy(), groundingSummary.groundingAccuracy(), "percent", "claim_grounding", List.of("groundedness"), observedAt));
            signals.add(signal(command, "claim_citation_coverage", groundingSummary.citationCoverage(), groundingSummary.citationCoverage(), "percent", "claim_grounding", List.of("citation_coverage"), observedAt));
            signals.add(signal(command, "claim_unsupported_rate", groundingSummary.unsupportedClaimRate(), groundingSummary.unsupportedClaimRate(), "percent", "claim_grounding", List.of("unsupported_claim_rate"), observedAt));
            signals.add(signal(command, "claim_cross_source_consistency", groundingSummary.crossSourceConsistency(), groundingSummary.crossSourceConsistency(), "percent", "claim_grounding", List.of("cross_source_consistency"), observedAt));
        }
        return signals;
    }

    private RunInspectorRuntimePersistenceService.SignalValueCommand signal(
            RagRuntimeCommand command,
            String code,
            Object value,
            BigDecimal numericValue,
            String unit,
            String source,
            List<String> metricCodes,
            OffsetDateTime observedAt
    ) {
        return RunInspectorRuntimePersistenceService.SignalValueCommand.builder()
                .runId(command.runId())
                .scorecardId(command.scorecardId())
                .signalCode(code)
                .signalType("raw")
                .value(value)
                .numericValue(numericValue)
                .unit(unit)
                .source(source)
                .qualityStatus(numericValue == null ? "unknown" : "high")
                .usedMetricCodes(metricCodes)
                .provenance(Map.of("recorder", "rag_agentops_runtime_recorder"))
                .observedAt(observedAt)
                .build();
    }

    private Mono<AgentOpsEvidenceLink> persistCitation(
            RagRuntimeCommand command,
            int rank,
            SourceCitation citation,
            OffsetDateTime observedAt
    ) {
        Map<String, Object> metadata = new LinkedHashMap<>(safeMap(citation.metadata()));
        metadata.put("rank", rank);
        metadata.put("chunkId", citation.chunkId());
        metadata.put("similarityScore", citation.similarityScore());
        metadata.put("snippet", citation.textSnippet());
        metadata.put("sourceName", citation.sourceName());
        metadata.put("recorder", "rag_agentops_runtime_recorder");

        AgentOpsEvidenceArtifact artifact = AgentOpsEvidenceArtifact.builder()
                .runId(command.runId())
                .artifactType("rag_source")
                .name(firstNonBlank(citation.sourceName(), "Источник RAG " + rank))
                .uri(citation.chunkId())
                .contentHash(Integer.toHexString(metadata.toString().hashCode()))
                .metadata(jsonService.toJson(metadata))
                .createdAt(observedAt)
                .build();

        return evidenceArtifactRepository.save(artifact)
                .flatMap(saved -> evidenceLinkRepository.save(AgentOpsEvidenceLink.builder()
                        .runId(command.runId())
                        .scorecardId(command.scorecardId())
                        .evidenceArtifactId(saved.getId())
                        .metricCode("citation_coverage")
                        .signalCode("citation_count")
                        .objectType("rag_answer")
                        .objectRef(command.runId() + "#citation-" + rank)
                        .relationType("supports")
                        .relationStatus("supports")
                        .coveragePercent(BigDecimal.valueOf(100).setScale(2, RoundingMode.HALF_UP))
                        .required(true)
                        .verified(true)
                        .metadata(jsonService.toJson(metadata))
                        .createdAt(observedAt)
                        .updatedAt(observedAt)
                        .build()));
    }

    private Mono<AgentOpsEvidenceLink> persistClaim(
            RagRuntimeCommand command,
            ClaimGroundingEvaluationService.ClaimGroundingDecision decision,
            OffsetDateTime observedAt
    ) {
        ClaimGroundingEvaluationService.GroundingSource source = decision.primarySource();
        Map<String, Object> metadata = new LinkedHashMap<>(source == null ? Map.of() : safeMap(source.metadata()));
        metadata.putAll(decision.metadata() == null ? Map.of() : decision.metadata());
        metadata.put("claimIndex", decision.claimIndex());
        metadata.put("claimText", decision.claimText());
        metadata.put("answerFragment", decision.claimText());
        metadata.put("matchedSnippet", decision.matchedSnippet());
        metadata.put("confidencePercent", decision.confidencePercent());
        metadata.put("hallucinationRiskPercent", decision.hallucinationRiskPercent());
        metadata.put("supportStrength", decision.supportStrength());
        metadata.put("conflictRisk", decision.conflictRisk());
        metadata.put("unsupportedReason", decision.unsupportedReason());
        metadata.put("recorder", "rag_agentops_runtime_recorder");

        AgentOpsEvidenceLink.AgentOpsEvidenceLinkBuilder linkBuilder = AgentOpsEvidenceLink.builder()
                .runId(command.runId())
                .scorecardId(command.scorecardId())
                .metricCode(metricCode(decision.relationStatus()))
                .signalCode("claim_grounding_score")
                .objectType("claim")
                .objectRef(command.runId() + "#claim-" + decision.claimIndex())
                .relationType(relationType(decision.relationStatus()))
                .relationStatus(relationType(decision.relationStatus()))
                .coveragePercent(decision.coveragePercent())
                .required(true)
                .verified(!"unsupported".equals(decision.relationStatus()))
                .metadata(jsonService.toJson(metadata))
                .createdAt(observedAt)
                .updatedAt(observedAt);

        if (source == null) {
            return evidenceLinkRepository.save(linkBuilder.build());
        }

        AgentOpsEvidenceArtifact artifact = AgentOpsEvidenceArtifact.builder()
                .runId(command.runId())
                .artifactType("claim_source")
                .name(firstNonBlank(source.sourceName(), "Источник утверждения " + decision.claimIndex()))
                .uri(source.chunkId())
                .contentHash(Integer.toHexString(metadata.toString().hashCode()))
                .metadata(jsonService.toJson(metadata))
                .createdAt(observedAt)
                .build();

        return evidenceArtifactRepository.save(artifact)
                .flatMap(saved -> evidenceLinkRepository.save(linkBuilder
                        .evidenceArtifactId(saved.getId())
                        .build()));
    }

    private List<SourceCitation> safeCitations(List<SourceCitation> citations) {
        return citations == null ? List.of() : citations;
    }

    private List<Document> safeDocuments(List<Document> documents) {
        return documents == null ? List.of() : documents;
    }

    private List<Document> preferredGroundingDocuments(RagRuntimeCommand command) {
        List<Document> reranked = safeDocuments(command.rerankedDocuments());
        return reranked.isEmpty() ? safeDocuments(command.retrievedDocuments()) : reranked;
    }

    private Map<String, Object> safeMap(Map<String, Object> source) {
        return source == null ? Map.of() : source;
    }

    private BigDecimal number(Number value) {
        return value == null ? null : BigDecimal.valueOf(value.doubleValue());
    }

    private int estimateClaimCount(String answer) {
        if (answer == null || answer.isBlank()) {
            return 0;
        }
        String[] parts = answer.split("[.!?\\n]+");
        int count = 0;
        for (String part : parts) {
            if (part.trim().length() > 20) {
                count++;
            }
        }
        return Math.max(1, count);
    }

    private long estimateTokens(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        return Math.max(1, Math.round(text.trim().length() / 4.0));
    }

    private String preview(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength) + "...";
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private String relationType(String status) {
        return switch (status) {
            case "partial" -> "partial";
            case "contradicted" -> "contradicts";
            case "unsupported" -> "missing";
            default -> "supports";
        };
    }

    private String metricCode(String status) {
        return switch (status) {
            case "contradicted" -> "cross_source_consistency";
            case "unsupported" -> "unsupported_claim_rate";
            default -> "groundedness";
        };
    }

    @Builder
    public record RagRuntimeCommand(
            UUID runId,
            UUID scorecardId,
            UUID scenarioId,
            UUID modelVersionId,
            String agentName,
            String modelName,
            String environment,
            String query,
            RagAnswer answer,
            List<Document> retrievedDocuments,
            List<Document> rerankedDocuments,
            String finalPrompt,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            Long durationMs
    ) {
    }
}
