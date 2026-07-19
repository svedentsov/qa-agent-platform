package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Stores evidence-backed learning candidates. It is intentionally additive to
 * runtime update proposals: creating a candidate never applies the change.
 */
@Service
@RequiredArgsConstructor
public class AgentLearningCandidateService {

    private final AgentLearningCandidateRepository repository;
    private final AgentLearningCandidateEventRepository eventRepository;
    private final R2dbcEntityTemplate entityTemplate;
    private final ObjectMapper objectMapper;
    private final AgentLearningProperties properties;
    private final AgentLearningMetrics metrics;

    public Mono<AgentLearningCandidate> create(AgentLearningCandidateRequest request) {
        if (!properties.isEnabled() || !properties.isCandidatesEnabled()) {
            return Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent learning candidates are disabled"));
        }
        AgentLearningCandidateRequest validated = validate(request);
        Instant now = Instant.now();
        AgentLearningCandidate candidate = new AgentLearningCandidate();
        candidate.setId(UUID.randomUUID());
        candidate.setCandidateType(validated.candidateType().name());
        candidate.setStatus(AgentLearningCandidateStatus.DRAFT.name());
        boolean missingRuntimeMode = trimToNull(validated.runtimeModeId()) == null;
        boolean immutableEvidence = validated.evidencePackageId() != null;
        candidate.setGateVerdict(!immutableEvidence
                ? AgentLearningGateVerdict.NOT_EVALUATED.name()
                : missingRuntimeMode ? AgentLearningGateVerdict.NEEDS_REVIEW.name() : null);
        candidate.setTenantId(trimToNull(validated.tenantId()));
        candidate.setProjectId(validated.projectId());
        candidate.setWorkspaceId(trimToNull(validated.workspaceId()));
        candidate.setSessionId(validated.sessionId());
        candidate.setSourceProposalId(validated.sourceProposalId());
        candidate.setSourceTrajectoryId(validated.sourceTrajectoryId());
        candidate.setSourceExecutionId(validated.sourceExecutionId());
        candidate.setSourceAgent(redactTrimToNull(validated.sourceAgent()));
        candidate.setTargetRef(trimToNull(validated.targetRef()));
        candidate.setRuntimeModeId(trimToNull(validated.runtimeModeId()));
        candidate.setSummary(AgentRuntimeRedactor.redactText(validated.summary()));
        candidate.setRationale(redactTrimToNull(validated.rationale()));
        candidate.setPatchJson(AgentLearningJson.toObjectJson(validated.patch(), objectMapper));
        candidate.setRiskJson(AgentLearningJson.toObjectJson(validated.risk(), objectMapper));
        candidate.setEvaluationSummaryJson("{}");
        candidate.setEvidencePackageId(validated.evidencePackageId());
        candidate.setEvidencePackageHash(trimToNull(validated.evidencePackageHash()));
        candidate.setEvidenceItemIdsJson(toJson(validated.evidenceItemIds()));
        candidate.setCandidateSchemaVersion("learning-candidate-v2");
        candidate.setIntegrityStatus(immutableEvidence
                ? "VERIFIED_IMMUTABLE_EVIDENCE"
                : "EVIDENCE_PACKAGE_MISSING");
        candidate.setIntegrityReason(immutableEvidence ? null : "IMMUTABLE_EVIDENCE_PACKAGE_REQUIRED");
        candidate.setExcludedFromLearning(!immutableEvidence);
        candidate.setCreatedAt(now);
        candidate.setUpdatedAt(now);
        return entityTemplate.insert(AgentLearningCandidate.class).using(candidate)
                .flatMap(saved -> audit(saved.getId(), null, "candidate_created", "agent-learning", creationAuditDetails(saved, missingRuntimeMode))
                        .thenReturn(saved))
                .doOnNext(saved -> metrics.candidateCreated(validated.candidateType(), AgentLearningCandidateStatus.DRAFT));
    }

    public Mono<AgentLearningCandidate> createFromProposal(AgentLearningCandidateRequest request) {
        if (request == null
                || request.sourceProposalId() == null
                || !properties.isEnabled()
                || !properties.isCandidatesEnabled()) {
            return Mono.empty();
        }
        return repository.findBySourceProposalId(request.sourceProposalId())
                .switchIfEmpty(Mono.defer(() -> create(request)));
    }

    public Flux<AgentLearningCandidate> list(AgentLearningCandidateStatus status, int limit) {
        return list(new AgentLearningCandidateQuery(status, null, null, null, null, null, null, null, null, limit));
    }

    public Flux<AgentLearningCandidate> list(AgentLearningCandidateQuery query) {
        ensureEnabled();
        AgentLearningCandidateQuery safeQuery = query == null
                ? new AgentLearningCandidateQuery(null, null, null, null, null, null, null, null, null, 100)
                : query;
        int safeLimit = Math.max(1, Math.min(safeQuery.limit(), 200));
        Flux<AgentLearningCandidate> candidates = safeQuery.status() == null
                ? repository.findAllByOrderByCreatedAtDesc()
                : repository.findByStatusOrderByCreatedAtDesc(safeQuery.status().name());
        return candidates
                .filter(candidate -> matches(candidate, safeQuery))
                .take(safeLimit);
    }

    public Mono<AgentLearningCandidate> get(UUID candidateId) {
        ensureEnabled();
        if (candidateId == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "candidateId is required"));
        }
        return repository.findById(candidateId)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Learning candidate not found: " + candidateId)));
    }

    public Mono<AgentLearningCandidate> reject(UUID candidateId, AgentLearningDecisionRequest request) {
        ensureEnabled();
        String actor = trimToNull(request == null ? null : request.actor());
        String reason = trimToNull(request == null ? null : request.reason());
        if (actor == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "actor is required"));
        }
        if (reason == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "reason is required"));
        }
        return get(candidateId).flatMap(candidate -> {
            AgentLearningCandidateStatus current = candidateStatus(candidate.getStatus());
            if (current == AgentLearningCandidateStatus.PROMOTED
                    || current == AgentLearningCandidateStatus.CANARY
                    || current == AgentLearningCandidateStatus.ROLLED_BACK) {
                return Mono.error(new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Promoted, canary or rolled back candidates cannot be rejected"
                ));
            }
            String previousStatus = candidate.getStatus();
            String previousGateVerdict = candidate.getGateVerdict();
            candidate.setStatus(AgentLearningCandidateStatus.REJECTED.name());
            candidate.setDecidedAt(Instant.now());
            candidate.setDecidedBy(redactTrimToNull(actor));
            candidate.setDecisionReason(redactTrimToNull(reason));
            return save(candidate)
                    .flatMap(saved -> audit(
                            saved.getId(),
                            null,
                            "candidate_rejected",
                            actor,
                            Map.of(
                                    "previousStatus", previousStatus == null ? "" : previousStatus,
                                    "previousGateVerdict", previousGateVerdict == null ? "" : previousGateVerdict,
                                    "reason", reason
                            )
                    ).thenReturn(saved));
        });
    }

    Mono<AgentLearningCandidate> save(AgentLearningCandidate candidate) {
        candidate.setUpdatedAt(Instant.now());
        return repository.save(candidate);
    }

    Mono<AgentLearningCandidateEvent> audit(UUID candidateId, UUID evaluationRunId, String eventType, String actor, Map<String, Object> details) {
        AgentLearningCandidateEvent event = new AgentLearningCandidateEvent();
        event.setId(UUID.randomUUID());
        event.setCandidateId(candidateId);
        event.setEvaluationRunId(evaluationRunId);
        event.setEventType(trimToNull(eventType) == null ? "learning_event" : eventType.trim());
        event.setActor(redactTrimToNull(actor));
        event.setDetailsJson(AgentLearningJson.toObjectJson(details == null ? Map.of() : details, objectMapper));
        event.setCreatedAt(Instant.now());
        return entityTemplate.insert(AgentLearningCandidateEvent.class).using(event);
    }

    private Map<String, Object> creationAuditDetails(AgentLearningCandidate saved, boolean missingRuntimeMode) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("candidateType", saved.getCandidateType());
        details.put("sourceProposalId", saved.getSourceProposalId() == null ? "" : saved.getSourceProposalId().toString());
        details.put("evidencePackageId", saved.getEvidencePackageId() == null ? "" : saved.getEvidencePackageId().toString());
        details.put("evidencePackageHash", saved.getEvidencePackageHash() == null ? "" : saved.getEvidencePackageHash());
        if (missingRuntimeMode) {
            details.put("requiresReview", true);
            details.put("validationWarning", "missing_runtime_mode");
        }
        return details;
    }

    public Flux<AgentLearningCandidateEvent> events(UUID candidateId, int limit) {
        ensureEnabled();
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return eventRepository.findByCandidateIdOrderByCreatedAtDesc(candidateId).take(safeLimit);
    }

    Map<String, Object> patch(AgentLearningCandidate candidate) {
        return AgentLearningJson.parseObject(candidate == null ? null : candidate.getPatchJson(), objectMapper);
    }

    Map<String, Object> risk(AgentLearningCandidate candidate) {
        return AgentLearningJson.parseObject(candidate == null ? null : candidate.getRiskJson(), objectMapper);
    }

    private AgentLearningCandidateRequest validate(AgentLearningCandidateRequest request) {
        if (request == null || request.candidateType() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "candidateType is required");
        }
        if (request.summary() == null || request.summary().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "summary is required");
        }
        if (request.targetRef() == null || request.targetRef().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "targetRef is required");
        }
        boolean hasPackageId = request.evidencePackageId() != null;
        boolean hasPackageHash = request.evidencePackageHash() != null && !request.evidencePackageHash().isBlank();
        boolean hasItems = request.evidenceItemIds() != null && !request.evidenceItemIds().isEmpty();
        if (hasPackageId != hasPackageHash || hasPackageId != hasItems) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "evidencePackageId, evidencePackageHash and evidenceItemIds must be provided together"
            );
        }
        if (hasPackageHash && !request.evidencePackageHash().matches("[0-9a-f]{64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "evidencePackageHash must be SHA-256");
        }
        return request;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? java.util.List.of() : value);
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "evidence item ids are invalid", error);
        }
    }

    private boolean matches(AgentLearningCandidate candidate, AgentLearningCandidateQuery query) {
        if (candidate == null || query == null) {
            return false;
        }
        return matchesEnum(candidate.getCandidateType(), query.candidateType())
                && matchesText(candidate.getRuntimeModeId(), query.runtimeModeId())
                && matchesText(candidate.getTargetRef(), query.targetRef())
                && matchesEnum(candidate.getGateVerdict(), query.gateVerdict())
                && matchesText(candidate.getTenantId(), query.tenantId())
                && matchesUuid(candidate.getProjectId(), query.projectId())
                && matchesText(candidate.getWorkspaceId(), query.workspaceId())
                && matchesUuid(candidate.getSourceTrajectoryId(), query.sourceTrajectoryId());
    }

    private boolean matchesEnum(String actual, Enum<?> expected) {
        return expected == null || (actual != null && actual.equalsIgnoreCase(expected.name()));
    }

    private boolean matchesText(String actual, String expected) {
        return expected == null || expected.isBlank() || (actual != null && actual.equalsIgnoreCase(expected.trim()));
    }

    private boolean matchesUuid(UUID actual, UUID expected) {
        return expected == null || expected.equals(actual);
    }

    private AgentLearningCandidateStatus candidateStatus(String value) {
        if (value == null || value.isBlank()) {
            return AgentLearningCandidateStatus.DRAFT;
        }
        try {
            return AgentLearningCandidateStatus.valueOf(value.trim());
        } catch (IllegalArgumentException ignored) {
            return AgentLearningCandidateStatus.DRAFT;
        }
    }

    private void ensureEnabled() {
        if (!properties.isEnabled()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent learning is disabled");
        }
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String redactTrimToNull(String value) {
        String normalized = trimToNull(value);
        return normalized == null ? null : trimToNull(AgentRuntimeRedactor.redactText(normalized));
    }
}
