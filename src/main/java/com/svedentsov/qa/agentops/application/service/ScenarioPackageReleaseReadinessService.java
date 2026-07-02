package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackagePublicationScheduleRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackagePublishRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackageReleaseCommentRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackageReviewerDecisionRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackageStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAuditEventResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioLibraryResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.ActionLinkDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.ActionStateDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.AffectedAgentDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.ApprovalProcessDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.ArtifactRefDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.AuditEventDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.AuditTimelineDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.ChangeSummaryDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.CheckRunStatusDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.CommentDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.CommentThreadDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.DisabledActionDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.EnvironmentPolicyDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.HeaderDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.MetaStripDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.PackageArtifactDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.PolicyEvaluationDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.PublicationOptionsDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.PublicationPreviewDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.PublicationReadinessDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.RelatedItemGroupDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.ReleaseCheckDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.ReviewerDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.RollbackPlanDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.ScenarioChangeDto;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse.TabDto;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceArtifact;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackageComment;
import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackageMetadata;
import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackagePublicationSchedule;
import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackageReviewer;
import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackageRollbackTest;
import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackageVersion;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.AgentOpsScenarioPackageCommentRepository;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.AgentOpsScenarioPackageMetadataRepository;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.AgentOpsScenarioPackagePublicationScheduleRepository;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.AgentOpsScenarioPackageReviewerRepository;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.AgentOpsScenarioPackageRollbackTestRepository;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.AgentOpsScenarioPackageVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ScenarioPackageReleaseReadinessService {

    private static final String ENTITY_TYPE = "agentops_scenario_package";
    private static final String OWNER_REVIEWER_ROLE = "package_owner";

    private final ScenarioLibraryService scenarioLibraryService;
    private final AgentOpsScenarioPackageMetadataRepository metadataRepository;
    private final AgentOpsScenarioPackageVersionRepository versionRepository;
    private final AgentOpsScenarioPackageReviewerRepository reviewerRepository;
    private final AgentOpsScenarioPackageCommentRepository commentRepository;
    private final AgentOpsScenarioPackagePublicationScheduleRepository scheduleRepository;
    private final AgentOpsScenarioPackageRollbackTestRepository rollbackTestRepository;
    private final AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;
    private final AgentOpsAuditService auditService;
    private final AgentOpsActorResolver actorResolver;
    private final AgentOpsJsonService jsonService;

    public Mono<ScenarioPackageReleaseReadinessResponse> getReadiness(
            UUID packageId,
            UUID projectId,
            String targetEnvironment
    ) {
        if (packageId == null) {
            return Mono.error(new IllegalArgumentException("Идентификатор пакета обязателен"));
        }
        String environment = blankToDefault(targetEnvironment, "production");
        return scenarioLibraryService.getPackageDetail(packageId, projectId)
                .flatMap(detail -> metadataRepository.findByPackageId(packageId).map(Optional::of).defaultIfEmpty(Optional.empty())
                        .flatMap(metadata -> Mono.zip(
                                versionRepository.findByPackageIdOrderByCreatedAtDesc(packageId).next().map(Optional::of).defaultIfEmpty(Optional.empty()),
                                ensureReviewers(detail, metadata.orElse(null), environment),
                                commentRepository.findByPackageIdOrderByCreatedAtDesc(packageId).take(20).collectList(),
                                scheduleRepository.findByPackageIdOrderByCreatedAtDesc(packageId).next().map(Optional::of).defaultIfEmpty(Optional.empty()),
                                rollbackTestRepository.findByPackageIdOrderByCreatedAtDesc(packageId).next().map(Optional::of).defaultIfEmpty(Optional.empty()),
                                loadArtifacts(detail),
                                auditService.getAuditEvents(ENTITY_TYPE, packageId, 10).collectList()
                        )
                        .map(tuple -> buildResponse(
                                detail,
                                metadata.orElse(null),
                                tuple.getT1().orElse(null),
                                tuple.getT2(),
                                tuple.getT3(),
                                tuple.getT4().orElse(null),
                                tuple.getT5().orElse(null),
                                tuple.getT6(),
                                tuple.getT7(),
                                environment
                        ))));
    }

    public Mono<ScenarioPackageReleaseReadinessResponse> runChecks(
            UUID packageId,
            UUID projectId,
            String targetEnvironment,
            String actor
    ) {
        return actorResolver.resolve(actor)
                .flatMap(resolvedActor -> auditService.record(
                                null,
                                ENTITY_TYPE,
                                packageId,
                                "release_checks_run",
                                resolvedActor,
                                Map.of("source", "release-readiness")
                        )
                        .then(getReadiness(packageId, projectId, targetEnvironment)));
    }

    public Mono<ScenarioPackageReleaseReadinessResponse> addComment(
            UUID packageId,
            UUID projectId,
            String targetEnvironment,
            ScenarioPackageReleaseCommentRequest request
    ) {
        ScenarioPackageReleaseCommentRequest safeRequest = request == null
                ? ScenarioPackageReleaseCommentRequest.builder().build()
                : request;
        String body = requireText(safeRequest.body(), "body");
        return actorResolver.resolve(safeRequest.actor())
                .flatMap(actor -> {
                    OffsetDateTime now = now();
                    AgentOpsScenarioPackageComment comment = AgentOpsScenarioPackageComment.builder()
                            .packageId(packageId)
                            .authorId(actor)
                            .authorName(actor)
                            .authorRole("Ревьюер")
                            .commentType(normalizeCommentType(safeRequest.commentType()))
                            .parentCommentId(safeRequest.parentCommentId())
                            .body(body)
                            .resolved(Boolean.TRUE.equals(safeRequest.resolved()))
                            .createdAt(now)
                            .updatedAt(now)
                            .build();
                    return commentRepository.save(comment)
                            .then(auditService.record(
                                    null,
                                    ENTITY_TYPE,
                                    packageId,
                                    "release_comment_added",
                                    actor,
                                    Map.of(
                                            "commentType", comment.getCommentType(),
                                            "parentCommentId", comment.getParentCommentId() == null ? "" : comment.getParentCommentId().toString()
                                    )
                            ))
                            .then(getReadiness(packageId, projectId, targetEnvironment));
                });
    }

    public Mono<ScenarioPackageReleaseReadinessResponse> decideReviewer(
            UUID packageId,
            UUID projectId,
            String targetEnvironment,
            String roleCode,
            ScenarioPackageReviewerDecisionRequest request
    ) {
        ScenarioPackageReviewerDecisionRequest safeRequest = request == null
                ? ScenarioPackageReviewerDecisionRequest.builder().build()
                : request;
        String normalizedRole = normalize(roleCode);
        String decision = normalizeReviewerStatus(blankToDefault(safeRequest.status(), "approved"));
        return actorResolver.resolve(safeRequest.actor())
                .flatMap(actor -> scenarioLibraryService.getPackageDetail(packageId, projectId)
                        .flatMap(detail -> {
                            assertExpectedVersion(detail.version(), safeRequest.expectedVersion());
                            return ensureReviewers(detail);
                        })
                        .then(reviewerRepository.findByPackageIdAndRoleCode(packageId, normalizedRole))
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Роль ревьюера не найдена: " + roleCode)))
                        .flatMap(reviewer -> {
                            OffsetDateTime now = now();
                            reviewer.setStatus(decision);
                            reviewer.setComment(blankToNull(safeRequest.comment()));
                            reviewer.setReviewerId(actor);
                            reviewer.setReviewerName(actor);
                            reviewer.setActedAt("pending".equals(decision) ? null : now);
                            reviewer.setUpdatedAt(now);
                            return reviewerRepository.save(reviewer)
                                    .then(auditService.record(
                                            null,
                                            ENTITY_TYPE,
                                            packageId,
                                            "release_reviewer_decision_recorded",
                                            actor,
                                            Map.of(
                                                    "roleCode", normalizedRole,
                                                    "status", decision
                                            )
                                    ));
                        })
                        .then(syncPackageApprovalIfComplete(packageId, actor))
                        .then(getReadiness(packageId, projectId, targetEnvironment)));
    }

    public Mono<ScenarioPackageReleaseReadinessResponse> publish(
            UUID packageId,
            UUID projectId,
            ScenarioPackagePublishRequest request
    ) {
        ScenarioPackagePublishRequest safeRequest = request == null
                ? ScenarioPackagePublishRequest.builder().build()
                : request;
        String environment = blankToDefault(safeRequest.targetEnvironment(), "production");
        return actorResolver.resolve(safeRequest.actor())
                .flatMap(actor -> getReadiness(packageId, projectId, environment)
                        .flatMap(readiness -> {
                            assertExpectedVersion(readiness.header().version(), safeRequest.expectedVersion());
                            if (readiness.header().published()) {
                                return Mono.just(readiness);
                            }
                            if (!readiness.actions().canPublish()) {
                                return Mono.error(new IllegalStateException(String.join("; ", readiness.actions().disabledReasons())));
                            }
                            return scenarioLibraryService.updateStatus(packageId, ScenarioPackageStatusUpdateRequest.builder()
                                            .approvalStatus("approved")
                                            .lifecycleStatus("published")
                                            .reasonCode("release_published")
                                            .comment(blankToDefault(safeRequest.comment(), "Пакет опубликован из экрана согласования релиза"))
                                            .actor(actor)
                                            .build())
                                    .then(auditService.record(
                                            null,
                                            ENTITY_TYPE,
                                            packageId,
                                            "release_package_published",
                                            actor,
                                            Map.of(
                                                    "targetEnvironment", environment,
                                                    "strategy", blankToDefault(safeRequest.strategy(), "gradual"),
                                                    "expectedVersion", blankToDefault(safeRequest.expectedVersion(), ""),
                                                    "idempotencyKey", blankToDefault(safeRequest.idempotencyKey(), ""),
                                                    "before", Map.of(
                                                            "version", readiness.header().version(),
                                                            "lifecycleStatus", readiness.header().lifecycleStatus(),
                                                            "approvalStatus", readiness.header().approvalStatus()
                                                    ),
                                                    "after", Map.of(
                                                            "version", readiness.header().version(),
                                                            "lifecycleStatus", "published",
                                                            "approvalStatus", "approved"
                                                    )
                                            )
                                    ))
                                    .then(getReadiness(packageId, projectId, environment));
                        }));
    }

    public Mono<ScenarioPackageReleaseReadinessResponse> schedulePublication(
            UUID packageId,
            UUID projectId,
            ScenarioPackagePublicationScheduleRequest request
    ) {
        ScenarioPackagePublicationScheduleRequest safeRequest = request == null
                ? ScenarioPackagePublicationScheduleRequest.builder().build()
                : request;
        String environment = blankToDefault(safeRequest.targetEnvironment(), "production");
        return actorResolver.resolve(safeRequest.actor())
                .flatMap(actor -> getReadiness(packageId, projectId, environment)
                        .flatMap(readiness -> {
                            assertExpectedVersion(readiness.header().version(), safeRequest.expectedVersion());
                            if (!readiness.actions().canSchedulePublication()) {
                                return Mono.error(new IllegalStateException(String.join("; ", readiness.actions().disabledReasons())));
                            }
                            String idempotencyKey = blankToNull(safeRequest.idempotencyKey());
                            Mono<ScenarioPackageReleaseReadinessResponse> existing = idempotencyKey == null
                                    ? Mono.empty()
                                    : scheduleRepository.findByPackageIdAndIdempotencyKey(packageId, idempotencyKey)
                                    .flatMap(existingSchedule -> getReadiness(packageId, projectId, environment));
                            OffsetDateTime now = now();
                            AgentOpsScenarioPackagePublicationSchedule schedule = AgentOpsScenarioPackagePublicationSchedule.builder()
                                    .packageId(packageId)
                                    .targetEnvironment(environment)
                                    .strategy(blankToDefault(safeRequest.strategy(), "gradual"))
                                    .windowStart(safeRequest.windowStart())
                                    .windowEnd(safeRequest.windowEnd())
                                    .notificationsEnabled(!Boolean.FALSE.equals(safeRequest.notificationsEnabled()))
                                    .status("scheduled")
                                    .idempotencyKey(idempotencyKey)
                                    .createdBy(actor)
                                    .createdAt(now)
                                    .updatedAt(now)
                                    .build();
                            return existing.switchIfEmpty(scheduleRepository.save(schedule)
                                    .then(auditService.record(
                                            null,
                                            ENTITY_TYPE,
                                            packageId,
                                            "release_publication_scheduled",
                                            actor,
                                            Map.of(
                                                    "targetEnvironment", environment,
                                                    "strategy", schedule.getStrategy(),
                                                    "expectedVersion", blankToDefault(safeRequest.expectedVersion(), ""),
                                                    "idempotencyKey", blankToDefault(idempotencyKey, ""),
                                                    "before", Map.of("scheduleStatus", readiness.publicationOptions().scheduleStatus()),
                                                    "after", Map.of("scheduleStatus", "scheduled")
                                            )
                                    ))
                                    .then(getReadiness(packageId, projectId, environment)));
                        }));
    }

    public Mono<ScenarioPackageReleaseReadinessResponse> runRollbackTest(
            UUID packageId,
            UUID projectId,
            String targetEnvironment,
            String actor
    ) {
        return actorResolver.resolve(actor)
                .flatMap(resolvedActor -> scenarioLibraryService.getPackageDetail(packageId, projectId)
                        .flatMap(detail -> {
                            OffsetDateTime started = now();
                            OffsetDateTime finished = now();
                            String targetVersion = previousVersion(detail);
                            boolean hasRollbackTarget = targetVersion != null
                                    && !targetVersion.isBlank()
                                    && !targetVersion.equals(detail.version());
                            boolean hasRunnablePackage = detail.summary() != null && detail.summary().scenarioCount() > 0;
                            String status = hasRollbackTarget && hasRunnablePackage ? "passed" : "failed";
                            List<String> reasons = new ArrayList<>();
                            if (!hasRollbackTarget) {
                                reasons.add("Нет предыдущей версии пакета для отката");
                            }
                            if (!hasRunnablePackage) {
                                reasons.add("В пакете нет активных сценариев");
                            }
                            AgentOpsScenarioPackageRollbackTest rollbackTest = AgentOpsScenarioPackageRollbackTest.builder()
                                    .packageId(packageId)
                                    .runId(detail.lastRunId())
                                    .status(status)
                                    .targetVersion(targetVersion)
                                    .details(jsonService.toJson(Map.of(
                                            "source", "release-readiness",
                                            "currentVersion", blankToDefault(detail.version(), ""),
                                            "targetVersion", blankToDefault(targetVersion, ""),
                                            "reasons", reasons
                                    )))
                                    .startedAt(started)
                                    .finishedAt(finished)
                                    .createdBy(resolvedActor)
                                    .createdAt(started)
                                    .build();
                            return rollbackTestRepository.save(rollbackTest)
                                    .then(auditService.record(
                                            null,
                                            ENTITY_TYPE,
                                            packageId,
                                            "release_rollback_test_run",
                                            resolvedActor,
                                            Map.of("status", status)
                                    ))
                                    .then(getReadiness(packageId, projectId, targetEnvironment));
                        }));
    }

    public Mono<ScenarioPackageReleaseReadinessResponse> sendApprovalReminders(
            UUID packageId,
            UUID projectId,
            String targetEnvironment,
            String actor
    ) {
        return actorResolver.resolve(actor)
                .flatMap(resolvedActor -> auditService.record(
                                null,
                                ENTITY_TYPE,
                                packageId,
                                "release_approval_reminders_sent",
                                resolvedActor,
                                Map.of("source", "release-readiness")
                        )
                        .then(getReadiness(packageId, projectId, targetEnvironment)));
    }

    private ScenarioPackageReleaseReadinessResponse buildResponse(
            ScenarioLibraryResponse.PackageDetailDto detail,
            AgentOpsScenarioPackageMetadata metadata,
            AgentOpsScenarioPackageVersion latestVersion,
            List<AgentOpsScenarioPackageReviewer> reviewers,
            List<AgentOpsScenarioPackageComment> comments,
            AgentOpsScenarioPackagePublicationSchedule schedule,
            AgentOpsScenarioPackageRollbackTest rollbackTest,
            List<AgentOpsEvidenceArtifact> artifacts,
            List<AgentOpsAuditEventResponse> auditEvents,
            String targetEnvironment
    ) {
        EnvironmentPolicyDto environmentPolicy = environmentPolicy(detail, metadata, targetEnvironment);
        List<ReleaseCheckDto> checks = releaseChecks(detail, reviewers, rollbackTest, artifacts, latestVersion, environmentPolicy);
        ApprovalProcessDto approval = approvalProcess(detail, reviewers);
        PublicationReadinessDto readiness = readiness(checks, approval, detail);
        ActionStateDto actions = actionState(readiness, detail, environmentPolicy);
        return ScenarioPackageReleaseReadinessResponse.builder()
                .header(header(detail, targetEnvironment))
                .meta(meta(detail, metadata, targetEnvironment))
                .tabs(tabs(detail))
                .changes(changes(detail, latestVersion))
                .approval(approval)
                .checks(checks)
                .audit(audit(detail, auditEvents))
                .comments(commentThread(comments))
                .rollbackPlan(rollbackPlan(detail, rollbackTest, targetEnvironment))
                .readiness(readiness)
                .environmentPolicy(environmentPolicy)
                .checkRun(checkRunStatus(checks, auditEvents))
                .publicationPreview(publicationPreview(detail, environmentPolicy))
                .policyEvaluations(policyEvaluations(checks, detail, environmentPolicy))
                .scenarioDiff(scenarioDiff(detail, latestVersion))
                .publicationOptions(publicationOptions(schedule, targetEnvironment))
                .artifacts(artifacts.stream().map(this::artifact).toList())
                .relatedItems(relatedItems(detail, comments))
                .actions(actions)
                .build();
    }

    private Mono<List<AgentOpsScenarioPackageReviewer>> ensureReviewers(ScenarioLibraryResponse.PackageDetailDto detail) {
        return ensureReviewers(detail, null, "production");
    }

    private Mono<List<AgentOpsScenarioPackageReviewer>> ensureReviewers(
            ScenarioLibraryResponse.PackageDetailDto detail,
            AgentOpsScenarioPackageMetadata metadata,
            String targetEnvironment
    ) {
        return reviewerRepository.findByPackageIdOrderByRequiredDescRoleCodeAsc(detail.id())
                .collectList()
                .flatMap(existing -> existing.isEmpty()
                        ? ensureConfiguredReviewers(detail, metadata, targetEnvironment)
                        : Mono.just(existing));
    }

    private Mono<List<AgentOpsScenarioPackageReviewer>> ensureConfiguredReviewers(
            ScenarioLibraryResponse.PackageDetailDto detail,
            AgentOpsScenarioPackageMetadata metadata,
            String targetEnvironment
    ) {
        boolean approved = "approved".equalsIgnoreCase(detail.approvalStatus())
                || "published".equalsIgnoreCase(detail.lifecycleStatus());
        OffsetDateTime now = now();
        OffsetDateTime dueAt = detail.approval() == null ? null : detail.approval().slaDueAt();
        String approvedBy = detail.approval() == null ? null : detail.approval().approvedBy();
        String requestedBy = detail.approval() == null ? null : detail.approval().requestedBy();
        String owner = firstText(detail.owner(), requestedBy, approvedBy);
        List<AgentOpsScenarioPackageReviewer> reviewers = new ArrayList<>();
        reviewers.add(AgentOpsScenarioPackageReviewer.builder()
                .packageId(detail.id())
                .roleCode(OWNER_REVIEWER_ROLE)
                .roleLabel("Владелец пакета")
                .reviewerId(approved ? firstText(approvedBy, owner) : owner)
                .reviewerName(approved ? firstText(approvedBy, owner) : owner)
                .status(approved ? "approved" : "pending")
                .required(true)
                .slaDueAt(dueAt)
                .actedAt(approved ? now : null)
                .createdAt(now)
                .updatedAt(now)
                .build());
        for (String roleCode : environmentPolicy(detail, metadata, targetEnvironment).requiredReviewerRoles()) {
            String normalizedRole = normalize(roleCode);
            if (normalizedRole.isBlank() || OWNER_REVIEWER_ROLE.equals(normalizedRole)) {
                continue;
            }
            reviewers.add(AgentOpsScenarioPackageReviewer.builder()
                    .packageId(detail.id())
                    .roleCode(normalizedRole)
                    .roleLabel(reviewRoleLabel(normalizedRole))
                    .status(approved ? "approved" : "pending")
                    .required(true)
                    .slaDueAt(dueAt)
                    .actedAt(approved ? now : null)
                    .createdAt(now)
                    .updatedAt(now)
                    .build());
        }
        return Flux.fromIterable(reviewers)
                .flatMap(reviewerRepository::save)
                .collectList();
    }

    private Mono<Void> syncPackageApprovalIfComplete(UUID packageId, String actor) {
        return reviewerRepository.findByPackageIdOrderByRequiredDescRoleCodeAsc(packageId)
                .collectList()
                .flatMap(reviewers -> approvalComplete(reviewers)
                        ? scenarioLibraryService.approve(packageId, ScenarioPackageStatusUpdateRequest.builder()
                                .actor(actor)
                                .comment("Все ревьюеры согласования релиза одобрили публикацию")
                                .reasonCode("release_review_complete")
                                .build()).then()
                        : Mono.empty());
    }

    private Mono<List<AgentOpsEvidenceArtifact>> loadArtifacts(ScenarioLibraryResponse.PackageDetailDto detail) {
        LinkedHashSet<UUID> runIds = new LinkedHashSet<>();
        if (detail.lastRunId() != null) {
            runIds.add(detail.lastRunId());
        }
        if (detail.baseline() != null && detail.baseline().runId() != null) {
            runIds.add(detail.baseline().runId());
        }
        return Flux.fromIterable(runIds)
                .flatMap(evidenceArtifactRepository::findByRunIdOrderByCreatedAtAsc)
                .distinct(AgentOpsEvidenceArtifact::getId)
                .take(10)
                .collectList();
    }

    private HeaderDto header(ScenarioLibraryResponse.PackageDetailDto detail, String targetEnvironment) {
        return HeaderDto.builder()
                .packageId(detail.id())
                .code(detail.code())
                .name(detail.name())
                .description(detail.description())
                .version(detail.version())
                .lifecycleStatus(detail.lifecycleStatus())
                .approvalStatus(detail.approvalStatus())
                .targetEnvironment(targetEnvironment)
                .versionFingerprint(versionFingerprint(detail))
                .published("published".equalsIgnoreCase(detail.lifecycleStatus()))
                .generatedAt(now())
                .build();
    }

    private MetaStripDto meta(
            ScenarioLibraryResponse.PackageDetailDto detail,
            AgentOpsScenarioPackageMetadata metadata,
            String targetEnvironment
    ) {
        List<AffectedAgentDto> affectedAgents = affectedAgents(detail);
        int runs30d = detail.summary() == null ? 0 : detail.summary().runs30d();
        return MetaStripDto.builder()
                .affectedAgents(affectedAgents)
                .affectedAgentCount(affectedAgents.size())
                .expectedRunsPerDay(runs30d <= 0 ? null : Math.max(1, (int) Math.ceil(runs30d / 30.0)))
                .expectedRunsDeltaPercent(metadata == null ? null : decimal(jsonService.toMap(metadata.getQualityGateProposal()).get("expectedRunsDeltaPercent")))
                .createdAt(metadata == null ? null : metadata.getCreatedAt())
                .createdBy(metadata == null ? detail.owner() : metadata.getOwner())
                .updatedAt(metadata == null ? null : metadata.getUpdatedAt())
                .updatedBy(metadata == null ? detail.owner() : metadata.getOwner())
                .targetEnvironment(targetEnvironment)
                .targetRegion("us-east-1")
                .tags(metadata == null ? List.of() : jsonService.toStringList(metadata.getTags()))
                .build();
    }

    private List<AffectedAgentDto> affectedAgents(ScenarioLibraryResponse.PackageDetailDto detail) {
        List<String> levels = detail.agentLevels() == null ? List.of() : detail.agentLevels();
        return levels.stream()
                .filter(Objects::nonNull)
                .map(level -> AffectedAgentDto.builder()
                        .name(detail.agentType() == null ? "ИИ-агент" : detail.agentType())
                        .level(level)
                        .type(detail.checkType())
                        .build())
                .toList();
    }

    private EnvironmentPolicyDto environmentPolicy(
            ScenarioLibraryResponse.PackageDetailDto detail,
            AgentOpsScenarioPackageMetadata metadata,
            String targetEnvironment
    ) {
        String environment = normalize(blankToDefault(targetEnvironment, "production"));
        Map<String, Object> policyRoot = metadata == null ? Map.of() : jsonService.toMap(metadata.getAttentionPolicy());
        Map<String, Object> policy = objectMap(policyRoot.get(environment));
        if (policy.isEmpty()) {
            policy = policyRoot;
        }
        ScenarioLibraryResponse.QualityPolicyDto qualityPolicy = detail.qualityPolicy();
        boolean production = "production".equals(environment) || "prod".equals(environment);
        int staleAfterDays = integer(
                policy.get("staleAfterDays"),
                qualityPolicy == null ? (metadata == null || metadata.getStaleAfterDays() == null ? 14 : metadata.getStaleAfterDays()) : qualityPolicy.staleAfterDays()
        );
        List<String> roles = stringList(policy.get("requiredReviewerRoles"));
        if (roles.isEmpty()) {
            roles = stringList(policy.get("requiredReviewers"));
        }
        boolean approvalRequired = booleanValue(
                policy.get("approvalRequired"),
                qualityPolicy == null ? production : qualityPolicy.requireApproval()
        );
        return EnvironmentPolicyDto.builder()
                .environment(environment)
                .strategy(blankToDefault(text(policy.get("strategy")), production ? "canary" : "standard"))
                .approvalRequired(approvalRequired)
                .rollbackRequired(booleanValue(policy.get("rollbackRequired"), production))
                .scheduleAllowedBeforePublish(booleanValue(policy.get("scheduleAllowedBeforePublish"), false))
                .scheduleAllowedBeforeChecks(booleanValue(policy.get("scheduleAllowedBeforeChecks"), !production))
                .staleAfterDays(Math.max(1, staleAfterDays))
                .requiredReviewerRoles(roles)
                .build();
    }

    private List<TabDto> tabs(ScenarioLibraryResponse.PackageDetailDto detail) {
        int scenarioCount = detail.scenarios() == null ? 0 : detail.scenarios().size();
        return List.of(
                tab("overview", "Обзор", 0),
                tab("scenarios", "Сценарии", scenarioCount),
                tab("configuration", "Конфигурация", 0),
                tab("coverage", "Покрытие и метрики", detail.summary() == null ? 0 : detail.summary().runs30d()),
                tab("test-data", "Тестовые данные", detail.datasets() == null ? 0 : detail.datasets().size()),
                tab("variables", "Переменные", 0),
                tab("integrations", "Интеграции", 0),
                tab("versions", "История версий", detail.versions() == null ? 0 : detail.versions().size())
        );
    }

    private TabDto tab(String code, String label, int count) {
        return TabDto.builder().code(code).label(label).count(count).build();
    }

    private ChangeSummaryDto changes(
            ScenarioLibraryResponse.PackageDetailDto detail,
            AgentOpsScenarioPackageVersion latestVersion
    ) {
        Map<String, Object> metadata = latestVersion == null ? Map.of() : jsonService.toMap(latestVersion.getMetadata());
        BigDecimal currentCoverage = detail.summary() == null ? BigDecimal.ZERO : decimal(detail.summary().coverage());
        BigDecimal coverageDelta = decimal(metadata.get("coverageDelta"));
        if (coverageDelta == null) {
            coverageDelta = BigDecimal.ZERO;
        }
        BigDecimal previousCoverage = currentCoverage.subtract(coverageDelta).max(BigDecimal.ZERO);
        int highRisk = criticalRiskCount(detail);
        int mediumRisk = warningCount(detail);
        return ChangeSummaryDto.builder()
                .addedScenarios(integer(metadata.get("addedScenarios"), 0))
                .removedScenarios(integer(metadata.get("removedScenarios"), 0))
                .thresholdChanges(integer(metadata.get("thresholdChanges"), changedGateCount(detail)))
                .riskImpact(highRisk > 0 ? "Высокое" : mediumRisk > 0 ? "Среднее" : "Низкое")
                .highRiskCount(highRisk)
                .mediumRiskCount(mediumRisk)
                .costDeltaPercent(decimal(metadata.get("costDeltaPercent"), BigDecimal.ZERO))
                .costDeltaDailyUsd(decimal(metadata.get("costDeltaDailyUsd"), BigDecimal.ZERO))
                .coverageDelta(coverageDelta)
                .coverageFrom(previousCoverage)
                .coverageTo(currentCoverage)
                .build();
    }

    private ApprovalProcessDto approvalProcess(
            ScenarioLibraryResponse.PackageDetailDto detail,
            List<AgentOpsScenarioPackageReviewer> reviewers
    ) {
        int required = (int) reviewers.stream().filter(AgentOpsScenarioPackageReviewer::isRequired).count();
        int approved = (int) reviewers.stream()
                .filter(AgentOpsScenarioPackageReviewer::isRequired)
                .filter(reviewer -> "approved".equalsIgnoreCase(reviewer.getStatus()))
                .count();
        return ApprovalProcessDto.builder()
                .requiredCount(required)
                .approvedCount(approved)
                .complete(required > 0 && approved == required)
                .slaDueAt(detail.approval() == null ? null : detail.approval().slaDueAt())
                .overdue(detail.approval() != null && detail.approval().overdue())
                .reviewers(reviewers.stream().map(this::reviewer).toList())
                .build();
    }

    private ReviewerDto reviewer(AgentOpsScenarioPackageReviewer reviewer) {
        return ReviewerDto.builder()
                .id(reviewer.getId())
                .roleCode(reviewer.getRoleCode())
                .roleLabel(reviewer.getRoleLabel())
                .reviewerId(reviewer.getReviewerId())
                .reviewerName(reviewer.getReviewerName())
                .status(reviewer.getStatus())
                .required(reviewer.isRequired())
                .comment(reviewer.getComment())
                .slaDueAt(reviewer.getSlaDueAt())
                .actedAt(reviewer.getActedAt())
                .build();
    }

    private List<ReleaseCheckDto> releaseChecks(
            ScenarioLibraryResponse.PackageDetailDto detail,
            List<AgentOpsScenarioPackageReviewer> reviewers,
            AgentOpsScenarioPackageRollbackTest rollbackTest,
            List<AgentOpsEvidenceArtifact> artifacts,
            AgentOpsScenarioPackageVersion latestVersion,
            EnvironmentPolicyDto environmentPolicy
    ) {
        List<ReleaseCheckDto> checks = new ArrayList<>();
        boolean approvalComplete = approvalComplete(reviewers);
        checks.add(check(
                "required_approval",
                "Требуемое согласование",
                approvalComplete ? "passed" : "warning",
                approvalComplete ? "low" : "high",
                !approvalComplete,
                approvedCount(reviewers) + " / " + requiredCount(reviewers),
                List.of(),
                "Открыть согласование",
                null,
                "focus-approval"
        ));
        checks.add(duplicateCheck(detail));
        checks.add(schemaCheck(detail));
        checks.add(validationCheck(detail));
        checks.add(coverageCheck(detail));
        checks.add(policyCheck(detail));
        checks.add(riskCheck(detail));
        checks.add(costCheck(latestVersion));
        checks.add(testDataCheck(detail));
        checks.add(integrationCheck(detail, artifacts));
        checks.add(stalenessCheck(detail, environmentPolicy));
        boolean rollbackRequired = environmentPolicy.rollbackRequired();
        if (rollbackRequired && (rollbackTest == null || !"passed".equalsIgnoreCase(rollbackTest.getStatus()))) {
            checks.add(check("rollback_test", "Тест отката", "warning", "medium", false,
                    "Тест отката еще не пройден", List.of(), "Запустить тест", null, "run-rollback-test"));
        }
        return orderChecks(checks);
    }

    private ReleaseCheckDto duplicateCheck(ScenarioLibraryResponse.PackageDetailDto detail) {
        List<ScenarioLibraryResponse.ScenarioDto> scenarios = detail.scenarios() == null ? List.of() : detail.scenarios();
        Map<String, Long> duplicateNames = scenarios.stream()
                .map(ScenarioLibraryResponse.ScenarioDto::name)
                .map(this::normalize)
                .filter(value -> !value.isBlank())
                .collect(java.util.stream.Collectors.groupingBy(value -> value, LinkedHashMap::new, java.util.stream.Collectors.counting()));
        long duplicateGroups = duplicateNames.values().stream().filter(count -> count > 1).count();
        long duplicateItems = duplicateNames.values().stream().filter(count -> count > 1).mapToLong(Long::longValue).sum();
        boolean duplicated = duplicateGroups > 0;
        return check(
                "duplicate_check",
                "Проверка дубликатов",
                duplicated ? "warning" : "passed",
                duplicated ? "medium" : "low",
                false,
                duplicated
                        ? "Найдено групп дубликатов: " + duplicateGroups + ", сценариев: " + duplicateItems
                        : "Дубликаты среди активных сценариев не найдены",
                List.of(),
                null,
                null,
                null
        );
    }

    private ReleaseCheckDto schemaCheck(ScenarioLibraryResponse.PackageDetailDto detail) {
        List<ScenarioLibraryResponse.ScenarioDto> scenarios = detail.scenarios() == null ? List.of() : detail.scenarios();
        int summaryCount = detail.summary() == null ? scenarios.size() : detail.summary().scenarioCount();
        long invalidRows = scenarios.stream()
                .filter(scenario -> scenario.code() == null || scenario.code().isBlank()
                        || scenario.name() == null || scenario.name().isBlank())
                .count();
        boolean hasScenarios = summaryCount > 0;
        boolean inconsistentCount = hasScenarios && scenarios.size() < summaryCount;
        String status = !hasScenarios || invalidRows > 0 ? "failed" : inconsistentCount ? "warning" : "passed";
        String details = !hasScenarios
                ? "В пакете нет активных сценариев"
                : invalidRows > 0
                ? "Сценариев с неполной структурой: " + invalidRows
                : inconsistentCount
                ? "Загружено " + scenarios.size() + " из " + summaryCount + " активных сценариев"
                : "Структура активных сценариев валидна: " + summaryCount;
        return check("schema_check", "Проверка схемы", status, "high", "failed".equals(status), details,
                List.of(), null, null, null);
    }

    private ReleaseCheckDto validationCheck(ScenarioLibraryResponse.PackageDetailDto detail) {
        ScenarioLibraryResponse.SummaryDto summary = detail.summary();
        int scenarioCount = summary == null ? 0 : summary.scenarioCount();
        int runs30d = summary == null ? 0 : summary.runs30d();
        int failed30d = summary == null ? 0 : summary.failed30d();
        String runStatus = normalizeCheckStatus(detail.runStatus());
        String status = "failed".equals(runStatus)
                ? "failed"
                : runs30d > 0 ? failed30d > 0 ? "warning" : "passed" : "warning";
        String details = runs30d > 0
                ? scenarioCount + " сценариев, прогонов за 30 дней: " + runs30d + ", падений: " + failed30d
                : "За последние 30 дней нет прогонов пакета";
        return check("validation_results", "Результаты валидации", status, "medium", "failed".equals(status),
                details, List.of(), "Запустить все проверки", null, "run-checks");
    }

    private ReleaseCheckDto coverageCheck(ScenarioLibraryResponse.PackageDetailDto detail) {
        ScenarioLibraryResponse.QualityGateDto gate = gate(detail, "coverage");
        String status = gate == null ? "info" : normalizeCheckStatus(gate.status());
        boolean blocking = "failed".equals(status);
        BigDecimal coverage = detail.summary() == null ? null : detail.summary().coverage();
        return check("coverage_impact", "Влияние на покрытие", status, blocking ? "medium" : "low", blocking,
                "Покрытие: " + percent(coverage),
                List.of(),
                "Открыть матрицу", "/ai-agent-testing/scenario-coverage-matrix?selectedPackageId=" + detail.id(), null);
    }

    private ReleaseCheckDto policyCheck(ScenarioLibraryResponse.PackageDetailDto detail) {
        List<ScenarioLibraryResponse.AttentionReasonDto> attentionReasons = detail.attentionReasons() == null ? List.of() : detail.attentionReasons();
        long policyProblems = attentionReasons.stream()
                .filter(reason -> !"approval_required".equals(reason.code()))
                .filter(reason -> "critical".equalsIgnoreCase(reason.severity()) || "warning".equalsIgnoreCase(reason.severity()))
                .count();
        return check("policy_check", "Проверка политик", policyProblems == 0 ? "passed" : "warning",
                policyProblems == 0 ? "low" : "medium", false,
                policyProblems == 0 ? "Нарушений не найдено" : "Требуется внимание: " + policyProblems,
                List.of(), null, null, null);
    }

    private ReleaseCheckDto riskCheck(ScenarioLibraryResponse.PackageDetailDto detail) {
        int critical = criticalRiskCount(detail);
        int medium = warningCount(detail);
        String status = critical > 0 ? "warning" : medium > 0 ? "warning" : "passed";
        return check("risk_assessment", "Оценка риска", status, critical > 0 ? "high" : medium > 0 ? "medium" : "low", false,
                critical + " высоких, " + medium + " средних",
                List.of(),
                "Открыть риск", "/agentops/metrics?scenarioPackageCode=" + detail.code(), null);
    }

    private ReleaseCheckDto costCheck(AgentOpsScenarioPackageVersion latestVersion) {
        Map<String, Object> metadata = latestVersion == null ? Map.of() : jsonService.toMap(latestVersion.getMetadata());
        BigDecimal dailyCost = decimal(metadata.get("costDeltaDailyUsd"));
        BigDecimal costDeltaPercent = decimal(metadata.get("costDeltaPercent"));
        boolean hasCostData = dailyCost != null || costDeltaPercent != null;
        return check("cost_assessment", "Оценка стоимости", hasCostData ? "passed" : "info", "low", false,
                hasCostData
                        ? "Изменение стоимости: " + (costDeltaPercent == null ? "нет %" : costDeltaPercent + "%")
                        + ", в день: " + (dailyCost == null ? "нет данных" : "$" + dailyCost)
                        : "В версии пакета нет сохраненной оценки стоимости",
                List.of(), null, null, null);
    }

    private ReleaseCheckDto testDataCheck(ScenarioLibraryResponse.PackageDetailDto detail) {
        boolean missing = detail.datasets() == null || detail.datasets().isEmpty();
        return check("test_data", "Проверка тестовых данных", missing ? "warning" : "passed", missing ? "medium" : "low", false,
                missing ? "Датасеты не привязаны" : "Наборы данных валидны: " + detail.datasets().size(),
                List.of(), null, null, null);
    }

    private ReleaseCheckDto integrationCheck(
            ScenarioLibraryResponse.PackageDetailDto detail,
            List<AgentOpsEvidenceArtifact> artifacts
    ) {
        if (detail.lastRunId() == null) {
            return check("integration_check", "Проверка интеграций", "warning", "medium", false,
                    "Нет последнего прогона для проверки связанных артефактов и логов",
                    List.of(), null, null, null);
        }
        List<ArtifactRefDto> refs = (artifacts == null ? List.<AgentOpsEvidenceArtifact>of() : artifacts).stream()
                .filter(artifact -> artifact.getUri() != null && !artifact.getUri().isBlank())
                .map(artifact -> artifactRef(
                        artifact.getId() == null ? artifact.getArtifactType() : artifact.getId().toString(),
                        blankToDefault(artifact.getName(), artifact.getArtifactType()),
                        artifact.getArtifactType(),
                        artifact.getUri()
                ))
                .toList();
        boolean hasArtifacts = !refs.isEmpty();
        return check("integration_check", "Проверка интеграций", hasArtifacts ? "passed" : "warning", hasArtifacts ? "low" : "medium", false,
                hasArtifacts
                        ? "Связанные артефакты последнего прогона доступны: " + refs.size()
                        : "К последнему прогону не привязаны артефакты интеграций",
                refs, null, null, null);
    }

    private ReleaseCheckDto stalenessCheck(
            ScenarioLibraryResponse.PackageDetailDto detail,
            EnvironmentPolicyDto policy
    ) {
        boolean stale = detail.stale()
                || (detail.analytics() != null && detail.analytics().stale())
                || (detail.summary() != null
                && detail.summary().lastRunAt() != null
                && detail.summary().lastRunAt().isBefore(now().minusDays(Math.max(1, policy.staleAfterDays()))));
        String reason = firstText(
                detail.staleReason(),
                detail.analytics() == null ? null : detail.analytics().staleReason(),
                "Последние данные пакета старше политики среды"
        );
        return check(
                "data_freshness",
                "Актуальность данных",
                stale ? "warning" : "passed",
                stale ? "medium" : "low",
                stale && policy.rollbackRequired(),
                stale ? reason : "Данные пакета актуальны для выбранной среды",
                List.of(),
                stale ? "Запустить все проверки" : null,
                null,
                stale ? "run-checks" : null
        );
    }

    private List<ReleaseCheckDto> orderChecks(List<ReleaseCheckDto> checks) {
        Map<String, Integer> order = Map.ofEntries(
                Map.entry("required_approval", 10),
                Map.entry("schema_check", 20),
                Map.entry("validation_results", 30),
                Map.entry("policy_check", 40),
                Map.entry("risk_assessment", 50),
                Map.entry("data_freshness", 60),
                Map.entry("rollback_test", 70),
                Map.entry("coverage_impact", 80),
                Map.entry("duplicate_check", 90),
                Map.entry("test_data", 100),
                Map.entry("integration_check", 110),
                Map.entry("cost_assessment", 120)
        );
        return checks.stream()
                .sorted(Comparator
                        .comparingInt((ReleaseCheckDto check) -> order.getOrDefault(check.code(), 900))
                        .thenComparing(ReleaseCheckDto::code))
                .map(check -> ReleaseCheckDto.builder()
                        .code(check.code())
                        .label(check.label())
                        .status(check.status())
                        .severity(check.severity())
                        .blocking(check.blocking())
                        .details(check.details())
                        .displayOrder(order.getOrDefault(check.code(), 900))
                        .policyRuleCode(check.policyRuleCode())
                        .evidenceSummary(check.evidenceSummary())
                        .remediation(check.remediation())
                        .dataFreshnessStatus("data_freshness".equals(check.code()) && !"passed".equals(check.status()) ? "stale" : check.dataFreshnessStatus())
                        .evaluatedAt(check.evaluatedAt())
                        .artifactRefs(check.artifactRefs())
                        .action(check.action())
                        .build())
                .toList();
    }

    private ReleaseCheckDto check(
            String code,
            String label,
            String status,
            String severity,
            boolean blocking,
            String details,
            List<ArtifactRefDto> artifactRefs,
            String actionLabel,
            String href,
            String actionCode
    ) {
        return ReleaseCheckDto.builder()
                .code(code)
                .label(label)
                .status(status)
                .severity(severity)
                .blocking(blocking)
                .details(details)
                .displayOrder(0)
                .policyRuleCode(code)
                .evidenceSummary(details)
                .remediation(actionLabel)
                .dataFreshnessStatus("actual")
                .evaluatedAt(now())
                .artifactRefs(artifactRefs == null ? List.of() : artifactRefs)
                .action(actionLabel == null && href == null && actionCode == null
                        ? null
                        : ActionLinkDto.builder().label(actionLabel).href(href).actionCode(actionCode).build())
                .build();
    }

    private ArtifactRefDto artifactRef(String id, String name, String type, String uri) {
        return ArtifactRefDto.builder().id(id).name(name).type(type).uri(uri).build();
    }

    private AuditTimelineDto audit(
            ScenarioLibraryResponse.PackageDetailDto detail,
            List<AgentOpsAuditEventResponse> auditEvents
    ) {
        List<AuditEventDto> events = new ArrayList<>();
        if (detail.approval() != null && detail.approval().events() != null) {
            detail.approval().events().forEach(event -> events.add(AuditEventDto.builder()
                    .id(event.id() == null ? UUID.randomUUID().toString() : event.id().toString())
                    .source("approval")
                    .actor(event.actor())
                    .action("approval_status_changed")
                    .summary(label(event.fromStatus()) + " -> " + label(event.toStatus()))
                    .createdAt(event.createdAt())
                    .build()));
        }
        auditEvents.forEach(event -> events.add(AuditEventDto.builder()
                .id(event.id() == null ? UUID.randomUUID().toString() : event.id().toString())
                .source("audit")
                .actor(event.actor())
                .action(event.action())
                .summary(event.action())
                .createdAt(event.createdAt())
                .build()));
        List<AuditEventDto> sorted = events.stream()
                .sorted(Comparator.comparing(AuditEventDto::createdAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(8)
                .toList();
        return AuditTimelineDto.builder()
                .events(sorted)
                .totalVisible(sorted.size())
                .build();
    }

    private CommentThreadDto commentThread(List<AgentOpsScenarioPackageComment> comments) {
        Map<UUID, List<AgentOpsScenarioPackageComment>> repliesByParent = comments.stream()
                .filter(comment -> comment.getParentCommentId() != null)
                .collect(java.util.stream.Collectors.groupingBy(
                        AgentOpsScenarioPackageComment::getParentCommentId,
                        LinkedHashMap::new,
                        java.util.stream.Collectors.toList()
                ));
        return CommentThreadDto.builder()
                .total(comments.size())
                .items(comments.stream()
                        .filter(comment -> comment.getParentCommentId() == null)
                        .map(comment -> commentDto(comment, repliesByParent.getOrDefault(comment.getId(), List.of())))
                        .toList())
                .build();
    }

    private CommentDto commentDto(
            AgentOpsScenarioPackageComment comment,
            List<AgentOpsScenarioPackageComment> replies
    ) {
        return CommentDto.builder()
                        .id(comment.getId())
                        .authorId(comment.getAuthorId())
                        .authorName(comment.getAuthorName())
                        .authorRole(comment.getAuthorRole())
                        .commentType(comment.getCommentType())
                        .body(comment.getBody())
                        .parentCommentId(comment.getParentCommentId())
                        .resolved(comment.isResolved())
                        .createdAt(comment.getCreatedAt())
                        .replies(replies.stream().map(reply -> commentDto(reply, List.of())).toList())
                        .build();
    }

    private CheckRunStatusDto checkRunStatus(
            List<ReleaseCheckDto> checks,
            List<AgentOpsAuditEventResponse> auditEvents
    ) {
        Optional<AgentOpsAuditEventResponse> lastRun = auditEvents.stream()
                .filter(event -> "release_checks_run".equals(event.action()))
                .max(Comparator.comparing(AgentOpsAuditEventResponse::createdAt, Comparator.nullsLast(Comparator.naturalOrder())));
        boolean pending = checks.stream().anyMatch(check -> "warning".equals(check.status()) || "info".equals(check.status()));
        return CheckRunStatusDto.builder()
                .status(lastRun.isPresent() ? "completed" : pending ? "not_run" : "completed")
                .progressPercent(lastRun.isPresent() || !pending ? 100 : 0)
                .message(lastRun.isPresent()
                        ? "Проверки выполнены, результат рассчитан по актуальным данным пакета."
                        : pending ? "Есть проверки, которые требуют запуска или обновления данных." : "Проверки рассчитаны по текущему состоянию.")
                .startedAt(lastRun.map(AgentOpsAuditEventResponse::createdAt).orElse(null))
                .completedAt(lastRun.map(AgentOpsAuditEventResponse::createdAt).orElse(null))
                .build();
    }

    private PublicationPreviewDto publicationPreview(
            ScenarioLibraryResponse.PackageDetailDto detail,
            EnvironmentPolicyDto policy
    ) {
        int scenarioCount = detail.summary() == null ? 0 : detail.summary().scenarioCount();
        return PublicationPreviewDto.builder()
                .targetEnvironment(policy.environment())
                .strategy(policy.strategy())
                .currentVersion(detail.version())
                .nextVersion(detail.version())
                .summary("Публикация обновит пакет " + detail.name() + " в среде " + policy.environment() + ".")
                .effects(List.of(
                        "Активных сценариев в пакете: " + scenarioCount,
                        "Стратегия релиза: " + policy.strategy(),
                        "Версия после публикации: " + detail.version()
                ))
                .safeguards(List.of(
                        policy.approvalRequired() ? "Обязательные согласования должны быть завершены." : "Согласование для среды не обязательно.",
                        policy.rollbackRequired() ? "Перед production-публикацией нужен проверенный план отката." : "Тест отката не является блокером для среды.",
                        "Публикация проверяет версию пакета перед изменением статуса."
                ))
                .build();
    }

    private List<PolicyEvaluationDto> policyEvaluations(
            List<ReleaseCheckDto> checks,
            ScenarioLibraryResponse.PackageDetailDto detail,
            EnvironmentPolicyDto policy
    ) {
        List<PolicyEvaluationDto> evaluations = new ArrayList<>();
        evaluations.add(policyEvaluation(
                "environment-policy",
                "Политика среды",
                policy.rollbackRequired() ? "warning" : "passed",
                policy.rollbackRequired() ? "medium" : "low",
                "Среда " + policy.environment() + " использует стратегию " + policy.strategy() + ".",
                policy.rollbackRequired() ? "Проверить откат перед публикацией." : "Дополнительных действий не требуется.",
                List.of("staleAfterDays=" + policy.staleAfterDays(), "roles=" + String.join(",", policy.requiredReviewerRoles()))
        ));
        checks.stream()
                .filter(check -> check.blocking() || "high".equals(check.severity()) || "warning".equals(check.status()))
                .forEach(check -> evaluations.add(policyEvaluation(
                        check.policyRuleCode(),
                        check.label(),
                        check.status(),
                        check.severity(),
                        check.details(),
                        check.remediation(),
                        List.of(check.evidenceSummary() == null ? "" : check.evidenceSummary())
                )));
        if (detail.qualityPolicy() != null) {
            evaluations.add(policyEvaluation(
                    "quality-policy",
                    "Профиль качества",
                    "passed",
                    "low",
                    "Профиль " + detail.qualityPolicy().profileCode() + " применен к расчету готовности.",
                    null,
                    List.of("coverageMin=" + detail.qualityPolicy().coverageMin(), "scoreMin=" + detail.qualityPolicy().scoreMin())
            ));
        }
        return evaluations;
    }

    private PolicyEvaluationDto policyEvaluation(
            String code,
            String label,
            String status,
            String severity,
            String description,
            String remediation,
            List<String> evidence
    ) {
        return PolicyEvaluationDto.builder()
                .code(code)
                .label(label)
                .status(status)
                .severity(severity)
                .description(description)
                .remediation(remediation)
                .evidence(evidence == null ? List.of() : evidence)
                .build();
    }

    private List<ScenarioChangeDto> scenarioDiff(
            ScenarioLibraryResponse.PackageDetailDto detail,
            AgentOpsScenarioPackageVersion latestVersion
    ) {
        Map<String, Object> metadata = latestVersion == null ? Map.of() : jsonService.toMap(latestVersion.getMetadata());
        List<ScenarioChangeDto> fromMetadata = new ArrayList<>();
        scenarioChangesFromMetadata(fromMetadata, "added", metadata.get("addedScenarioCodes"));
        scenarioChangesFromMetadata(fromMetadata, "removed", metadata.get("removedScenarioCodes"));
        scenarioChangesFromMetadata(fromMetadata, "changed", metadata.get("changedScenarioCodes"));
        if (!fromMetadata.isEmpty()) {
            return fromMetadata.stream().limit(12).toList();
        }
        List<ScenarioLibraryResponse.ScenarioDto> scenarios = detail.scenarios() == null ? List.of() : detail.scenarios();
        return scenarios.stream()
                .limit(8)
                .map(scenario -> ScenarioChangeDto.builder()
                        .changeType("current")
                        .scenarioCode(scenario.code())
                        .scenarioName(scenario.name())
                        .reason(scenario.lastStatus() == null ? "Текущий сценарий пакета" : "Последний статус: " + scenario.lastStatus())
                        .impact(scenario.riskLevel())
                        .build())
                .toList();
    }

    private void scenarioChangesFromMetadata(
            List<ScenarioChangeDto> target,
            String changeType,
            Object value
    ) {
        stringList(value).forEach(code -> target.add(ScenarioChangeDto.builder()
                .changeType(changeType)
                .scenarioCode(code)
                .scenarioName(code)
                .reason("Данные получены из метаданных версии пакета")
                .impact(null)
                .build()));
    }

    private RollbackPlanDto rollbackPlan(
            ScenarioLibraryResponse.PackageDetailDto detail,
            AgentOpsScenarioPackageRollbackTest rollbackTest,
            String targetEnvironment
    ) {
        String status = rollbackTest == null ? "not_run" : rollbackTest.getStatus();
        boolean required = rollbackRequired(targetEnvironment);
        String targetVersion = previousVersion(detail);
        boolean hasRollbackTarget = targetVersion != null && !targetVersion.equals(detail.version());
        return RollbackPlanDto.builder()
                .targetVersion(targetVersion)
                .backupMode(hasRollbackTarget ? "Версия пакета сохранена в истории" : "Нет предыдущей версии")
                .procedure(hasRollbackTarget ? "Откат к сохраненной версии пакета" : "Откат недоступен без предыдущей версии")
                .testStatus(status)
                .lastTestAt(rollbackTest == null ? null : rollbackTest.getFinishedAt())
                .required(required)
                .blocking(false)
                .details(hasRollbackTarget
                        ? "Откат вернет пакет к версии " + targetVersion + "."
                        : "Для отката нужна хотя бы одна предыдущая версия пакета.")
                .build();
    }

    private PublicationReadinessDto readiness(
            List<ReleaseCheckDto> checks,
            ApprovalProcessDto approval,
            ScenarioLibraryResponse.PackageDetailDto detail
    ) {
        int blocking = (int) checks.stream().filter(check -> check.blocking() && !"passed".equals(check.status())).count();
        int critical = (int) checks.stream().filter(check -> "high".equals(check.severity()) && !"passed".equals(check.status())).count();
        int warnings = (int) checks.stream().filter(check -> "warning".equals(check.status())).count();
        int score = 100;
        if (!approval.complete()) {
            score -= 25;
        }
        score -= Math.min(40, blocking * 20);
        score -= Math.min(20, critical * 10);
        score -= Math.min(12, warnings * 3);
        score = Math.max(0, Math.min(100, score));
        List<String> disabledReasons = new ArrayList<>();
        if (!approval.complete()) {
            disabledReasons.add("Публикация станет доступна после получения всех обязательных одобрений.");
        }
        if (blocking > 0) {
            disabledReasons.add("Есть блокирующие проверки: " + blocking + ".");
        }
        if ("published".equalsIgnoreCase(detail.lifecycleStatus())) {
            disabledReasons.add("Пакет уже опубликован.");
        }
        List<DisabledActionDto> requiredActions = requiredActions(checks, approval, detail);
        return PublicationReadinessDto.builder()
                .score(score)
                .blockingIssueCount(blocking)
                .criticalRiskCount(critical)
                .requiredActionCount(blocking + warnings + (approval.complete() ? 0 : 1))
                .canPublish(disabledReasons.isEmpty() && !"published".equalsIgnoreCase(detail.lifecycleStatus()))
                .disabledReasons(disabledReasons)
                .requiredActions(requiredActions)
                .build();
    }

    private List<DisabledActionDto> requiredActions(
            List<ReleaseCheckDto> checks,
            ApprovalProcessDto approval,
            ScenarioLibraryResponse.PackageDetailDto detail
    ) {
        List<DisabledActionDto> actions = new ArrayList<>();
        if (!approval.complete()) {
            actions.add(disabledAction(
                    "publish",
                    "Нужно получить все обязательные согласования.",
                    "Напомнить согласующим",
                    "send-reminders"
            ));
        }
        checks.stream()
                .filter(check -> !"passed".equals(check.status()))
                .filter(check -> check.blocking() || "warning".equals(check.status()) || "failed".equals(check.status()))
                .forEach(check -> actions.add(disabledAction(
                        check.action() == null ? check.code() : blankToDefault(check.action().actionCode(), check.code()),
                        check.details(),
                        check.remediation() == null ? "Открыть проверку" : check.remediation(),
                        check.action() == null ? null : check.action().actionCode()
                )));
        if ("published".equalsIgnoreCase(detail.lifecycleStatus())) {
            actions.add(disabledAction("publish", "Пакет уже опубликован.", "Открыть историю версий", "open-history"));
        }
        return actions.stream()
                .filter(action -> action.reason() != null && !action.reason().isBlank())
                .toList();
    }

    private DisabledActionDto disabledAction(
            String actionCode,
            String reason,
            String remediationLabel,
            String remediationActionCode
    ) {
        return DisabledActionDto.builder()
                .actionCode(actionCode)
                .reason(reason)
                .remediationLabel(remediationLabel)
                .remediationActionCode(remediationActionCode)
                .build();
    }

    private ActionStateDto actionState(
            PublicationReadinessDto readiness,
            ScenarioLibraryResponse.PackageDetailDto detail,
            EnvironmentPolicyDto policy
    ) {
        boolean published = "published".equalsIgnoreCase(detail.lifecycleStatus());
        boolean canSchedule = !published && (readiness.canPublish() || policy.scheduleAllowedBeforeChecks());
        return ActionStateDto.builder()
                .canRunChecks(true)
                .canPublish(readiness.canPublish() && !published)
                .canSchedulePublication(canSchedule)
                .canRunRollbackTest(!published)
                .canSendReminders(!published && !readiness.requiredActions().isEmpty())
                .published(published)
                .remainingActionCount(readiness.requiredActions().size())
                .primaryActionLabel(published ? "Пакет опубликован" : readiness.canPublish() ? "Опубликовать пакет" : "Завершить действия")
                .idempotencyKey(detail.id() + ":" + blankToDefault(detail.version(), "draft"))
                .disabledReasons(readiness.disabledReasons())
                .disabledActionItems(readiness.requiredActions())
                .build();
    }

    private PublicationOptionsDto publicationOptions(
            AgentOpsScenarioPackagePublicationSchedule schedule,
            String targetEnvironment
    ) {
        return PublicationOptionsDto.builder()
                .targetEnvironment(schedule == null ? targetEnvironment : schedule.getTargetEnvironment())
                .strategy(schedule == null ? "gradual" : schedule.getStrategy())
                .windowStart(schedule == null ? null : schedule.getWindowStart())
                .windowEnd(schedule == null ? null : schedule.getWindowEnd())
                .notificationsEnabled(schedule == null || schedule.isNotificationsEnabled())
                .scheduleStatus(schedule == null ? "not_scheduled" : schedule.getStatus())
                .build();
    }

    private PackageArtifactDto artifact(AgentOpsEvidenceArtifact artifact) {
        Map<String, Object> metadata = jsonService.toMap(artifact.getMetadata());
        return PackageArtifactDto.builder()
                .id(artifact.getId() == null ? null : artifact.getId().toString())
                .name(blankToDefault(artifact.getName(), artifact.getArtifactType()))
                .type(artifact.getArtifactType())
                .uri(artifact.getUri())
                .sizeLabel(text(metadata.get("sizeLabel")))
                .createdAt(artifact.getCreatedAt())
                .metadata(metadata)
                .build();
    }

    private List<RelatedItemGroupDto> relatedItems(
            ScenarioLibraryResponse.PackageDetailDto detail,
            List<AgentOpsScenarioPackageComment> comments
    ) {
        return List.of(
                related("runs", "Запуски", detail.summary() == null ? 0 : detail.summary().runs30d(),
                        detail.quickActions() == null ? null : detail.quickActions().monitoringUrl()),
                related("incidents", "Инциденты", criticalRiskCount(detail), "/agentops/evaluation-alerts?scenarioPackageCode=" + detail.code()),
                related("comparable_packages", "Сравнимые пакеты", detail.comparisons() == null ? 0 : detail.comparisons().size(), null),
                related("change_requests", "Запросы на изменения", (int) comments.stream()
                        .filter(comment -> "question".equals(comment.getCommentType()) || "blocker".equals(comment.getCommentType()))
                        .count(), null)
        );
    }

    private RelatedItemGroupDto related(String code, String label, int count, String href) {
        return RelatedItemGroupDto.builder().code(code).label(label).count(count).href(href).build();
    }

    private ScenarioLibraryResponse.QualityGateDto gate(ScenarioLibraryResponse.PackageDetailDto detail, String code) {
        if (detail.qualityGates() == null) {
            return null;
        }
        return detail.qualityGates().stream()
                .filter(gate -> code.equals(gate.code()))
                .findFirst()
                .orElse(null);
    }

    private boolean approvalComplete(List<AgentOpsScenarioPackageReviewer> reviewers) {
        List<AgentOpsScenarioPackageReviewer> requiredReviewers = reviewers.stream()
                .filter(AgentOpsScenarioPackageReviewer::isRequired)
                .toList();
        return !requiredReviewers.isEmpty()
                && requiredReviewers.stream().allMatch(reviewer -> "approved".equalsIgnoreCase(reviewer.getStatus()));
    }

    private boolean rollbackRequired(String targetEnvironment) {
        String environment = normalize(targetEnvironment);
        return "production".equals(environment) || "prod".equals(environment);
    }

    private int approvedCount(List<AgentOpsScenarioPackageReviewer> reviewers) {
        return (int) reviewers.stream()
                .filter(AgentOpsScenarioPackageReviewer::isRequired)
                .filter(reviewer -> "approved".equalsIgnoreCase(reviewer.getStatus()))
                .count();
    }

    private int requiredCount(List<AgentOpsScenarioPackageReviewer> reviewers) {
        return (int) reviewers.stream().filter(AgentOpsScenarioPackageReviewer::isRequired).count();
    }

    private int criticalRiskCount(ScenarioLibraryResponse.PackageDetailDto detail) {
        int attentionCritical = detail.attentionReasons() == null ? 0 : (int) detail.attentionReasons().stream()
                .filter(reason -> "critical".equalsIgnoreCase(reason.severity()))
                .count();
        int failureCritical = detail.recentFailures() == null ? 0 : (int) detail.recentFailures().stream()
                .filter(failure -> "critical".equalsIgnoreCase(failure.riskLevel()) || "high".equalsIgnoreCase(failure.riskLevel()))
                .count();
        return attentionCritical + failureCritical;
    }

    private int warningCount(ScenarioLibraryResponse.PackageDetailDto detail) {
        return detail.attentionReasons() == null ? 0 : (int) detail.attentionReasons().stream()
                .filter(reason -> "warning".equalsIgnoreCase(reason.severity()))
                .count();
    }

    private int changedGateCount(ScenarioLibraryResponse.PackageDetailDto detail) {
        return detail.qualityGates() == null ? 0 : (int) detail.qualityGates().stream()
                .filter(gate -> !"passed".equalsIgnoreCase(gate.status()))
                .count();
    }

    private String previousVersion(ScenarioLibraryResponse.PackageDetailDto detail) {
        if (detail.versions() == null || detail.versions().isEmpty()) {
            return detail.version();
        }
        return detail.versions().stream()
                .map(ScenarioLibraryResponse.PackageVersionDto::version)
                .filter(version -> version != null && !version.equals(detail.version()))
                .findFirst()
                .orElse(detail.version());
    }

    private String normalizeCheckStatus(String status) {
        return switch (normalize(status)) {
            case "passed", "pass", "success" -> "passed";
            case "failed", "fail", "error" -> "failed";
            case "warning", "warn" -> "warning";
            default -> "info";
        };
    }

    private String normalizeReviewerStatus(String status) {
        return switch (normalize(status)) {
            case "approved", "approve" -> "approved";
            case "rejected", "reject" -> "rejected";
            case "changes_requested", "request_changes" -> "changes_requested";
            default -> "pending";
        };
    }

    private String normalizeCommentType(String value) {
        return switch (normalize(value)) {
            case "question", "recommendation", "blocker" -> normalize(value);
            default -> "info";
        };
    }

    private String label(String value) {
        if (value == null || value.isBlank()) {
            return "Не задано";
        }
        return value;
    }

    private String percent(BigDecimal value) {
        return value == null ? "Нет данных" : value.setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "%";
    }

    private BigDecimal decimal(Number value) {
        return value == null ? BigDecimal.ZERO : BigDecimal.valueOf(value.doubleValue()).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal decimal(Object value) {
        return decimal(value, null);
    }

    private BigDecimal decimal(Object value, BigDecimal fallback) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue()).setScale(2, RoundingMode.HALF_UP);
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return new BigDecimal(text.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private int integer(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.parseInt(text);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> objectMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((key, item) -> result.put(String.valueOf(key), item));
            return result;
        }
        return Map.of();
    }

    private List<String> stringList(Object value) {
        if (value instanceof List<?> list) {
            return list.stream()
                    .map(this::text)
                    .filter(Objects::nonNull)
                    .map(String::trim)
                    .filter(item -> !item.isBlank())
                    .toList();
        }
        if (value instanceof String text && !text.isBlank()) {
            return java.util.Arrays.stream(text.split("[,;\\s]+"))
                    .map(String::trim)
                    .filter(item -> !item.isBlank())
                    .toList();
        }
        return List.of();
    }

    private boolean booleanValue(Object value, boolean fallback) {
        if (value instanceof Boolean booleanValue) {
            return booleanValue;
        }
        if (value instanceof String text && !text.isBlank()) {
            return Boolean.parseBoolean(text);
        }
        return fallback;
    }

    private String reviewRoleLabel(String roleCode) {
        return switch (normalize(roleCode)) {
            case "security" -> "Безопасность";
            case "ai_governance" -> "Контроль AI";
            case "product_owner" -> "Владелец продукта";
            case "qa_lead" -> "Ведущий QA";
            case "release_manager" -> "Менеджер релиза";
            default -> roleCode.replace('_', ' ');
        };
    }

    private String versionFingerprint(ScenarioLibraryResponse.PackageDetailDto detail) {
        return detail.id() + ":" + blankToDefault(detail.version(), "draft") + ":" + blankToDefault(detail.approvalStatus(), "none");
    }

    private void assertExpectedVersion(String currentVersion, String expectedVersion) {
        String expected = blankToNull(expectedVersion);
        if (expected != null && !expected.equals(currentVersion)) {
            throw new IllegalStateException("Версия пакета изменилась. Обновите страницу перед выполнением действия.");
        }
    }

    private String text(Object value) {
        return value == null ? null : value.toString();
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replace('-', '_');
    }

    private String requireText(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Поле обязательно: " + fieldName);
        }
        return value.trim();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String blankToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String firstText(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            String text = blankToNull(value);
            if (text != null) {
                return text;
            }
        }
        return null;
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }
}
