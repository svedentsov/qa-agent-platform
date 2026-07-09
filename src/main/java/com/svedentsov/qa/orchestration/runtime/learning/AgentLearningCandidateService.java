package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposal;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalType;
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
        candidate.setGateVerdict(missingRuntimeMode ? AgentLearningGateVerdict.NEEDS_REVIEW.name() : null);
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
        candidate.setCreatedAt(now);
        candidate.setUpdatedAt(now);
        return entityTemplate.insert(AgentLearningCandidate.class).using(candidate)
                .flatMap(saved -> audit(saved.getId(), null, "candidate_created", "agent-learning", creationAuditDetails(saved, missingRuntimeMode))
                        .thenReturn(saved))
                .doOnNext(saved -> metrics.candidateCreated(validated.candidateType(), AgentLearningCandidateStatus.DRAFT));
    }

    public Mono<AgentLearningCandidate> createFromProposal(AgentRuntimeUpdateProposal proposal) {
        if (proposal == null || !properties.isEnabled() || !properties.isCandidatesEnabled()) {
            return Mono.empty();
        }
        return repository.findBySourceProposalId(proposal.getId())
                .switchIfEmpty(Mono.defer(() -> create(fromProposal(proposal))));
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

    private AgentLearningCandidateRequest fromProposal(AgentRuntimeUpdateProposal proposal) {
        Map<String, Object> payload = AgentLearningJson.parseObject(proposal.getPayloadJson(), objectMapper);
        Map<String, Object> details = AgentLearningJson.parseObject(proposal.getDetailsJson(), objectMapper);
        Map<String, Object> risk = new LinkedHashMap<>(details);
        risk.putIfAbsent("source", "runtime_update_proposal");
        AgentLearningCandidateType type = candidateType(proposal.getProposalType());
        UUID sourceTrajectoryId = firstUuid(details, payload, "trajectoryId", "sourceTrajectoryId", "runtimeTrajectoryId");
        String runtimeModeId = firstText(details, payload, "runtimeModeId", "modeId", "runtimeMode");
        return new AgentLearningCandidateRequest(
                type,
                proposal.getTenantId(),
                proposal.getProjectId(),
                proposal.getWorkspaceId(),
                proposal.getSessionId(),
                proposal.getId(),
                sourceTrajectoryId,
                proposal.getSourceExecutionId(),
                proposal.getSourceAgent(),
                proposal.getTargetRef(),
                runtimeModeId,
                proposal.getSummary(),
                proposal.getRationale(),
                payload,
                risk
        );
    }

    private AgentLearningCandidateType candidateType(String proposalType) {
        if (AgentRuntimeUpdateProposalType.SKILL_UPDATE.name().equals(proposalType)) {
            return AgentLearningCandidateType.SKILL_PATCH;
        }
        return AgentLearningCandidateType.MEMORY_ENTRY;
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
        return request;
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

    private UUID firstUuid(Map<String, Object> first, Map<String, Object> second, String... keys) {
        String value = firstText(first, second, keys);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private String firstText(Map<String, Object> first, Map<String, Object> second, String... keys) {
        for (String key : keys) {
            String firstValue = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(first.get(key));
            if (firstValue != null && !firstValue.isBlank()) {
                return firstValue.trim();
            }
            String secondValue = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(second.get(key));
            if (secondValue != null && !secondValue.isBlank()) {
                return secondValue.trim();
            }
        }
        return null;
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
