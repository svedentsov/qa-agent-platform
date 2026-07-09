package com.svedentsov.qa.orchestration.skillcurator;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Skill Curator Store, используемый в контуре куратора навыков агентов.
 */
@Service
@RequiredArgsConstructor
class AgentSkillCuratorStore {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final AgentSkillCandidateRepository candidateRepository;
    private final AgentSkillProposalRepository proposalRepository;
    private final AgentSkillCuratorAuditRepository auditRepository;
    private final R2dbcEntityTemplate entityTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    Mono<AgentSkillCandidate> saveCandidate(AgentSkillCandidate candidate) {
        AgentSkillCandidateEntity entity = toEntity(candidate);
        return candidateRepository.existsById(entity.getId())
                .flatMap(exists -> exists
                        ? candidateRepository.save(entity)
                        : entityTemplate.insert(AgentSkillCandidateEntity.class).using(entity))
                .map(this::toDomain);
    }

    Mono<AgentSkillProposal> saveProposal(AgentSkillProposal proposal) {
        AgentSkillProposalEntity entity = toEntity(proposal);
        return proposalRepository.existsById(entity.getId())
                .flatMap(exists -> exists
                        ? proposalRepository.save(entity)
                        : entityTemplate.insert(AgentSkillProposalEntity.class).using(entity))
                .map(this::toDomain);
    }

    Mono<AgentSkillCandidate> getCandidate(UUID candidateId) {
        return candidateRepository.findById(candidateId)
                .map(this::toDomain)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Candidate not found: " + candidateId)));
    }

    Mono<AgentSkillProposal> getProposal(UUID proposalId) {
        return proposalRepository.findById(proposalId)
                .map(this::toDomain)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Proposal not found: " + proposalId)));
    }

    Flux<AgentSkillCandidate> listCandidates(CandidateStatus status, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        Flux<AgentSkillCandidateEntity> entities = status == null
                ? candidateRepository.findAllByOrderByCreatedAtDesc()
                : candidateRepository.findByStatusOrderByCreatedAtDesc(status.name());
        return entities.take(safeLimit).map(this::toDomain);
    }

    Flux<AgentSkillProposal> listProposals(ProposalStatus status, ProposalAction action, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return proposalRepository.search(status == null ? null : status.name(), action == null ? null : action.name(), safeLimit)
                .map(this::toDomain);
    }

    Mono<Boolean> hasOpenProposalForTarget(UUID targetSkillId) {
        if (targetSkillId == null) {
            return Mono.just(false);
        }
        return proposalRepository.countOpenForTarget(targetSkillId).map(count -> count > 0);
    }

    Mono<Map<String, Long>> candidateCountsByStatus() {
        return candidateRepository.countByStatus()
                .collectMap(StatusCountRow::status, row -> row.count() == null ? 0L : row.count())
                .map(this::orderedCounts);
    }

    Mono<Map<String, Long>> proposalCountsByStatus() {
        return proposalRepository.countByStatus()
                .collectMap(StatusCountRow::status, row -> row.count() == null ? 0L : row.count())
                .map(this::orderedCounts);
    }

    Mono<Long> duplicateRiskProposalCount() {
        return proposalRepository.countDuplicateRisk().defaultIfEmpty(0L);
    }

    Mono<Void> audit(String eventType, UUID candidateId, UUID proposalId, String actor, Map<String, Object> details) {
        AgentSkillCuratorAuditEvent event = new AgentSkillCuratorAuditEvent();
        event.setId(UUID.randomUUID());
        event.setEventType(SkillCuratorCollections.text(eventType));
        event.setCandidateId(candidateId);
        event.setProposalId(proposalId);
        event.setActor(SkillCuratorCollections.text(actor));
        event.setDetailsJson(toJson(details == null ? Map.of() : details));
        event.setCreatedAt(Instant.now(clock));
        return entityTemplate.insert(AgentSkillCuratorAuditEvent.class).using(event).then();
    }

    private Map<String, Long> orderedCounts(Map<String, Long> counts) {
        return counts == null ? Map.of() : new LinkedHashMap<>(counts);
    }

    private AgentSkillCandidateEntity toEntity(AgentSkillCandidate candidate) {
        AgentSkillCandidateEntity entity = new AgentSkillCandidateEntity();
        entity.setId(candidate.candidateId());
        entity.setTitle(candidate.title());
        entity.setSummary(candidate.summary());
        entity.setProposedBody(candidate.proposedBody());
        entity.setSource(candidate.source().name());
        entity.setStatus(candidate.status().name());
        entity.setSourceTrajectoryId(candidate.evidence().trajectoryId());
        entity.setSourceTaskId(candidate.evidence().taskId());
        entity.setSourceSessionId(candidate.evidence().sessionId());
        entity.setProjectId(candidate.proposedScope().projectId());
        entity.setDomain(candidate.proposedScope().domain());
        entity.setProposedScopeJson(toJson(candidate.proposedScope()));
        entity.setEvidenceJson(toJson(candidate.evidence()));
        entity.setSafetyJson(toJson(candidate.safety()));
        entity.setDuplicatesJson(toJson(candidate.duplicates()));
        entity.setScoreJson(toJson(candidate.initialScore()));
        entity.setMetadataJson(toJson(candidate.metadata()));
        entity.setCreatedAt(candidate.createdAt());
        entity.setUpdatedAt(candidate.updatedAt());
        return entity;
    }

    private AgentSkillCandidate toDomain(AgentSkillCandidateEntity entity) {
        return new AgentSkillCandidate(
                entity.getId(),
                entity.getTitle(),
                entity.getSummary(),
                entity.getProposedBody(),
                enumValue(CandidateSource.class, entity.getSource(), CandidateSource.RUNTIME_TRAJECTORY),
                enumValue(CandidateStatus.class, entity.getStatus(), CandidateStatus.EXTRACTED),
                fromJson(entity.getProposedScopeJson(), SkillScope.class, SkillScope.workspace("", "general", java.util.Set.of(), java.util.Set.of())),
                fromJson(entity.getEvidenceJson(), SkillEvidence.class, null),
                fromJson(entity.getSafetyJson(), SkillSafetyAssessment.class, null),
                fromJson(entity.getDuplicatesJson(), SkillDuplicateAssessment.class, null),
                fromJson(entity.getScoreJson(), SkillQualityScore.class, null),
                fromJson(entity.getMetadataJson(), MAP_TYPE, Map.of()),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private AgentSkillProposalEntity toEntity(AgentSkillProposal proposal) {
        AgentSkillProposalEntity entity = new AgentSkillProposalEntity();
        entity.setId(proposal.proposalId());
        entity.setCandidateId(proposal.candidateId());
        entity.setAction(proposal.action().name());
        entity.setStatus(proposal.status().name());
        entity.setTargetSkillId(proposal.targetSkillId());
        entity.setTargetSkillVersionId(proposal.targetSkillVersionId());
        entity.setTargetSkillSlug(proposal.targetSkillSlug());
        entity.setTitle(proposal.title());
        entity.setSummary(proposal.summary());
        entity.setProposedSkillMd(proposal.proposedSkillMd());
        entity.setDiffText(proposal.diff());
        entity.setScoreJson(toJson(proposal.score()));
        entity.setReviewJson(toJson(proposal.review()));
        entity.setProvenanceJson(toJson(proposal.provenance()));
        entity.setSafetyJson(toJson(proposal.safety()));
        entity.setDuplicatesJson(toJson(proposal.duplicates()));
        entity.setMetadataJson(toJson(proposal.metadata()));
        entity.setFinalSkillId(proposal.finalSkillId());
        entity.setFinalSkillVersionId(proposal.finalSkillVersionId());
        entity.setCreatedAt(proposal.createdAt());
        entity.setUpdatedAt(proposal.updatedAt());
        entity.setDecidedAt(proposal.review() == null || proposal.review().decidedAt().equals(Instant.EPOCH) ? null : proposal.review().decidedAt());
        entity.setDecidedBy(proposal.review() == null ? null : proposal.review().actor());
        entity.setDecisionReason(proposal.review() == null ? null : proposal.review().reason());
        entity.setAppliedAt(proposal.appliedAt());
        return entity;
    }

    private AgentSkillProposal toDomain(AgentSkillProposalEntity entity) {
        return new AgentSkillProposal(
                entity.getId(),
                entity.getCandidateId(),
                enumValue(ProposalAction.class, entity.getAction(), ProposalAction.CREATE),
                entity.getTargetSkillId(),
                entity.getTargetSkillVersionId(),
                entity.getTargetSkillSlug(),
                entity.getTitle(),
                entity.getSummary(),
                entity.getProposedSkillMd(),
                entity.getDiffText(),
                enumValue(ProposalStatus.class, entity.getStatus(), ProposalStatus.DRAFT),
                fromJson(entity.getScoreJson(), SkillQualityScore.class, null),
                fromJson(entity.getReviewJson(), SkillReviewDecision.class, SkillReviewDecision.empty()),
                fromJson(entity.getProvenanceJson(), SkillProvenance.class, null),
                fromJson(entity.getSafetyJson(), SkillSafetyAssessment.class, null),
                fromJson(entity.getDuplicatesJson(), SkillDuplicateAssessment.class, null),
                entity.getFinalSkillId(),
                entity.getFinalSkillVersionId(),
                fromJson(entity.getMetadataJson(), MAP_TYPE, Map.of()),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                entity.getAppliedAt()
        );
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Failed to serialize skill curator JSON", error);
        }
    }

    private <T> T fromJson(String json, Class<T> type, T fallback) {
        if (json == null || json.isBlank() || "{}".equals(json.trim())) {
            return fallback;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException error) {
            return fallback;
        }
    }

    private <T> T fromJson(String json, TypeReference<T> type, T fallback) {
        if (json == null || json.isBlank() || "{}".equals(json.trim())) {
            return fallback;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException error) {
            return fallback;
        }
    }

    private <T extends Enum<T>> T enumValue(Class<T> type, String value, T fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }
}
