package com.svedentsov.qa.orchestration.skillcurator;

import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryRepository;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillDetailResponse;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillSummaryResponse;
import com.svedentsov.qa.skills.application.SkillService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Главный сервис skill curation loop.
 *
 * <p>Сервис извлекает candidates из runtime evidence, выполняет safety/duplicate/quality gates,
 * создает proposal inbox, принимает review decisions и делегирует применение только
 * {@link AgentSkillLibraryWriter}.</p>
 */
@Service
@RequiredArgsConstructor
public class AgentSkillCuratorService {

    private final AgentRuntimeTrajectoryRepository trajectoryRepository;
    private final AgentSkillCandidateFactory candidateFactory;
    private final AgentSkillSafetyChecker safetyChecker;
    private final AgentSkillDuplicateDetector duplicateDetector;
    private final AgentSkillQualityScorer qualityScorer;
    private final AgentSkillCuratorStore store;
    private final AgentSkillLibraryWriter writer;
    private final AgentSkillCuratorMetrics metrics;
    private final AgentSkillCuratorProperties properties;
    private final SkillService skillService;
    private final Clock clock;

    @Transactional
    public Mono<AgentSkillCurationResult> extractFromTrajectory(UUID trajectoryId) {
        ensureEnabled();
        if (trajectoryId == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "trajectoryId is required"));
        }
        return trajectoryRepository.findById(trajectoryId)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Trajectory not found: " + trajectoryId)))
                .flatMap(trajectory -> {
                    if (!"COMPLETED".equals(trajectory.getStatus()) || trajectory.isContainsError()) {
                        AgentSkillCandidate draft = candidateFactory.fromTrajectory(trajectory)
                                .withAssessments(
                                        CandidateStatus.DRAFT,
                                        new SkillSafetyAssessment(false, false, false, false, false, false, false,
                                                "TRACE_NOT_SUCCESSFUL", List.of(), List.of("trajectory_not_successful"), Instant.now(clock)),
                                        new SkillDuplicateAssessment(DuplicateRiskLevel.NONE, null, "", 0.0, "not_checked", List.of()),
                                        SkillQualityScore.emptyDraft("trajectory_not_successful"),
                                        Instant.now(clock)
                                );
                        return saveCandidateOnly(draft, "draft", "Trajectory is not a successful source for automatic proposal")
                                .doOnNext(ignored -> metrics.candidateCreated());
                    }
                    return curateCandidate(candidateFactory.fromTrajectory(trajectory), true);
                });
    }

    public Flux<AgentSkillCandidate> listCandidates(CandidateStatus status, int limit) {
        ensureEnabled();
        return store.listCandidates(status, limit);
    }

    public Mono<AgentSkillCandidate> getCandidate(UUID candidateId) {
        ensureEnabled();
        return store.getCandidate(candidateId);
    }

    public Flux<AgentSkillProposal> listProposals(ProposalStatus status, ProposalAction action, int limit) {
        ensureEnabled();
        return store.listProposals(status, action, limit);
    }

    public Mono<AgentSkillProposal> getProposal(UUID proposalId) {
        ensureEnabled();
        return store.getProposal(proposalId);
    }

    @Transactional
    public Mono<AgentSkillProposal> approve(UUID proposalId, String actor, String reason) {
        ensureEnabled();
        return decide(proposalId, ProposalStatus.APPROVED, actor, reason, "proposal_approved");
    }

    @Transactional
    public Mono<AgentSkillProposal> reject(UUID proposalId, String actor, String reason) {
        ensureEnabled();
        return decide(proposalId, ProposalStatus.REJECTED, actor, reason, "proposal_rejected");
    }

    @Transactional
    public Mono<AgentSkillProposal> requestChanges(UUID proposalId, String actor, String reason) {
        ensureEnabled();
        return decide(proposalId, ProposalStatus.CHANGES_REQUESTED, actor, reason, "proposal_changes_requested");
    }

    @Transactional
    public Mono<AgentSkillProposal> apply(UUID proposalId, String actor, boolean dryRun) {
        ensureEnabled();
        return store.getProposal(proposalId)
                .flatMap(proposal -> {
                    if (unsafeProposal(proposal)) {
                        return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsafe proposal cannot be applied"));
                    }
                    return writer.apply(proposal, dryRun)
                            .flatMap(result -> {
                            if (dryRun) {
                                return store.audit("proposal_apply_dry_run", proposal.candidateId(), proposal.proposalId(), actor, auditDetails(proposal, Map.of(
                                                "skillId", result.skillId() == null ? "" : String.valueOf(result.skillId()),
                                                "action", result.action()
                                        )))
                                        .thenReturn(proposal);
                            }
                            AgentSkillProposal applied = proposal.applied(result.skillId(), result.skillVersionId(), Instant.now(clock));
                            return store.saveProposal(applied)
                                    .flatMap(saved -> store.audit("proposal_applied", saved.candidateId(), saved.proposalId(), actor, auditDetails(saved, Map.of(
                                                    "skillId", result.skillId() == null ? "" : String.valueOf(result.skillId()),
                                                    "skillVersionId", result.skillVersionId() == null ? "" : String.valueOf(result.skillVersionId()),
                                                    "action", result.action()
                                            )))
                                            .thenReturn(saved))
                                    .doOnNext(ignored -> metrics.applied());
                        });
                });
    }

    public Mono<AgentSkillCuratorDiagnosticsResponse> diagnostics() {
        ensureEnabled();
        Mono<Map<String, Long>> candidateCounts = store.candidateCountsByStatus();
        Mono<Map<String, Long>> proposalCounts = store.proposalCountsByStatus();
        Mono<Long> duplicateRiskCount = store.duplicateRiskProposalCount();
        return Mono.zip(candidateCounts, proposalCounts, duplicateRiskCount)
                .map(tuple -> {
                    Map<String, Long> candidates = tuple.getT1();
                    Map<String, Long> proposals = tuple.getT2();
                    return new AgentSkillCuratorDiagnosticsResponse(
                            properties.isEnabled(),
                            properties.isBackgroundEnabled(),
                            properties.isAutoProposalEnabled(),
                            properties.isWriterEnabled(),
                            properties.isGlobalScopeApprovalRequired(),
                            candidates,
                            proposals,
                            candidates.getOrDefault(CandidateStatus.BLOCKED_BY_SAFETY.name(), 0L),
                            tuple.getT3(),
                            proposals.getOrDefault(ProposalStatus.APPLIED.name(), 0L),
                            Instant.now(clock)
                    );
                });
    }

    @Transactional
    public Mono<AgentSkillCuratorRunReport> runBackgroundCurator() {
        ensureEnabled();
        if (!properties.isBackgroundEnabled()) {
            return Mono.just(new AgentSkillCuratorRunReport(0, 0, 0, List.of("background_disabled"), Instant.now(clock), Instant.now(clock)));
        }
        Instant startedAt = Instant.now(clock);
        OffsetDateTime cutoff = OffsetDateTime.ofInstant(startedAt.minusSeconds(properties.getStaleAfterDays() * 86_400L), ZoneOffset.UTC);
        List<String> notes = new ArrayList<>();
        return skillService.listSkills("active", null, null, 200, 0)
                .filter(skill -> isStale(skill, cutoff))
                .take(Math.max(1, properties.getProposalLimitPerRun()))
                .flatMap(this::candidateForStaleSkill)
                .flatMap(candidate -> curateCandidate(candidate, true))
                .collectList()
                .map(results -> {
                    long proposals = results.stream().filter(result -> result.proposal() != null).count();
                    notes.add("stale_skill_scan");
                    return new AgentSkillCuratorRunReport(
                            results.size(),
                            results.size(),
                            (int) proposals,
                            notes,
                            startedAt,
                            Instant.now(clock)
                    );
                });
    }

    private Mono<AgentSkillCurationResult> curateCandidate(AgentSkillCandidate rawCandidate, boolean allowProposal) {
        SkillSafetyAssessment safety = safetyChecker.assess(rawCandidate.proposedBody(), rawCandidate.evidence());
        if (!safety.safeToPropose()) {
            AgentSkillCandidate blocked = rawCandidate.withAssessments(
                    CandidateStatus.BLOCKED_BY_SAFETY,
                    safety,
                    new SkillDuplicateAssessment(DuplicateRiskLevel.NONE, null, "", 0.0, "blocked_by_safety", List.of()),
                    SkillQualityScore.emptyDraft("blocked_by_safety"),
                    Instant.now(clock)
            );
            return store.saveCandidate(blocked)
                    .flatMap(saved -> store.audit("candidate_blocked_by_safety", saved.candidateId(), null, "agent-skill-curator", Map.of("blockers", safety.blockers()))
                            .thenReturn(new AgentSkillCurationResult(saved, null, "blocked", "Candidate blocked by safety checks")))
                    .doOnNext(ignored -> {
                        metrics.candidateCreated();
                        metrics.safetyBlocked();
                    });
        }
        return duplicateDetector.assess(rawCandidate)
                .flatMap(duplicates -> {
                    SkillQualityScore score = qualityScorer.score(rawCandidate, safety, duplicates);
                    CandidateStatus status = candidateStatus(rawCandidate, safety, score);
                    AgentSkillCandidate assessed = rawCandidate.withAssessments(status, safety, duplicates, score, Instant.now(clock));
                    boolean canCreateProposal = allowProposal
                            && properties.isAutoProposalEnabled()
                            && status == CandidateStatus.EXTRACTED
                            && score.overall() >= properties.getReadyOverallThreshold()
                            && score.evidenceStrength() >= properties.getReadyEvidenceThreshold();
                    Mono<AgentSkillCurationResult> result = canCreateProposal
                            ? promoteToProposal(assessed)
                            : saveCandidateOnly(assessed, "draft", "Candidate needs more evidence or manual review before proposal");
                    return result.doOnNext(ignored -> {
                        metrics.candidateCreated();
                        if (duplicates.level() != DuplicateRiskLevel.NONE) {
                            metrics.duplicateFound();
                        }
                    });
                });
    }

    private CandidateStatus candidateStatus(AgentSkillCandidate candidate, SkillSafetyAssessment safety, SkillQualityScore score) {
        boolean scopeExpansion = !candidate.proposedScope().isWithin(candidate.evidence().sourceScope());
        boolean approvedScopeExpansion = Boolean.TRUE.equals(candidate.metadata().get("scopeExpansionApproved"));
        if (scopeExpansion && !approvedScopeExpansion) {
            return CandidateStatus.DRAFT;
        }
        if (properties.isGlobalScopeApprovalRequired() && candidate.proposedScope().requiresGlobalApproval()) {
            return CandidateStatus.DRAFT;
        }
        if (score.safety() < properties.getMandatoryReviewSafetyThreshold()) {
            return CandidateStatus.DRAFT;
        }
        if (score.evidenceStrength() < properties.getReadyEvidenceThreshold()) {
            return CandidateStatus.DRAFT;
        }
        return CandidateStatus.EXTRACTED;
    }

    private Mono<AgentSkillCurationResult> promoteToProposal(AgentSkillCandidate candidate) {
        return store.saveCandidate(candidate)
                .flatMap(saved -> buildProposal(saved)
                        .flatMap(store::saveProposal)
                        .flatMap(proposal -> {
                            AgentSkillCandidate promoted = saved.withAssessments(
                                    CandidateStatus.PROMOTED,
                                    saved.safety(),
                                    saved.duplicates(),
                                    saved.initialScore(),
                                    Instant.now(clock)
                            );
                            return store.saveCandidate(promoted)
                                    .flatMap(updated -> store.audit("proposal_created", updated.candidateId(), proposal.proposalId(), "agent-skill-curator", auditDetails(proposal, Map.of(
                                                    "action", proposal.action().name(),
                                                    "status", proposal.status().name()
                                            )))
                                            .thenReturn(new AgentSkillCurationResult(updated, proposal, "proposal_created", "Candidate promoted to proposal inbox")));
                        }))
                .doOnNext(ignored -> metrics.proposalCreated());
    }

    private Mono<AgentSkillCurationResult> saveCandidateOnly(AgentSkillCandidate candidate, String decision, String message) {
        return store.saveCandidate(candidate)
                .flatMap(saved -> store.audit("candidate_saved", saved.candidateId(), null, "agent-skill-curator", Map.of(
                                "status", saved.status().name(),
                                "decision", decision
                        ))
                        .thenReturn(new AgentSkillCurationResult(saved, null, decision, message)));
    }

    private Mono<AgentSkillProposal> buildProposal(AgentSkillCandidate candidate) {
        ProposalAction action = actionFor(candidate.duplicates());
        UUID targetSkillId = candidate.duplicates() == null ? null : candidate.duplicates().targetSkillId();
        Mono<SkillDetailResponse> target = targetSkillId == null
                ? Mono.empty()
                : skillService.getSkill(targetSkillId).onErrorResume(error -> Mono.empty());
        return target.map(Optional::of).defaultIfEmpty(Optional.empty())
                .map(optionalDetail -> {
                    SkillDetailResponse detail = optionalDetail.orElse(null);
                    UUID targetVersionId = detail == null || detail.currentVersion() == null ? null : detail.currentVersion().id();
                    String targetSlug = detail == null || detail.skill() == null
                            ? (candidate.duplicates() == null ? "" : candidate.duplicates().targetSkillSlug())
                            : detail.skill().slug();
                    return new AgentSkillProposal(
                            null,
                            candidate.candidateId(),
                            action,
                            targetSkillId,
                            targetVersionId,
                            targetSlug,
                            candidate.title(),
                            candidate.summary(),
                            candidate.proposedBody(),
                            diff(candidate, action, targetSlug),
                            ProposalStatus.READY_FOR_REVIEW,
                            candidate.initialScore(),
                            SkillReviewDecision.empty(),
                            provenance(candidate),
                            candidate.safety(),
                            candidate.duplicates(),
                            null,
                            null,
                            Map.of("source", candidate.source().name()),
                            Instant.now(clock),
                            Instant.now(clock),
                            null
                    );
                });
    }

    private ProposalAction actionFor(SkillDuplicateAssessment duplicates) {
        if (duplicates == null || duplicates.level() == DuplicateRiskLevel.NONE || duplicates.level() == DuplicateRiskLevel.THEMATIC) {
            return ProposalAction.CREATE;
        }
        return ProposalAction.MERGE;
    }

    private String diff(AgentSkillCandidate candidate, ProposalAction action, String targetSlug) {
        if (action == ProposalAction.CREATE) {
            return "CREATE new SKILL.md\n--- proposed\n" + candidate.proposedBody();
        }
        return "MERGE into " + targetSlug + "\n--- candidate addition\n" + candidate.proposedBody();
    }

    private SkillProvenance provenance(AgentSkillCandidate candidate) {
        return new SkillProvenance(
                "agent-skill-curator",
                "agent-skill-curator",
                candidate.evidence().trajectoryId() == null ? "" : String.valueOf(candidate.evidence().trajectoryId()),
                candidate.evidence().taskId() == null ? "" : String.valueOf(candidate.evidence().taskId()),
                candidate.evidence().evidenceRefs(),
                "",
                "",
                candidate.proposedScope().allowedRuntimeModes().stream().findFirst().orElse("AGENT"),
                "",
                Instant.now(clock)
        );
    }

    private Mono<AgentSkillProposal> decide(UUID proposalId, ProposalStatus status, String actor, String reason, String auditEvent) {
        return store.getProposal(proposalId)
                .flatMap(proposal -> {
                    if (proposal.status() == ProposalStatus.APPLIED) {
                        return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Applied proposal cannot be changed"));
                    }
                    if (status == ProposalStatus.APPROVED && unsafeProposal(proposal)) {
                        return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsafe proposal cannot be approved"));
                    }
                    SkillReviewDecision decision = new SkillReviewDecision(status, actor, reason, Instant.now(clock));
                    AgentSkillProposal updated = proposal.withStatus(status, decision, Instant.now(clock));
                    return store.saveProposal(updated)
                            .flatMap(saved -> store.audit(auditEvent, saved.candidateId(), saved.proposalId(), actor, auditDetails(saved, Map.of(
                                            "reason", reason == null ? "" : reason,
                                            "status", status.name()
                                    )))
                                    .thenReturn(saved));
                });
    }

    private boolean unsafeProposal(AgentSkillProposal proposal) {
        return proposal != null && proposal.safety() != null && !proposal.safety().safeToPropose();
    }

    private Map<String, Object> auditDetails(AgentSkillProposal proposal, Map<String, Object> details) {
        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        if (details != null) {
            result.putAll(details);
        }
        if (proposal == null) {
            return result;
        }
        result.put("targetSkillId", proposal.targetSkillId() == null ? "" : String.valueOf(proposal.targetSkillId()));
        result.put("targetSkillVersionId", proposal.targetSkillVersionId() == null ? "" : String.valueOf(proposal.targetSkillVersionId()));
        if (proposal.provenance() != null) {
            result.put("sourceTraceId", proposal.provenance().sourceTraceId());
            result.put("sourceTaskId", proposal.provenance().sourceTaskId());
            result.put("evidenceArtifactIds", proposal.provenance().evidenceArtifactIds());
        }
        return result;
    }

    private Mono<AgentSkillCandidate> candidateForStaleSkill(SkillSummaryResponse skill) {
        return store.hasOpenProposalForTarget(skill.id())
                .flatMap(hasOpen -> {
                    if (hasOpen) {
                        return Mono.empty();
                    }
                    return skillService.getSkill(skill.id())
                            .map(detail -> candidateFactory.backgroundCandidateForSkill(
                                    detail.skill().slug(),
                                    detail.skill().name(),
                                    detail.currentVersion() == null ? "" : detail.currentVersion().skillMd(),
                                    detail.skill().id(),
                                    detail.currentVersion() == null ? null : detail.currentVersion().id()
                            ));
                });
    }

    private boolean isStale(SkillSummaryResponse skill, OffsetDateTime cutoff) {
        return skill != null && skill.updatedAt() != null && skill.updatedAt().isBefore(cutoff);
    }

    private void ensureEnabled() {
        if (!properties.isEnabled()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent Skill Curator is disabled");
        }
    }
}
