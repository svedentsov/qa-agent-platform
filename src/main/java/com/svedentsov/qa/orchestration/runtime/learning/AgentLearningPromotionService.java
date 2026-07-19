package com.svedentsov.qa.orchestration.runtime.learning;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentSessionMemoryVectorService;
import com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryService;
import com.svedentsov.qa.orchestration.memory.AgentExperienceCreateRequest;
import com.svedentsov.qa.orchestration.memory.AgentExperienceMemoryService;
import com.svedentsov.qa.orchestration.memory.ExperienceStatus;
import com.svedentsov.qa.orchestration.memory.ExperienceType;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillCandidate;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillCuratorProperties;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillDuplicateDetector;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillQualityScorer;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillSafetyChecker;
import com.svedentsov.qa.orchestration.skillcurator.CandidateSource;
import com.svedentsov.qa.orchestration.skillcurator.CandidateStatus;
import com.svedentsov.qa.orchestration.skillcurator.DuplicateRiskLevel;
import com.svedentsov.qa.orchestration.skillcurator.SkillDuplicateAssessment;
import com.svedentsov.qa.orchestration.skillcurator.SkillEvidence;
import com.svedentsov.qa.orchestration.skillcurator.SkillQualityScore;
import com.svedentsov.qa.orchestration.skillcurator.SkillSafetyAssessment;
import com.svedentsov.qa.orchestration.skillcurator.SkillScope;
import com.svedentsov.qa.skills.api.dto.SkillDtos.CreateSkillVersionRequest;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillDetailResponse;
import com.svedentsov.qa.skills.application.SkillService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;

/**
 * Applies evaluated learning candidates to active surfaces. This is the only
 * service in the generic harness that can move a candidate to canary/promoted
 * state, and it refuses failed hard gates.
 */
@Service
@RequiredArgsConstructor
public class AgentLearningPromotionService {

    private final AgentLearningCandidateService candidateService;
    private final AgentLearningEvaluationService evaluationService;
    private final SkillService skillService;
    private final AgentExperienceMemoryService experienceMemoryService;
    private final AgentSessionMemoryVectorService sessionMemoryVectorService;
    private final AgentSkillSafetyChecker skillSafetyChecker;
    private final AgentSkillDuplicateDetector skillDuplicateDetector;
    private final AgentSkillQualityScorer skillQualityScorer;
    private final DatabaseClient databaseClient;
    private final AgentLearningProperties properties;
    private final AgentSkillCuratorProperties skillCuratorProperties;
    private final AgentLearningMetrics metrics;

    private CanaryService reviewedCanaryService;
    private SecurityContextAccessor securityContextAccessor;
    private AgentLearningSkillCanaryExecutor skillCanaryExecutor;

    @Autowired
    void configureReviewedCanary(
            CanaryService reviewedCanaryService,
            SecurityContextAccessor securityContextAccessor
    ) {
        this.reviewedCanaryService = reviewedCanaryService;
        this.securityContextAccessor = securityContextAccessor;
    }

    @Autowired
    void configureSkillCanaryExecutor(AgentLearningSkillCanaryExecutor skillCanaryExecutor) {
        this.skillCanaryExecutor = Objects.requireNonNull(skillCanaryExecutor, "skillCanaryExecutor");
    }

    @Transactional
    public Mono<AgentLearningPromotionResult> promote(UUID candidateId, AgentLearningPromotionRequest request) {
        ensureEnabled();
        AgentLearningPromotionRequest safeRequest = safe(request);
        return candidateService.get(candidateId)
                .flatMap(candidate -> requirePromotable(candidate)
                        .then(Mono.defer(() -> requireEligibleEvidenceProvenance(candidate)))
                        .then(Mono.defer(() -> requireEvaluation(candidate)))
                        .then(Mono.defer(() -> requireManualApproval(candidate, safeRequest)))
                        .then(Mono.defer(() -> switch (safeRequest.promotionMode()) {
                            case CANARY -> Mono.error(new ResponseStatusException(
                                    HttpStatus.CONFLICT,
                                    "Use the reviewed canary start operation"));
                            case DRY_RUN -> dryRun(candidate, safeRequest);
                            case PROMOTE -> promoteNow(candidate, safeRequest);
                        })));
    }

    @Transactional
    public Mono<AgentLearningPromotionResult> rollback(UUID candidateId, AgentLearningPromotionRequest request) {
        ensureEnabled();
        AgentLearningPromotionRequest safeRequest = safe(request);
        return candidateService.get(candidateId)
                .flatMap(candidate -> {
                    AgentLearningCandidateStatus status = status(candidate);
                    if (status != AgentLearningCandidateStatus.PROMOTED && status != AgentLearningCandidateStatus.CANARY) {
                        return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Only promoted or canary candidates can be rolled back"));
                    }
                    Mono<Void> rollbackSideEffect = rollbackSideEffect(candidate, safeRequest);
                    candidate.setStatus(AgentLearningCandidateStatus.ROLLED_BACK.name());
                    candidate.setDecidedAt(Instant.now());
                    candidate.setDecidedBy(actor(safeRequest));
                    candidate.setDecisionReason(reason(safeRequest, "Rolled back learning candidate"));
                    return rollbackSideEffect
                            .then(candidateService.save(candidate))
                            .flatMap(saved -> candidateService.audit(
                                            saved.getId(),
                                            null,
                                            "candidate_rolled_back",
                                            actor(safeRequest),
                                            Map.of(
                                                    "promotedRef", nullToEmpty(saved.getPromotedRef()),
                                                    "rollbackRef", nullToEmpty(saved.getRollbackRef()),
                                                    "reason", reason(safeRequest, "rollback")
                                            )
                                    )
                                    .map(event -> result(saved, event.getId())))
                            .doOnNext(result -> metrics.rollback(type(candidate), "manual"));
                });
    }

    public Mono<ApprovalSignature> signCanaryApproval(PromotionApprovalClaim claim) {
        ensureCanaryOperational();
        PromotionApprovalClaim value = Objects.requireNonNull(claim, "claim");
        return trustedIdentity()
                .flatMap(identity -> candidateService.get(value.candidateId())
                        .then(reviewedCanaryService.issueApprovalSignature(
                                value,
                                identitySubject(identity),
                                identity.authorities(),
                                Instant.now())));
    }

    @Transactional
    public Mono<CanaryPlan> startCanary(StartCanaryCommand requested) {
        ensureEnabled();
        ensureCanaryOperational();
        if (!properties.isCanaryEnabled()) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.CONFLICT, "Agent learning canary rollout is disabled"));
        }
        StartCanaryCommand value = Objects.requireNonNull(requested, "requested");
        return candidateService.get(value.candidate().candidateId())
                .flatMap(candidate -> requirePromotable(candidate)
                        .then(Mono.defer(() -> requireEligibleEvidenceProvenance(candidate)))
                        .then(Mono.defer(() -> {
                            if (type(candidate) != AgentLearningCandidateType.SKILL_PATCH) {
                                return Mono.<CanaryPlan>error(new ResponseStatusException(
                                        HttpStatus.CONFLICT,
                                        "Проверяемый запуск пока имеет исполнитель только для SKILL_PATCH"));
                            }
                            ApprovalSignature owner = value.approvalClaim().signatures().stream()
                                    .filter(signature -> signature.role() == ApprovalRole.IMPROVEMENT_OWNER)
                                    .findFirst()
                                    .orElseThrow(() -> new ResponseStatusException(
                                            HttpStatus.CONFLICT,
                                            "Improvement owner approval is required"));
                            return skillCanaryExecutor.prepare(candidate)
                                    .flatMap(prepared -> {
                                        StartCanaryCommand serverCommand = new StartCanaryCommand(
                                                value.planId(),
                                                AgentLearningCanaryProjection.scope(candidate),
                                                AgentLearningCanaryProjection.candidate(candidate, owner.subject()),
                                                value.cohort(),
                                                value.rollbackPolicy(),
                                                value.approvalClaim(),
                                                Instant.now());
                                        return reviewedCanaryService.start(serverCommand)
                                                .flatMap(plan -> skillCanaryExecutor.bind(plan, prepared)
                                                        .then(markReviewedCanary(
                                                                candidate, plan, owner.subject()))
                                                        .thenReturn(plan));
                                    });
                        })));
    }

    public Mono<ExposureReceipt> admitCanary(UUID planId, UUID exposureId) {
        ensureCanaryOperational();
        return trustedIdentity()
                .flatMap(identity -> reviewedCanaryService.plan(planId)
                        .flatMap(plan -> reviewedCanaryService.admit(exposure(
                                plan, exposureId, identitySubject(identity)))));
    }

    public Mono<CanaryPlan> canaryPlan(UUID planId) {
        ensureCanaryOperational();
        return reviewedCanaryService.plan(planId);
    }

    public <T> Mono<T> executeCanary(
            UUID planId,
            UUID exposureId,
            String stableSubjectKey,
            Mono<T> baselineOperation,
            Mono<T> candidateOperation,
            ToIntFunction<T> qualityBasisPoints,
            Predicate<T> criticalIncident
    ) {
        ensureCanaryOperational();
        return reviewedCanaryService.plan(planId)
                .flatMap(plan -> reviewedCanaryService.execute(
                        exposure(plan, exposureId, stableSubjectKey),
                        baselineOperation,
                        candidateOperation,
                        qualityBasisPoints,
                        criticalIncident));
    }

    public Mono<MonitoringResult> monitorCanary(UUID planId, UUID monitoringId) {
        ensureCanaryOperational();
        return reviewedCanaryService.monitor(new MonitorCommand(
                monitoringId, planId, Instant.now()));
    }

    public Mono<EmergencyStopResult> emergencyStopCanary(EmergencyStopClaim requested) {
        ensureCanaryOperational();
        return trustedIdentity().flatMap(identity -> reviewedCanaryService.issueEmergencyStop(
                requested,
                identitySubject(identity),
                identity.authorities(),
                Instant.now()));
    }

    public Mono<EmergencyStopResult> emergencyStopCanary(
            UUID stopId,
            EmergencyTarget target,
            String reason
    ) {
        String safeReason = firstNonBlank(reason, "Аварийное отключение пробного запуска");
        Instant now = Instant.now();
        EmergencyStopClaim request = new EmergencyStopClaim(
                Objects.requireNonNull(stopId, "stopId"),
                Objects.requireNonNull(target, "target"),
                EmergencyAuthorityRole.ORCHESTRATION_ADMIN,
                "server-resolved-admin",
                new SanitizedText(
                        safeReason,
                        AgentLearningEvaluationIntegrity.sha256("requested-reason:" + safeReason)),
                now,
                "server-will-issue-receipt",
                AgentLearningEvaluationIntegrity.sha256("pending-emergency-receipt:" + stopId),
                AgentLearningEvaluationIntegrity.sha256("pending-emergency-payload:" + stopId));
        return emergencyStopCanary(request);
    }

    private Mono<Void> markReviewedCanary(
            AgentLearningCandidate candidate,
            CanaryPlan plan,
            String ownerSubject
    ) {
        candidate.setStatus(AgentLearningCandidateStatus.CANARY.name());
        candidate.setPromotedRef("canary-plan:" + plan.planId());
        candidate.setRollbackRef(plan.evaluation().baselineVersionRef());
        candidate.setDecidedAt(plan.createdAt());
        candidate.setDecidedBy(ownerSubject);
        candidate.setDecisionReason("Started reviewed canary rollout");
        return candidateService.save(candidate)
                .flatMap(saved -> candidateService.audit(
                        saved.getId(),
                        plan.evaluation().evaluationId(),
                        "reviewed_canary_started",
                        ownerSubject,
                        Map.of(
                                "planId", plan.planId().toString(),
                                "planHash", plan.planHash(),
                                "baselineVersionRef", plan.evaluation().baselineVersionRef(),
                                "candidateVersionRef", plan.candidate().versionRef())))
                .doOnNext(ignored -> metrics.promotion(type(candidate), AgentLearningPromotionMode.CANARY))
                .then();
    }

    private ExposureCommand exposure(CanaryPlan plan, UUID exposureId, String stableSubjectKey) {
        String subjectHash = AgentLearningEvaluationIntegrity.sha256(
                "reviewed-canary-subject:" + firstNonBlank(stableSubjectKey, "unknown"));
        return new ExposureCommand(
                Objects.requireNonNull(exposureId, "exposureId"),
                plan.planId(),
                plan.scope(),
                subjectHash,
                Instant.now());
    }

    private Mono<RequestIdentity> trustedIdentity() {
        if (securityContextAccessor == null) {
            return Mono.error(new IllegalStateException("Trusted security context is unavailable"));
        }
        return securityContextAccessor.getCurrentTrustedIdentity()
                .switchIfEmpty(Mono.error(new AccessDeniedException(
                        "Для управления пробным запуском нужна доверенная серверная личность")));
    }

    private String identitySubject(RequestIdentity identity) {
        return firstNonBlank(identity.userId(), identity.username());
    }

    private void ensureCanaryOperational() {
        if (reviewedCanaryService == null || skillCanaryExecutor == null) {
            throw new IllegalStateException("Reviewed canary service is unavailable");
        }
    }

    private Mono<AgentLearningPromotionResult> canary(AgentLearningCandidate candidate, AgentLearningPromotionRequest request) {
        if (!properties.isCanaryEnabled()) {
            return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Agent learning canary rollout is disabled"));
        }
        candidate.setStatus(AgentLearningCandidateStatus.CANARY.name());
        candidate.setPromotedRef("canary:" + candidate.getId());
        candidate.setRollbackRef(candidate.getRollbackRef() == null ? "candidate:" + candidate.getId() : candidate.getRollbackRef());
        candidate.setDecidedAt(Instant.now());
        candidate.setDecidedBy(actor(request));
        candidate.setDecisionReason(reason(request, "Started canary rollout"));
        return candidateService.save(candidate)
                .flatMap(saved -> candidateService.audit(
                                saved.getId(),
                                null,
                                "candidate_canary_started",
                                actor(request),
                                Map.of("promotedRef", saved.getPromotedRef(), "reason", reason(request, "canary"))
                        )
                        .map(event -> result(saved, event.getId())))
                .doOnNext(ignored -> metrics.promotion(type(candidate), AgentLearningPromotionMode.CANARY));
    }

    private Mono<AgentLearningPromotionResult> dryRun(AgentLearningCandidate candidate, AgentLearningPromotionRequest request) {
        return candidateService.audit(
                        candidate.getId(),
                        null,
                        "candidate_dry_run",
                        actor(request),
                        Map.of(
                                "candidateType", type(candidate).name(),
                                "reason", reason(request, "dry-run")
                        )
                )
                .map(event -> new AgentLearningPromotionResult(
                        candidate.getId(),
                        status(candidate),
                        "dry-run:" + candidate.getId(),
                        candidate.getRollbackRef(),
                        event.getId(),
                        Instant.now()
                ))
                .doOnNext(ignored -> metrics.promotion(type(candidate), AgentLearningPromotionMode.DRY_RUN));
    }

    private Mono<AgentLearningPromotionResult> promoteNow(AgentLearningCandidate candidate, AgentLearningPromotionRequest request) {
        AgentLearningCandidateType type = type(candidate);
        Mono<PromotionRefs> sideEffect = switch (type) {
            case SKILL_PATCH -> promoteSkillPatch(candidate);
            case MEMORY_ENTRY -> promoteMemoryEntry(candidate);
            case TEST_MATRIX_UPDATE, PROMPT_PATCH, MODE_POLICY_TUNING -> Mono.just(new PromotionRefs(
                    "candidate:" + candidate.getId(),
                    "manual-review:" + candidate.getId(),
                    Map.of()
            ));
        };
        return sideEffect.flatMap(refs -> {
            candidate.setStatus(AgentLearningCandidateStatus.PROMOTED.name());
            candidate.setPromotedRef(refs.promotedRef());
            candidate.setRollbackRef(refs.rollbackRef());
            candidate.setDecidedAt(Instant.now());
            candidate.setDecidedBy(actor(request));
            candidate.setDecisionReason(reason(request, "Promoted learning candidate"));
            return candidateService.save(candidate)
                    .flatMap(saved -> candidateService.audit(
                                    saved.getId(),
                                    null,
                                    "candidate_promoted",
                                    actor(request),
                                    promotionAuditDetails(saved, refs, reason(request, "promotion"))
                            )
                            .map(event -> result(saved, event.getId())));
        }).doOnNext(ignored -> metrics.promotion(type, AgentLearningPromotionMode.PROMOTE));
    }

    private Mono<PromotionRefs> promoteSkillPatch(AgentLearningCandidate candidate) {
        Map<String, Object> patch = safeMap(candidateService.patch(candidate));
        Map<String, Object> risk = safeMap(candidateService.risk(candidate));
        UUID skillId = skillId(candidate, patch);
        String proposedSkillMd = firstText(patch, "proposedSkillMd", "skillMd", "content", "markdown");
        if (skillId == null || proposedSkillMd == null || proposedSkillMd.isBlank()) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "SKILL_PATCH requires skillId and proposedSkillMd"));
        }
        return skillService.getSkill(skillId)
                .flatMap(detail -> validateSkillPatchPromotion(candidate, patch, risk, skillId, proposedSkillMd, detail)
                        .flatMap(validation -> {
                            UUID rollbackVersion = detail.currentVersion().id();
                            return skillService.createVersion(
                                    skillId,
                                    new CreateSkillVersionRequest(
                                            proposedSkillMd,
                                            List.of(),
                                            "Agent Learning candidate " + candidate.getId()
                                    )
                            )
                            .map(updated -> {
                                UUID promotedVersion = updated.currentVersion() == null ? null : updated.currentVersion().id();
                                return new PromotionRefs(
                                        promotedVersion == null ? "skill:" + skillId : "skillVersion:" + promotedVersion,
                                        "skillVersion:" + rollbackVersion,
                                        skillPromotionDetails(candidate, validation, skillId, rollbackVersion, promotedVersion)
                                );
                            });
                        }));
    }

    private Mono<SkillPatchPromotionValidation> validateSkillPatchPromotion(
            AgentLearningCandidate candidate,
            Map<String, Object> patch,
            Map<String, Object> risk,
            UUID skillId,
            String proposedSkillMd,
            SkillDetailResponse detail
    ) {
        if (detail == null || detail.currentVersion() == null || detail.currentVersion().id() == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "SKILL_PATCH requires rollback baseline version"));
        }
        UUID rollbackVersion = detail.currentVersion().id();
        UUID baselineVersion = baselineVersionId(patch);
        if (baselineVersion == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "SKILL_PATCH requires baselineVersionRef or baseVersionId"));
        }
        if (!rollbackVersion.equals(baselineVersion)) {
            return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "SKILL_PATCH baseline version is stale"));
        }

        SkillPatchPromotionContext context = skillPatchContext(candidate, patch, risk, proposedSkillMd);
        validateSkillScope(candidate, patch, risk, context);
        SkillSafetyAssessment safety = skillSafetyChecker.assess(proposedSkillMd, context.evidence());
        if (safety == null || !safety.safeToPropose()) {
            List<String> blockers = safety == null ? List.of("missing_safety_assessment") : safety.blockers();
            return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "SKILL_PATCH blocked by safety: " + String.join(",", blockers)));
        }
        return skillDuplicateDetector.assess(context.candidate())
                .flatMap(duplicates -> {
                    validateDuplicateRisk(skillId, duplicates);
                    SkillQualityScore quality = skillQualityScorer.score(context.candidate(), safety, duplicates);
                    validateQuality(quality);
                    return Mono.just(new SkillPatchPromotionValidation(context, safety, duplicates, quality));
                });
    }

    private void validateSkillScope(
            AgentLearningCandidate candidate,
            Map<String, Object> patch,
            Map<String, Object> risk,
            SkillPatchPromotionContext context
    ) {
        String runtimeModeId = trimToNull(candidate.getRuntimeModeId());
        if (runtimeModeId == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SKILL_PATCH requires runtimeModeId");
        }
        String normalizedRuntimeMode = runtimeModeId.toUpperCase(Locale.ROOT);
        if (context.proposedScope().allowedRuntimeModes().isEmpty()
                || !context.proposedScope().allowedRuntimeModes().contains(normalizedRuntimeMode)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SKILL_PATCH allowedRuntimeModes does not include candidate runtimeModeId");
        }
        if (truthy(firstValue(patch, risk, "scopeExpansion")) || !context.proposedScope().isWithin(context.evidence().sourceScope())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SKILL_PATCH scope expansion is not allowed");
        }
    }

    private void validateDuplicateRisk(UUID skillId, SkillDuplicateAssessment duplicates) {
        if (duplicates == null || duplicates.level() == DuplicateRiskLevel.NONE || duplicates.level() == DuplicateRiskLevel.THEMATIC) {
            return;
        }
        if (duplicates.targetSkillId() != null && duplicates.targetSkillId().equals(skillId)) {
            return;
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "SKILL_PATCH duplicate risk is not acceptable: " + duplicates.level());
    }

    private void validateQuality(SkillQualityScore quality) {
        if (quality == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SKILL_PATCH quality score is missing");
        }
        if (quality.safety() < skillCuratorProperties.getMandatoryReviewSafetyThreshold()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SKILL_PATCH quality safety score is below threshold");
        }
        if (quality.evidenceStrength() < skillCuratorProperties.getReadyEvidenceThreshold()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SKILL_PATCH evidence strength is below threshold");
        }
        if (quality.overall() < skillCuratorProperties.getReadyOverallThreshold()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SKILL_PATCH quality score is below threshold");
        }
    }

    private SkillPatchPromotionContext skillPatchContext(
            AgentLearningCandidate candidate,
            Map<String, Object> patch,
            Map<String, Object> risk,
            String proposedSkillMd
    ) {
        SkillScope sourceScope = skillScope(candidate, patch, risk, "sourceScope", false);
        SkillScope proposedScope = skillScope(candidate, patch, risk, "proposedScope", true);
        SkillEvidence evidence = new SkillEvidence(
                candidate.getSourceTrajectoryId(),
                candidate.getSessionId(),
                firstUuid(patch, risk, "sourceTaskId", "taskId"),
                evidenceRefs(candidate, patch),
                stringList(firstValue(patch, risk, "eventNames")),
                firstNonBlank(candidate.getRationale(), candidate.getSummary(), "Learning skill patch candidate " + shortId(candidate.getId())),
                sourceScope,
                candidate.getCreatedAt() == null ? Instant.now() : candidate.getCreatedAt()
        );
        AgentSkillCandidate skillCandidate = new AgentSkillCandidate(
                candidate.getId(),
                title(candidate, patch),
                firstNonBlank(candidate.getSummary(), "Learning skill patch candidate " + shortId(candidate.getId())),
                proposedSkillMd,
                CandidateSource.RUNTIME_TRAJECTORY,
                CandidateStatus.EXTRACTED,
                proposedScope,
                evidence,
                null,
                null,
                SkillQualityScore.emptyDraft("learning_promotion_pending"),
                Map.of(
                        "source", "agent_learning_promotion",
                        "candidateId", candidate.getId() == null ? "" : candidate.getId().toString(),
                        "targetRef", nullToEmpty(candidate.getTargetRef())
                ),
                candidate.getCreatedAt() == null ? Instant.now() : candidate.getCreatedAt(),
                Instant.now()
        );
        return new SkillPatchPromotionContext(skillCandidate, proposedScope, evidence);
    }

    private SkillScope skillScope(
            AgentLearningCandidate candidate,
            Map<String, Object> patch,
            Map<String, Object> risk,
            String nestedKey,
            boolean proposed
    ) {
        Map<String, Object> nested = firstMap(patch, risk, nestedKey);
        Set<String> runtimeModes = stringSet(firstPresent(
                nested.get("allowedRuntimeModes"),
                nested.get("runtimeModes"),
                proposed ? firstValue(patch, risk, "allowedRuntimeModes") : null,
                proposed ? firstValue(patch, risk, "runtimeModes") : null,
                candidate.getRuntimeModeId()
        ));
        Set<String> agentIds = new LinkedHashSet<>(stringSet(firstPresent(
                nested.get("agentIds"),
                proposed ? firstValue(patch, risk, "agentIds") : null
        )));
        if (agentIds.isEmpty() && candidate.getSourceAgent() != null && !candidate.getSourceAgent().isBlank()) {
            agentIds.add(candidate.getSourceAgent());
        }
        Set<String> tags = stringSet(firstPresent(nested.get("tags"), proposed ? firstValue(patch, risk, "tags") : null));
        String projectId = firstNonBlankRaw(
                firstText(nested, "projectId"),
                candidate.getProjectId() == null ? null : candidate.getProjectId().toString()
        );
        String domain = firstNonBlankRaw(
                firstText(nested, "domain"),
                firstText(patch, "domain"),
                firstText(risk, "domain"),
                "agent-runtime"
        );
        boolean global = truthy(firstPresent(nested.get("global"), nested.get("globalScope")))
                || proposed && truthy(firstValue(patch, risk, "globalScope"));
        return new SkillScope(projectId, domain, agentIds, tags, runtimeModes, global);
    }

    private Mono<PromotionRefs> promoteMemoryEntry(AgentLearningCandidate candidate) {
        Map<String, Object> patch = safeMap(candidateService.patch(candidate));
        Map<String, Object> risk = safeMap(candidateService.risk(candidate));
        String content = firstText(patch, "content", "memory", "text", "value", "summary");
        if (content == null || content.isBlank()) {
            content = candidate.getSummary();
        }
        String safeContent = AgentRuntimeRedactor.redactText(content);
        return experienceMemoryService.create(memoryRequest(candidate, patch, risk, safeContent))
                .flatMap(record -> indexSessionMemory(candidate, record.getId(), safeContent)
                        .thenReturn(new PromotionRefs(
                                "experience:" + record.getId(),
                                "experience:" + record.getId(),
                                Map.of("experienceRecordId", record.getId() == null ? "" : record.getId().toString())
                        )));
    }

    private Mono<Void> rollbackSideEffect(AgentLearningCandidate candidate, AgentLearningPromotionRequest request) {
        String rollbackRef = candidate.getRollbackRef();
        if (rollbackRef != null && (rollbackRef.startsWith("skillVersion:")
                || rollbackRef.startsWith("skill-version://"))) {
            UUID skillId = skillId(candidate, safeMap(candidateService.patch(candidate)));
            String versionValue = rollbackRef.startsWith("skillVersion:")
                    ? rollbackRef.substring("skillVersion:".length())
                    : rollbackRef.substring("skill-version://".length());
            UUID versionId = parseUuid(versionValue);
            if (skillId != null && versionId != null) {
                return databaseClient.sql("""
                                UPDATE skills
                                SET current_version_id = :versionId,
                                    updated_by = 'agent-learning',
                                    updated_at = NOW()
                                WHERE id = :skillId
                                """)
                        .bind("skillId", skillId)
                        .bind("versionId", versionId)
                        .fetch()
                        .rowsUpdated()
                        .then();
            }
        }
        if (type(candidate) == AgentLearningCandidateType.MEMORY_ENTRY) {
            Mono<Void> archiveExperience = archiveExperienceMemory(candidate, request);
            return archiveExperience.then(sessionMemoryVectorService.removeCuratedMemory(candidate.getId())
                    .onErrorResume(ignored -> Mono.empty()));
        }
        return Mono.empty();
    }

    private AgentExperienceCreateRequest memoryRequest(
            AgentLearningCandidate candidate,
            Map<String, Object> patch,
            Map<String, Object> risk,
            String safeContent
    ) {
        boolean globalScope = truthy(firstValue(patch, risk, "globalScope"));
        String runtimeModeId = nullToEmpty(candidate.getRuntimeModeId());
        ExperienceStatus status = AgentLearningGateVerdict.PASSED.name().equals(candidate.getGateVerdict())
                && !runtimeModeId.isBlank()
                && !globalScope
                ? ExperienceStatus.ACTIVE
                : ExperienceStatus.REVIEW_REQUIRED;
        List<String> evidenceRefs = evidenceRefs(candidate, patch);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("source", "agent_learning_promotion");
        metadata.put("candidateId", nullToEmpty(candidate.getId() == null ? null : candidate.getId().toString()));
        metadata.put("candidateType", nullToEmpty(candidate.getCandidateType()));
        metadata.put("targetRef", nullToEmpty(candidate.getTargetRef()));
        metadata.put("runtimeModeId", runtimeModeId);
        metadata.put("runtimeModeFingerprint", nullToEmpty(firstText(risk, "runtimeModeFingerprint", "modeFingerprint")));
        metadata.put("gateVerdict", nullToEmpty(candidate.getGateVerdict()));
        metadata.put("risk", risk);
        return new AgentExperienceCreateRequest(
                memoryType(candidate, patch, risk),
                status,
                title(candidate, patch),
                firstNonBlank(candidate.getSummary(), safeContent, "Learning memory candidate " + shortId(candidate.getId())),
                firstNonBlank(firstText(patch, "lesson", "content", "memory", "text", "summary"), candidate.getRationale(), safeContent),
                applicability(candidate, patch),
                constraints(patch, risk),
                candidate.getTenantId(),
                candidate.getProjectId() == null ? null : candidate.getProjectId().toString(),
                firstNonBlank(firstText(patch, "repository", "repo"), firstText(risk, "repository", "repo"), "qa-agent-platform"),
                firstNonBlank(firstText(patch, "domain"), firstText(risk, "domain"), "agent-runtime"),
                agentIds(candidate, patch),
                runtimeModeId.isBlank() ? List.of() : List.of(runtimeModeId),
                globalScope,
                candidate.getSourceTrajectoryId(),
                firstUuid(patch, risk, "sourceTaskId", "taskId"),
                candidate.getSessionId(),
                evidenceRefs,
                stringList(patch.get("codeRefs")),
                stringList(patch.get("testRefs")),
                firstNonBlank(firstText(patch, "redactedExcerpt", "excerpt"), candidate.getRationale(), safeContent),
                tags(candidate, patch, risk),
                metadata,
                candidate.getCreatedAt() == null ? Instant.now() : candidate.getCreatedAt(),
                null
        );
    }

    private Mono<Void> indexSessionMemory(AgentLearningCandidate candidate, UUID recordId, String safeContent) {
        if (candidate.getSessionId() == null) {
            return Mono.empty();
        }
        return sessionMemoryVectorService.indexCuratedMemory(
                        candidate.getSessionId(),
                        candidate.getId(),
                        safeContent,
                        Map.of(
                                "source", "agent_learning_candidate",
                                "experienceRecordId", recordId == null ? "" : recordId.toString(),
                                "targetRef", nullToEmpty(candidate.getTargetRef()),
                                "runtimeModeId", nullToEmpty(candidate.getRuntimeModeId())
                        )
                )
                .onErrorResume(ignored -> Mono.empty());
    }

    private Mono<Void> archiveExperienceMemory(AgentLearningCandidate candidate, AgentLearningPromotionRequest request) {
        UUID recordId = experienceRecordId(candidate);
        if (recordId == null) {
            return Mono.empty();
        }
        return experienceMemoryService.archive(recordId, actor(request), reason(request, "Rolled back learning memory"))
                .then();
    }

    private Mono<Void> requirePromotable(AgentLearningCandidate candidate) {
        if (Boolean.TRUE.equals(candidate.getExcludedFromLearning())) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Candidate is excluded by orchestration integrity audit"
            ));
        }
        if (candidate.getEvidencePackageId() == null
                || candidate.getEvidencePackageHash() == null
                || !candidate.getEvidencePackageHash().matches("[0-9a-f]{64}")
                || !"VERIFIED_IMMUTABLE_EVIDENCE".equals(candidate.getIntegrityStatus())) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Candidate has no verified immutable evidence package"
            ));
        }
        AgentLearningCandidateStatus status = status(candidate);
        if (status == AgentLearningCandidateStatus.BLOCKED
                || !AgentLearningGateVerdict.PASSED.name().equals(candidate.getGateVerdict())) {
            return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Candidate is blocked by learning gate"));
        }
        if (status != AgentLearningCandidateStatus.EVALUATED && status != AgentLearningCandidateStatus.CANARY) {
            return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Candidate must be evaluated before promotion"));
        }
        return Mono.empty();
    }

    private Mono<Void> requireEligibleEvidenceProvenance(AgentLearningCandidate candidate) {
        Map<String, Object> patch = safeMap(candidateService.patch(candidate));
        if (!"post_run_review".equals(firstText(patch, "source"))) {
            return Mono.empty();
        }
        String provenance = firstText(patch, "evidenceProvenance");
        boolean eligible = truthy(patch.get("productionLearningEligible"));
        if (!eligible || !"REAL".equals(provenance)) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Post-run evidence provenance does not permit production learning promotion"
            ));
        }
        return Mono.empty();
    }

    private Mono<Void> requireEvaluation(AgentLearningCandidate candidate) {
        if (!properties.isEvaluationRequiredForPromotion()) {
            return Mono.empty();
        }
        return evaluationService.latest(candidate.getId())
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Evaluation is required before promotion")))
                .flatMap(run -> {
                    AgentLearningGateVerdict verdict = gateVerdict(run.getGateVerdict());
                    if (verdict != AgentLearningGateVerdict.PASSED) {
                        return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Evaluation gate does not permit promotion: " + verdict));
                    }
                    if (!AgentLearningEvaluationIntegrity.isPositivePromotionProof(candidate, run)) {
                        return Mono.error(new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "Evaluation result is not a positive proof for the frozen candidate and evaluation set"
                        ));
                    }
                    return Mono.empty();
                });
    }

    private Mono<Void> requireManualApproval(AgentLearningCandidate candidate, AgentLearningPromotionRequest request) {
        AgentLearningCandidateType type = type(candidate);
        if (type != AgentLearningCandidateType.SKILL_PATCH && type != AgentLearningCandidateType.MODE_POLICY_TUNING) {
            return Mono.empty();
        }
        if (request == null || request.actor() == null || request.actor().isBlank()
                || request.reason() == null || request.reason().isBlank()) {
            return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Manual approval actor and reason are required for skill or policy promotion"));
        }
        return Mono.empty();
    }

    private UUID skillId(AgentLearningCandidate candidate, Map<String, Object> patch) {
        String explicit = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                firstText(patch, "skillId", "targetSkillId", "id"),
                candidate.getTargetRef()
        );
        return parseUuid(explicit);
    }

    private String firstText(Map<String, Object> source, String... keys) {
        if (source == null || source.isEmpty()) {
            return null;
        }
        for (String key : keys) {
            String value = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(source.get(key));
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private Object firstValue(Map<String, Object> first, Map<String, Object> second, String key) {
        Object value = first == null ? null : first.get(key);
        return value == null && second != null ? second.get(key) : value;
    }

    private Object firstPresent(Object... values) {
        if (values == null) {
            return null;
        }
        for (Object value : values) {
            if (value == null) {
                continue;
            }
            if (value instanceof String text && text.isBlank()) {
                continue;
            }
            if (value instanceof Iterable<?> iterable && !iterable.iterator().hasNext()) {
                continue;
            }
            return value;
        }
        return null;
    }

    private Map<String, Object> firstMap(Map<String, Object> first, Map<String, Object> second, String key) {
        Object value = firstValue(first, second, key);
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((itemKey, itemValue) -> {
            if (itemKey != null) {
                result.put(itemKey.toString(), itemValue);
            }
        });
        return result;
    }

    private UUID baselineVersionId(Map<String, Object> patch) {
        String value = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                firstText(patch, "baseVersionId", "targetSkillVersionId"),
                versionRefValue(firstText(patch, "baselineVersionRef"))
        );
        return parseUuid(value);
    }

    private String versionRefValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.startsWith("skillVersion:") ? trimmed.substring("skillVersion:".length()) : trimmed;
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return AgentRuntimeRedactor.redactText(value.trim());
            }
        }
        return "";
    }

    private String firstNonBlankRaw(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }

    private Map<String, Object> promotionAuditDetails(AgentLearningCandidate candidate, PromotionRefs refs, String reason) {
        Map<String, Object> result = new LinkedHashMap<>(refs.details());
        result.put("promotedRef", nullToEmpty(candidate.getPromotedRef()));
        result.put("rollbackRef", nullToEmpty(candidate.getRollbackRef()));
        result.put("reason", nullToEmpty(reason));
        return result;
    }

    private Map<String, Object> skillPromotionDetails(
            AgentLearningCandidate candidate,
            SkillPatchPromotionValidation validation,
            UUID skillId,
            UUID rollbackVersion,
            UUID promotedVersion
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("skillId", skillId.toString());
        details.put("oldVersion", rollbackVersion.toString());
        details.put("newVersion", promotedVersion == null ? "" : promotedVersion.toString());
        details.put("evidenceRefs", validation.context().evidence().evidenceRefs());
        details.put("allowedRuntimeModes", validation.context().proposedScope().allowedRuntimeModes());
        details.put("runtimeModeId", nullToEmpty(candidate.getRuntimeModeId()));
        details.put("safetyVerdict", validation.safety().verdict());
        details.put("duplicateRisk", validation.duplicates() == null ? DuplicateRiskLevel.NONE.name() : validation.duplicates().level().name());
        details.put("qualityOverall", validation.quality().overall());
        details.put("qualityEvidenceStrength", validation.quality().evidenceStrength());
        return details;
    }

    private AgentLearningPromotionRequest safe(AgentLearningPromotionRequest request) {
        if (request == null) {
            return new AgentLearningPromotionRequest("agent-learning", "", AgentLearningPromotionMode.PROMOTE);
        }
        return request;
    }

    private AgentLearningPromotionResult result(AgentLearningCandidate candidate, UUID auditEventId) {
        return new AgentLearningPromotionResult(
                candidate.getId(),
                status(candidate),
                candidate.getPromotedRef(),
                candidate.getRollbackRef(),
                auditEventId,
                candidate.getDecidedAt() == null ? Instant.now() : candidate.getDecidedAt()
        );
    }

    private AgentLearningCandidateStatus status(AgentLearningCandidate candidate) {
        try {
            return AgentLearningCandidateStatus.valueOf(candidate.getStatus());
        } catch (IllegalArgumentException | NullPointerException ignored) {
            return AgentLearningCandidateStatus.DRAFT;
        }
    }

    private AgentLearningCandidateType type(AgentLearningCandidate candidate) {
        try {
            return AgentLearningCandidateType.valueOf(candidate.getCandidateType());
        } catch (IllegalArgumentException | NullPointerException ignored) {
            return AgentLearningCandidateType.MEMORY_ENTRY;
        }
    }

    private AgentLearningGateVerdict gateVerdict(String value) {
        try {
            return AgentLearningGateVerdict.valueOf(value);
        } catch (IllegalArgumentException | NullPointerException ignored) {
            return AgentLearningGateVerdict.NEEDS_REVIEW;
        }
    }

    private UUID parseUuid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.startsWith("skill:") ? value.substring("skill:".length()) : value;
        try {
            return UUID.fromString(normalized.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private UUID firstUuid(Map<String, Object> first, Map<String, Object> second, String... keys) {
        String value = firstText(first, keys);
        if (value == null || value.isBlank()) {
            value = firstText(second, keys);
        }
        return parseUuid(value);
    }

    private UUID experienceRecordId(AgentLearningCandidate candidate) {
        UUID fromPromoted = refUuid(candidate.getPromotedRef(), "experience:");
        if (fromPromoted != null) {
            return fromPromoted;
        }
        return refUuid(candidate.getRollbackRef(), "experience:");
    }

    private UUID refUuid(String ref, String prefix) {
        if (ref == null || prefix == null || !ref.startsWith(prefix)) {
            return null;
        }
        return parseUuid(ref.substring(prefix.length()));
    }

    private ExperienceType memoryType(AgentLearningCandidate candidate, Map<String, Object> patch, Map<String, Object> risk) {
        String combined = (candidate == null ? "" : nullToEmpty(candidate.getSummary()) + " " + nullToEmpty(candidate.getRationale()))
                + " " + patch
                + " " + risk;
        String normalized = combined.toLowerCase(Locale.ROOT);
        if (normalized.contains("failed") || normalized.contains("failure") || normalized.contains("tool_failure")
                || normalized.contains("denied") || normalized.contains("blocked") || normalized.contains("error")) {
            return ExperienceType.FAILURE_LESSON;
        }
        return ExperienceType.SUCCESS_PATTERN;
    }

    private String title(AgentLearningCandidate candidate, Map<String, Object> patch) {
        String title = firstNonBlank(
                firstText(patch, "title"),
                candidate == null ? null : candidate.getSummary(),
                "Learning memory candidate " + shortId(candidate == null ? null : candidate.getId())
        );
        return title.length() <= 160 ? title : title.substring(0, 160).trim();
    }

    private List<String> applicability(AgentLearningCandidate candidate, Map<String, Object> patch) {
        List<String> values = new ArrayList<>(stringList(patch.get("applicability")));
        if (candidate != null && candidate.getRuntimeModeId() != null && !candidate.getRuntimeModeId().isBlank()) {
            values.add("runtimeMode:" + candidate.getRuntimeModeId());
        }
        if (candidate != null && candidate.getTargetRef() != null && !candidate.getTargetRef().isBlank()) {
            values.add("targetRef:" + candidate.getTargetRef());
        }
        return values.isEmpty() ? List.of("agent-runtime") : values.stream().map(AgentRuntimeRedactor::redactText).toList();
    }

    private List<String> constraints(Map<String, Object> patch, Map<String, Object> risk) {
        List<String> values = new ArrayList<>(stringList(patch.get("constraints")));
        values.add("Use as evidence context only");
        values.add("Does not change runtime policy, permissions or approval requirements");
        values.add("Requires matching runtime mode and scope");
        if (truthy(firstValue(patch, risk, "scopeExpansion"))) {
            values.add("Scope expansion requires manual review");
        }
        return values.stream().map(AgentRuntimeRedactor::redactText).toList();
    }

    private List<String> agentIds(AgentLearningCandidate candidate, Map<String, Object> patch) {
        List<String> values = new ArrayList<>(stringList(patch.get("agentIds")));
        if (values.isEmpty() && candidate != null && candidate.getSourceAgent() != null && !candidate.getSourceAgent().isBlank()) {
            values.add(candidate.getSourceAgent());
        }
        return values.stream().map(AgentRuntimeRedactor::redactText).toList();
    }

    private List<String> evidenceRefs(AgentLearningCandidate candidate, Map<String, Object> patch) {
        List<String> values = new ArrayList<>(stringList(patch.get("evidenceRefs")));
        if (candidate != null && candidate.getSourceTrajectoryId() != null) {
            String trajectoryRef = "trajectory:" + candidate.getSourceTrajectoryId();
            if (!values.contains(trajectoryRef)) {
                values.add(trajectoryRef);
            }
        }
        return values.stream().map(AgentRuntimeRedactor::redactText).toList();
    }

    private List<String> tags(AgentLearningCandidate candidate, Map<String, Object> patch, Map<String, Object> risk) {
        List<String> values = new ArrayList<>(stringList(patch.get("tags")));
        values.add("learning");
        values.add("agent-learning");
        if (candidate != null && candidate.getCandidateType() != null) {
            values.add(candidate.getCandidateType().toLowerCase(Locale.ROOT));
        }
        if (candidate != null && candidate.getRuntimeModeId() != null && !candidate.getRuntimeModeId().isBlank()) {
            values.add(candidate.getRuntimeModeId());
        }
        if (memoryType(candidate, patch, risk) == ExperienceType.FAILURE_LESSON) {
            values.add("failure");
        } else {
            values.add("success");
        }
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(AgentRuntimeRedactor::redactText)
                .distinct()
                .toList();
    }

    private List<String> stringList(Object value) {
        if (value instanceof Iterable<?> iterable) {
            List<String> result = new ArrayList<>();
            for (Object item : iterable) {
                String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(item);
                if (text != null && !text.isBlank()) {
                    result.add(text.trim());
                }
            }
            return result;
        }
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        return text == null || text.isBlank() ? List.of() : List.of(text.trim());
    }

    private Set<String> stringSet(Object value) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String item : stringList(value)) {
            String trimmed = trimToNull(item);
            if (trimmed != null) {
                result.add(trimmed);
            }
        }
        return result;
    }

    private boolean truthy(Object value) {
        return value instanceof Boolean bool && bool
                || value instanceof String text && Boolean.parseBoolean(text.trim());
    }

    private Map<String, Object> safeMap(Map<String, Object> source) {
        return source == null ? Map.of() : source;
    }

    private String shortId(UUID id) {
        if (id == null) {
            return "unknown";
        }
        String value = id.toString();
        return value.length() <= 8 ? value : value.substring(0, 8);
    }

    private String actor(AgentLearningPromotionRequest request) {
        return request.actor() == null || request.actor().isBlank() ? "agent-learning" : AgentRuntimeRedactor.redactText(request.actor().trim());
    }

    private String reason(AgentLearningPromotionRequest request, String fallback) {
        return request.reason() == null || request.reason().isBlank() ? fallback : AgentRuntimeRedactor.redactText(request.reason().trim());
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private void ensureEnabled() {
        if (!properties.isEnabled()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent learning is disabled");
        }
    }

    /**
     * Хранит компактный набор данных Promotion Refs, передаваемый внутри контура обучения agent runtime.
     */
    private record PromotionRefs(String promotedRef, String rollbackRef, Map<String, Object> details) {
        private PromotionRefs {
            details = details == null ? Map.of() : Map.copyOf(details);
        }
    }

    /**
     * Хранит компактный набор данных Skill Patch Promotion Context, передаваемый внутри контура обучения agent runtime.
     */
    private record SkillPatchPromotionContext(
            AgentSkillCandidate candidate,
            SkillScope proposedScope,
            SkillEvidence evidence
    ) {
    }

    /**
     * Хранит компактный набор данных Skill Patch Promotion Validation, передаваемый внутри контура обучения agent runtime.
     */
    private record SkillPatchPromotionValidation(
            SkillPatchPromotionContext context,
            SkillSafetyAssessment safety,
            SkillDuplicateAssessment duplicates,
            SkillQualityScore quality
    ) {
    }
}
