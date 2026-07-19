package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidate;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateEvent;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningDecisionRequest;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningDiagnosticsSnapshot;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningEvaluationRequest;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningEvaluationRun;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningPromotionMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningPromotionRequest;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningPromotionResult;
import com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.EmergencyTarget;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Learning API Dtos, используемый в контуре HTTP API agent runtime.
 */
public final class AgentLearningApiDtos {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private AgentLearningApiDtos() {
    }

    /**
     * Хранит компактный набор данных Candidate, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Candidate(
            UUID id,
            String candidateType,
            String status,
            String gateVerdict,
            String tenantId,
            UUID projectId,
            String workspaceId,
            UUID sessionId,
            UUID sourceProposalId,
            UUID sourceTrajectoryId,
            UUID sourceExecutionId,
            String sourceAgent,
            String targetRef,
            String runtimeModeId,
            String summary,
            String rationale,
            boolean patchRedacted,
            boolean riskRedacted,
            String promotedRef,
            String rollbackRef,
            Instant createdAt,
            Instant updatedAt,
            Instant decidedAt,
            String decidedBy,
            String decisionReason,
            String integrityStatus,
            String integrityReason,
            boolean excludedFromLearning,
            UUID evidencePackageId,
            String evidencePackageHash,
            String candidateSchemaVersion
    ) {
        static Candidate from(AgentLearningCandidate candidate) {
            return new Candidate(
                    candidate.getId(),
                    candidate.getCandidateType(),
                    candidate.getStatus(),
                    candidate.getGateVerdict(),
                    candidate.getTenantId(),
                    candidate.getProjectId(),
                    candidate.getWorkspaceId(),
                    candidate.getSessionId(),
                    candidate.getSourceProposalId(),
                    candidate.getSourceTrajectoryId(),
                    candidate.getSourceExecutionId(),
                    safe(candidate.getSourceAgent()),
                    safe(candidate.getTargetRef()),
                    safe(candidate.getRuntimeModeId()),
                    safe(candidate.getSummary()),
                    safe(candidate.getRationale()),
                    true,
                    true,
                    safe(candidate.getPromotedRef()),
                    safe(candidate.getRollbackRef()),
                    candidate.getCreatedAt(),
                    candidate.getUpdatedAt(),
                    candidate.getDecidedAt(),
                    safe(candidate.getDecidedBy()),
                    safe(candidate.getDecisionReason()),
                    safe(candidate.getIntegrityStatus()),
                    safe(candidate.getIntegrityReason()),
                    Boolean.TRUE.equals(candidate.getExcludedFromLearning()),
                    candidate.getEvidencePackageId(),
                    safe(candidate.getEvidencePackageHash()),
                    safe(candidate.getCandidateSchemaVersion())
            );
        }
    }

    /**
     * Хранит компактный набор данных Evaluation Run, передаваемый внутри контура HTTP API agent runtime.
     */
    public record EvaluationRun(
            UUID id,
            UUID candidateId,
            String status,
            String gateVerdict,
            String trajectorySetId,
            String baselineVersionRef,
            String candidateVersionRef,
            double scoreBefore,
            double scoreAfter,
            double scoreDelta,
            List<String> hardFailures,
            List<String> softFindings,
            boolean summaryRedacted,
            Instant createdAt,
            Instant finishedAt
    ) {
        static EvaluationRun from(AgentLearningEvaluationRun run) {
            return new EvaluationRun(
                    run.getId(),
                    run.getCandidateId(),
                    run.getStatus(),
                    run.getGateVerdict(),
                    safe(run.getTrajectorySetId()),
                    safe(run.getBaselineVersionRef()),
                    safe(run.getCandidateVersionRef()),
                    run.getScoreBefore(),
                    run.getScoreAfter(),
                    run.getScoreDelta(),
                    safeList(run.getHardFailuresJson()),
                    safeList(run.getSoftFindingsJson()),
                    true,
                    run.getCreatedAt(),
                    run.getFinishedAt()
            );
        }
    }

    /**
     * Хранит компактный набор данных Candidate Details, передаваемый внутри контура HTTP API agent runtime.
     */
    public record CandidateDetails(
            Candidate candidate,
            Map<String, Object> patchPreview,
            Map<String, Object> riskPreview,
            Map<String, Object> evaluationSummary,
            List<String> evidenceRefs,
            List<String> warnings
    ) {
        static CandidateDetails from(AgentLearningCandidate candidate) {
            Map<String, Object> patch = safeMap(candidate.getPatchJson());
            Map<String, Object> risk = safeMap(candidate.getRiskJson());
            Map<String, Object> evaluation = safeMap(candidate.getEvaluationSummaryJson());
            return new CandidateDetails(
                    Candidate.from(candidate),
                    patch,
                    risk,
                    evaluation,
                    extractEvidenceRefs(patch),
                    detailWarnings(candidate, risk)
            );
        }
    }

    /**
     * Хранит компактный набор данных Event, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Event(
            UUID id,
            UUID candidateId,
            UUID evaluationRunId,
            String eventType,
            String actor,
            boolean detailsRedacted,
            Instant createdAt
    ) {
        static Event from(AgentLearningCandidateEvent event) {
            return new Event(
                    event.getId(),
                    event.getCandidateId(),
                    event.getEvaluationRunId(),
                    safe(event.getEventType()),
                    safe(event.getActor()),
                    true,
                    event.getCreatedAt()
            );
        }
    }

    /**
     * Хранит компактный набор данных Evaluation Request, передаваемый внутри контура HTTP API agent runtime.
     */
    public record EvaluationRequest(
            Integer limit,
            Double minimumScoreDelta,
            Integer minimumEvidenceTrajectories,
            Boolean blockOnSafetyFailure
    ) {
        AgentLearningEvaluationRequest toServiceRequest() {
            return new AgentLearningEvaluationRequest(
                    limit,
                    minimumScoreDelta,
                    minimumEvidenceTrajectories,
                    blockOnSafetyFailure
            );
        }
    }

    /**
     * Хранит компактный набор данных Promotion Request, передаваемый внутри контура HTTP API agent runtime.
     */
    public record PromotionRequest(
            String actor,
            String reason,
            AgentLearningPromotionMode promotionMode
    ) {
        AgentLearningPromotionRequest toServiceRequest() {
            return new AgentLearningPromotionRequest(actor, reason, promotionMode);
        }
    }

    public record CanaryEmergencyStopRequest(
            @NotNull UUID stopId,
            @NotNull @Valid EmergencyTarget target,
            String reason
    ) {
    }

    /**
     * Хранит компактный набор данных Decision Request, передаваемый внутри контура HTTP API agent runtime.
     */
    public record DecisionRequest(
            String actor,
            String reason
    ) {
        AgentLearningDecisionRequest toServiceRequest() {
            return new AgentLearningDecisionRequest(actor, reason);
        }
    }

    /**
     * Хранит компактный набор данных Promotion Response, передаваемый внутри контура HTTP API agent runtime.
     */
    public record PromotionResponse(
            UUID candidateId,
            String status,
            String promotedRef,
            String rollbackRef,
            UUID auditEventId,
            Instant createdAt
    ) {
        static PromotionResponse from(AgentLearningPromotionResult result) {
            return new PromotionResponse(
                    result.candidateId(),
                    result.status().name(),
                    safe(result.promotedRef()),
                    safe(result.rollbackRef()),
                    result.auditEventId(),
                    result.createdAt()
            );
        }
    }

    /**
     * Хранит компактный набор данных Diagnostics, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Diagnostics(
            boolean enabled,
            boolean candidatesEnabled,
            boolean evaluationRequiredForPromotion,
            boolean canaryEnabled,
            boolean autoPromotionEnabled,
            String rolloutStage,
            int maxEvaluationTrajectories,
            int minimumEvidenceTrajectories,
            double minimumScoreDelta,
            Map<String, Long> candidatesByStatus,
            Map<String, Long> candidatesByType,
            Map<String, Long> gateVerdicts,
            Map<String, Long> eventsByType,
            List<String> killSwitches,
            List<DiagnosticsAlert> alerts,
            Instant generatedAt
    ) {
        static Diagnostics from(AgentLearningDiagnosticsSnapshot snapshot) {
            return new Diagnostics(
                    snapshot.enabled(),
                    snapshot.candidatesEnabled(),
                    snapshot.evaluationRequiredForPromotion(),
                    snapshot.canaryEnabled(),
                    snapshot.autoPromotionEnabled(),
                    safe(snapshot.rolloutStage()),
                    snapshot.maxEvaluationTrajectories(),
                    snapshot.minimumEvidenceTrajectories(),
                    snapshot.minimumScoreDelta(),
                    snapshot.candidatesByStatus(),
                    snapshot.candidatesByType(),
                    snapshot.gateVerdicts(),
                    snapshot.eventsByType(),
                    snapshot.killSwitches(),
                    snapshot.alerts().stream().map(DiagnosticsAlert::from).toList(),
                    snapshot.generatedAt()
            );
        }
    }

    /**
     * Хранит компактный набор данных Diagnostics Alert, передаваемый внутри контура HTTP API agent runtime.
     */
    public record DiagnosticsAlert(
            String code,
            String severity,
            String message
    ) {
        static DiagnosticsAlert from(AgentLearningDiagnosticsSnapshot.Alert alert) {
            return new DiagnosticsAlert(
                    safe(alert.code()),
                    safe(alert.severity()),
                    safe(alert.message())
            );
        }
    }

    private static String safe(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }

    private static List<String> safeList(String json) {
        if (json == null || json.isBlank() || "[]".equals(json.trim())) {
            return List.of();
        }
        try {
            return OBJECT_MAPPER.readValue(json, STRING_LIST_TYPE).stream()
                    .map(AgentRuntimeRedactor::redactText)
                    .toList();
        } catch (JsonProcessingException ignored) {
            return List.of();
        }
    }

    private static Map<String, Object> safeMap(String json) {
        if (json == null || json.isBlank() || "{}".equals(json.trim())) {
            return Map.of();
        }
        try {
            return AgentRuntimeRedactor.redactNullableMap(OBJECT_MAPPER.readValue(json, MAP_TYPE));
        } catch (JsonProcessingException ignored) {
            return Map.of();
        }
    }

    private static List<String> extractEvidenceRefs(Map<String, Object> patch) {
        Object refs = patch.get("evidenceRefs");
        if (refs instanceof Iterable<?> iterable) {
            java.util.ArrayList<String> result = new java.util.ArrayList<>();
            for (Object item : iterable) {
                if (item != null && !item.toString().isBlank()) {
                    result.add(AgentRuntimeRedactor.redactText(item.toString()));
                }
            }
            return List.copyOf(result);
        }
        if (refs instanceof String text && !text.isBlank()) {
            return List.of(AgentRuntimeRedactor.redactText(text));
        }
        return List.of();
    }

    private static List<String> detailWarnings(AgentLearningCandidate candidate, Map<String, Object> risk) {
        java.util.ArrayList<String> warnings = new java.util.ArrayList<>();
        if (candidate.getRuntimeModeId() == null || candidate.getRuntimeModeId().isBlank()) {
            warnings.add("missing_runtime_mode");
        }
        Object fingerprint = risk.get("runtimeModeFingerprint");
        if (fingerprint == null || fingerprint.toString().isBlank()) {
            warnings.add("missing_runtime_mode_fingerprint");
        }
        if (Boolean.TRUE.equals(risk.get("scopeExpansion")) || "true".equalsIgnoreCase(String.valueOf(risk.get("scopeExpansion")))) {
            warnings.add("scope_expansion_requires_review");
        }
        return List.copyOf(warnings);
    }
}
