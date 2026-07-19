package com.svedentsov.qa.orchestration.runtime.postrun;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;

/**
 * Описывает вложенный компонент Post Run Review Service, используемый в контуре post-run анализа agent runtime.
 */
@Service
public class PostRunReviewService {

    private static final String EMPTY_JSON_ARRAY = "[]";
    private static final int MAX_CANCEL_REASON_LENGTH = 80;
    private static final int MAX_CANCEL_ACTOR_LENGTH = 160;

    private final PostRunReviewRepository repository;
    private final R2dbcEntityTemplate entityTemplate;
    private final PostRunReviewProperties properties;
    private final PostRunReviewAuditService auditService;
    private final PostRunReviewMetrics metrics;
    private final PostRunReviewWorkRepository workRepository;
    private final Clock clock;

    public PostRunReviewService(
            PostRunReviewRepository repository,
            R2dbcEntityTemplate entityTemplate,
            PostRunReviewProperties properties,
            PostRunReviewAuditService auditService,
            PostRunReviewMetrics metrics
    ) {
        this(repository, entityTemplate, properties, auditService, metrics, null, Clock.systemUTC());
    }

    @Autowired
    public PostRunReviewService(
            PostRunReviewRepository repository,
            R2dbcEntityTemplate entityTemplate,
            PostRunReviewProperties properties,
            PostRunReviewAuditService auditService,
            PostRunReviewMetrics metrics,
            PostRunReviewWorkRepository workRepository
    ) {
        this(repository, entityTemplate, properties, auditService, metrics, workRepository, Clock.systemUTC());
    }

    PostRunReviewService(
            PostRunReviewRepository repository,
            R2dbcEntityTemplate entityTemplate,
            PostRunReviewProperties properties,
            Clock clock
    ) {
        this(repository, entityTemplate, properties, PostRunReviewAuditService.noop(), PostRunReviewMetrics.noop(), null, clock);
    }

    PostRunReviewService(
            PostRunReviewRepository repository,
            R2dbcEntityTemplate entityTemplate,
            PostRunReviewProperties properties,
            PostRunReviewWorkRepository workRepository,
            Clock clock
    ) {
        this(repository, entityTemplate, properties, PostRunReviewAuditService.noop(),
                PostRunReviewMetrics.noop(), workRepository, clock);
    }

    PostRunReviewService(
            PostRunReviewRepository repository,
            R2dbcEntityTemplate entityTemplate,
            PostRunReviewProperties properties,
            PostRunReviewAuditService auditService,
            PostRunReviewMetrics metrics,
            PostRunReviewWorkRepository workRepository,
            Clock clock
    ) {
        this.repository = repository;
        this.entityTemplate = entityTemplate;
        this.properties = properties == null ? new PostRunReviewProperties() : properties;
        this.auditService = auditService == null ? PostRunReviewAuditService.noop() : auditService;
        this.metrics = metrics == null ? PostRunReviewMetrics.noop() : metrics;
        this.workRepository = workRepository;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    public Mono<PostRunReviewRecord> queue(PostRunReviewRequest request) {
        if (request == null || request.trajectoryId() == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать trajectoryId для post-run review"));
        }
        String reviewerVersion = reviewerVersion();
        String fingerprint = normalizedFingerprint(request.runtimeModeFingerprint());
        if (request.force()) {
            return Mono.defer(() -> durableWork().nextGeneration())
                    .flatMap(generation -> insertQueued(request, reviewerVersion, fingerprint, generation));
        }
        Mono<PostRunReviewRecord> latest = latest(request.trajectoryId(), reviewerVersion, fingerprint);
        return latest.switchIfEmpty(Mono.defer(() -> insertQueued(
                        request,
                        reviewerVersion,
                        fingerprint,
                        0L
                )
                // The database uniqueness constraint is the final idempotency boundary.
                // A concurrent listener that lost the insert race returns the winner.
                .onErrorResume(DataIntegrityViolationException.class, ignored -> latest)));
    }

    Mono<PostRunReviewRecord> markRunning(UUID reviewId) {
        Instant now = Instant.now(clock);
        return getRequired(reviewId)
                .flatMap(record -> {
                    record.setStatus(PostRunReviewStatus.RUNNING.name());
                    record.setPhase(PostRunReviewPhase.PREPARING.name());
                    int attempts = record.getAttemptCount() == null ? 0 : record.getAttemptCount();
                    int maxAttempts = record.getMaxAttempts() == null
                            ? Math.max(1, properties.getRetryLimit() + 1)
                            : record.getMaxAttempts();
                    if (attempts >= maxAttempts || attempts >= 100) {
                        return Mono.error(new IllegalStateException("Post-run review retry limit is exhausted"));
                    }
                    record.setAttemptCount(attempts + 1);
                    record.setMaxAttempts(Math.min(100, Math.max(maxAttempts, attempts + 1)));
                    record.setGeneration(generation(record));
                    record.setClaimedBy("legacy-post-run-service");
                    record.setClaimToken(UUID.randomUUID());
                    record.setClaimedAt(now);
                    record.setHeartbeatAt(now);
                    record.setLeaseExpiresAt(now.plus(positive(properties.getLeaseTtl(), java.time.Duration.ofMinutes(2))));
                    record.setStartedAt(now);
                    record.setUpdatedAt(now);
                    return saveWithAudit(record, "RUNNING", null, null, Map.of(
                            "traceEvent", "post_run_review_running"
                    ));
                })
                .doOnNext(metrics::recordRunning);
    }

    Mono<PostRunReviewRecord> attachEvidence(UUID reviewId, String evidenceSummary) {
        Instant now = Instant.now(clock);
        return getRequired(reviewId)
                .flatMap(record -> {
                    record.setEvidenceSummary(trimToNull(evidenceSummary));
                    record.setUpdatedAt(now);
                    return saveWithAudit(record, "EVIDENCE_ATTACHED", null, "evidence summary attached", Map.of(
                            "traceEvent", "post_run_review_evidence_attached",
                            "summaryPresent", record.getEvidenceSummary() != null
                    ));
                });
    }

    Mono<PostRunReviewRecord> complete(
            UUID reviewId,
            PostRunReviewOutcome outcome,
            String evidenceSummary,
            String candidateRefsJson
    ) {
        Instant now = Instant.now(clock);
        return getRequired(reviewId)
                .flatMap(record -> {
                    record.setStatus(PostRunReviewStatus.COMPLETED.name());
                    record.setOutcome((outcome == null ? PostRunReviewOutcome.NO_OP : outcome).name());
                    record.setEvidenceSummary(trimToNull(evidenceSummary));
                    record.setCandidateRefsJson(hasText(candidateRefsJson) ? candidateRefsJson.trim() : EMPTY_JSON_ARRAY);
                    record.setFailureType(null);
                    record.setFailureMessage(null);
                    record.setCompletedAt(now);
                    record.setPhase(PostRunReviewPhase.TERMINAL.name());
                    record.setAvailableAt(now);
                    clearClaim(record);
                    record.setUpdatedAt(now);
                    return saveWithAudit(record, "COMPLETED", null, "post-run review completed", Map.of(
                            "traceEvent", "post_run_review_completed",
                            "outcome", record.getOutcome(),
                            "candidateRefsPresent", hasText(record.getCandidateRefsJson())
                    ));
                })
                .doOnNext(metrics::recordCompleted);
    }

    Mono<PostRunReviewRecord> skip(UUID reviewId, String reason) {
        Instant now = Instant.now(clock);
        return getRequired(reviewId)
                .flatMap(record -> {
                    record.setStatus(PostRunReviewStatus.SKIPPED.name());
                    record.setOutcome(PostRunReviewOutcome.SKIPPED_BY_POLICY.name());
                    record.setFailureType(PostRunReviewFailureTypes.SKIPPED_BY_POLICY);
                    record.setFailureMessage(trimToNull(reason));
                    record.setCompletedAt(now);
                    record.setPhase(PostRunReviewPhase.TERMINAL.name());
                    record.setAvailableAt(now);
                    clearClaim(record);
                    record.setUpdatedAt(now);
                    return saveWithAudit(record, "SKIPPED", null, reason, Map.of(
                            "traceEvent", "post_run_review_skipped",
                            "outcome", record.getOutcome()
                    ));
                })
                .doOnNext(metrics::recordSkipped);
    }

    Mono<PostRunReviewRecord> fail(UUID reviewId, String failureType, String message, boolean retryable) {
        return fail(reviewId, failureType, message, retryable, null);
    }

    Mono<PostRunReviewRecord> fail(
            UUID reviewId,
            String failureType,
            String message,
            boolean retryable,
            String candidateRefsJson
    ) {
        Instant now = Instant.now(clock);
        return getRequired(reviewId)
                .flatMap(record -> {
                    int retries = record.getRetryCount() == null ? 0 : record.getRetryCount();
                    boolean retryAllowed = retryable && retries < properties.getRetryLimit();
                    record.setStatus(retryAllowed
                            ? PostRunReviewStatus.FAILED_RETRYABLE.name()
                            : PostRunReviewStatus.FAILED_FINAL.name());
                    record.setOutcome(PostRunReviewOutcome.FAILED.name());
                    record.setFailureType(hasText(failureType) ? failureType.trim() : PostRunReviewFailureTypes.STORAGE_UNAVAILABLE);
                    record.setFailureMessage(trimToNull(message));
                    if (hasText(candidateRefsJson)) {
                        record.setCandidateRefsJson(candidateRefsJson.trim());
                    }
                    record.setNextRetryAt(retryAllowed ? now.plus(properties.getRetryDelay()) : null);
                    record.setAvailableAt(retryAllowed ? now.plus(properties.getRetryDelay()) : now);
                    record.setPhase(retryAllowed
                            ? resumablePhase(record)
                            : PostRunReviewPhase.TERMINAL.name());
                    record.setCompletedAt(now);
                    clearClaim(record);
                    record.setUpdatedAt(now);
                    return saveWithAudit(record, "FAILED", null, message, Map.of(
                            "traceEvent", "post_run_review_failed",
                            "failureType", record.getFailureType(),
                            "retryable", retryAllowed,
                            "retryCount", retries
                    ));
                })
                .doOnNext(metrics::recordFailed);
    }

    public Mono<PostRunReviewRecord> retry(UUID reviewId) {
        if (reviewId == null) {
            return Mono.error(new IllegalArgumentException("Need reviewId for post-run review retry"));
        }
        String derivationKey = sha256("MANUAL_RETRY|" + reviewId);
        return derivedReview(reviewId, "MANUAL_RETRY", derivationKey)
                .switchIfEmpty(Mono.defer(() -> getRequired(reviewId)
                        .flatMap(record -> {
                            if (PostRunReviewStatus.FAILED_FINAL.name().equals(record.getStatus())
                                    && PostRunReviewFailureTypes.RETRY_LIMIT_EXCEEDED.equals(record.getFailureType())) {
                                return Mono.just(record);
                            }
                            if (!PostRunReviewStatus.FAILED_RETRYABLE.name().equals(record.getStatus())) {
                                return Mono.error(new IllegalStateException(
                                        "Повторить можно только свободный FAILED_RETRYABLE post-run review"));
                            }
                            int retries = record.getRetryCount() == null ? 0 : record.getRetryCount();
                            if (retries >= properties.getRetryLimit()) {
                                return durableWork().finalizeRetryLimit(reviewId)
                                        .switchIfEmpty(Mono.error(new IllegalStateException(
                                                "Post-run review changed while retry limit was finalized")))
                                        .flatMap(repository::findById)
                                        .switchIfEmpty(Mono.error(new IllegalStateException(
                                                "Finalized post-run review disappeared")))
                                        .doOnNext(saved -> metrics.recordRetry(saved, "limit_exceeded"));
                            }
                            return durableWork().deriveManualRetry(
                                            reviewId,
                                            UUID.randomUUID(),
                                            derivationKey,
                                            Math.max(1, properties.getRetryLimit() + 1))
                                    .switchIfEmpty(durableWork().findDerivedReviewId(
                                            reviewId, "MANUAL_RETRY", derivationKey))
                                    .switchIfEmpty(Mono.error(new IllegalStateException(
                                            "Post-run review changed while manual retry was derived")))
                                    .flatMap(repository::findById)
                                    .switchIfEmpty(Mono.error(new IllegalStateException(
                                            "Derived post-run review disappeared")))
                                    .doOnNext(saved -> metrics.recordRetry(saved, "queued"));
                        })));
    }

    public Mono<PostRunReviewRecord> replay(PostRunReviewReplayCommand command) {
        if (command == null || command.reviewId() == null) {
            return Mono.error(new IllegalArgumentException("Need reviewId for post-run review replay"));
        }
        if (!command.hasAdminApproval()) {
            return Mono.error(new IllegalStateException("post_run_review_replay_requires_admin_approval"));
        }
        return getRequired(command.reviewId())
                .flatMap(record -> {
                    if (command.dryRun()) {
                        return auditService.record(record, "REPLAY_DRY_RUN", command.safeActor(), command.safeReason(), Map.of(
                                "traceEvent", "post_run_review_replay_requested",
                                "approvalScope", command.safeApprovalScope(),
                                "force", command.force(),
                                "dryRun", true,
                                "status", record.getStatus()
                        )).thenReturn(record)
                                .doOnNext(saved -> metrics.recordReplay(saved, "dry_run", command.safeApprovalScope()));
                    }
                    if (!replayable(record.getStatus())) {
                        return Mono.error(new IllegalStateException(
                                "Manual replay requires a terminal post-run review"));
                    }
                    String derivationKey = replayDerivationKey(command);
                    return derivedReview(command.reviewId(), "MANUAL_REPLAY", derivationKey)
                            .switchIfEmpty(Mono.defer(() -> durableWork().deriveApprovedReplay(
                                            command.reviewId(),
                                            UUID.randomUUID(),
                                            derivationKey,
                                            command.safeActor(),
                                            command.safeReason(),
                                            command.safeApprovalScope(),
                                            Math.max(1, properties.getRetryLimit() + 1))
                                    .switchIfEmpty(durableWork().findDerivedReviewId(
                                            command.reviewId(), "MANUAL_REPLAY", derivationKey))
                                    .switchIfEmpty(Mono.error(new IllegalStateException(
                                            "Post-run review changed while approved replay was derived")))
                                    .flatMap(repository::findById)
                                    .switchIfEmpty(Mono.error(new IllegalStateException(
                                            "Derived post-run review disappeared")))))
                            .doOnNext(saved -> metrics.recordReplay(
                                    saved, "queued", command.safeApprovalScope()));
                });
    }

    public Flux<PostRunReviewRecord> list(PostRunReviewQuery query) {
        PostRunReviewQuery safe = query == null ? new PostRunReviewQuery(null, null, null, null, 100) : query;
        return repository.findAllByOrderByCreatedAtDesc()
                .filter(record -> matches(record, safe))
                .take(safe.limit());
    }

    public Mono<PostRunReviewRecord> get(UUID reviewId) {
        return getRequired(reviewId);
    }

    public Mono<PostRunReviewRecord> cancel(UUID reviewId, String requestedBy, String reason) {
        if (workRepository == null) {
            return Mono.error(new IllegalStateException("Durable post-run work repository is required"));
        }
        String safeActor = requestedBy == null ? "" : requestedBy.trim();
        if (safeActor.isEmpty() || safeActor.length() > MAX_CANCEL_ACTOR_LENGTH) {
            return Mono.error(new IllegalArgumentException(
                    "Cancel actor must contain 1.." + MAX_CANCEL_ACTOR_LENGTH + " characters"
            ));
        }
        String safeReason = !hasText(reason) ? "USER_REQUESTED" : reason.trim();
        if (safeReason.length() > MAX_CANCEL_REASON_LENGTH) {
            return Mono.error(new IllegalArgumentException(
                    "Cancel reason must not exceed " + MAX_CANCEL_REASON_LENGTH + " characters"
            ));
        }
        return getRequired(reviewId)
                .flatMap(existing -> {
                    if (existing.getCancelRequestedAt() != null) {
                        return matchingCancellation(existing, safeActor, safeReason)
                                ? Mono.just(existing)
                                : cancellationConflict(reviewId);
                    }
                    if (PostRunReviewStatus.RUNNING.name().equals(existing.getStatus())
                            || PostRunReviewStatus.QUEUED.name().equals(existing.getStatus())
                            || PostRunReviewStatus.FAILED_RETRYABLE.name().equals(existing.getStatus())) {
                        return workRepository.requestCancellation(reviewId, safeActor, safeReason)
                                .defaultIfEmpty(false)
                                .flatMap(updated -> updated
                                        ? getRequired(reviewId)
                                        : getRequired(reviewId).flatMap(current ->
                                                matchingCancellation(current, safeActor, safeReason)
                                                        ? Mono.just(current)
                                                        : cancellationConflict(reviewId)));
                    }
                    return cancellationConflict(reviewId);
                });
    }

    private boolean matchingCancellation(PostRunReviewRecord record, String actor, String reason) {
        return record != null
                && record.getCancelRequestedAt() != null
                && actor.equals(record.getCancelRequestedBy())
                && reason.equals(record.getCancelReasonCode());
    }

    private <T> Mono<T> cancellationConflict(UUID reviewId) {
        return Mono.error(new IllegalStateException(
                "Post-run review " + reviewId + " is not cancellable or has a different cancellation request"
        ));
    }

    private Mono<PostRunReviewRecord> insertQueued(
            PostRunReviewRequest request,
            String reviewerVersion,
            String runtimeModeFingerprint,
            long generation
    ) {
        Instant now = Instant.now(clock);
        PostRunReviewRecord record = new PostRunReviewRecord();
        record.setId(UUID.randomUUID());
        record.setTrajectoryId(request.trajectoryId());
        record.setSourceTaskId(request.sourceTaskId());
        record.setTenantId(trimToNull(request.tenantId()));
        record.setProjectId(trimToNull(request.projectId()));
        record.setWorkspaceId(trimToNull(request.workspaceId()));
        record.setSessionId(trimToNull(request.sessionId()));
        record.setRuntimeModeId(trimToNull(request.runtimeModeId()));
        record.setRuntimeModeFingerprint(runtimeModeFingerprint);
        record.setReviewerVersion(reviewerVersion);
        record.setSource(trimToNull(request.source()));
        record.setStatus(PostRunReviewStatus.QUEUED.name());
        record.setCandidateRefsJson(EMPTY_JSON_ARRAY);
        record.setRetryCount(0);
        record.setGeneration(Math.max(0L, generation));
        record.setPhase(PostRunReviewPhase.PREPARING.name());
        record.setAvailableAt(now);
        record.setAttemptCount(0);
        record.setMaxAttempts(Math.max(1, properties.getRetryLimit() + 1));
        record.setOptimisticVersion(0L);
        record.setEvidenceGateVerdict(PostRunQualityGateVerdict.NOT_EVALUATED.name());
        record.setEvidencePolicyVersion(PostRunEvidencePackageStore.SCHEMA_VERSION);
        record.setCreatedAt(now);
        record.setUpdatedAt(now);
        return entityTemplate.insert(PostRunReviewRecord.class).using(record)
                .flatMap(saved -> auditService.record(saved, "QUEUED", null, "post-run review queued", Map.of(
                        "traceEvent", "post_run_review_queued",
                        "source", nullToEmpty(saved.getSource()),
                        "runtimeModeId", nullToEmpty(saved.getRuntimeModeId())
                )).thenReturn(saved))
                .doOnNext(metrics::recordQueued);
    }

    private Mono<PostRunReviewRecord> latest(UUID trajectoryId, String reviewerVersion, String fingerprint) {
        return repository.findFirstByTrajectoryIdAndReviewerVersionAndRuntimeModeFingerprintOrderByGenerationDescCreatedAtDesc(
                trajectoryId,
                reviewerVersion,
                fingerprint
        );
    }

    private void clearClaim(PostRunReviewRecord record) {
        record.setClaimedBy(null);
        record.setClaimToken(null);
        record.setClaimedAt(null);
        record.setLeaseExpiresAt(null);
        record.setHeartbeatAt(null);
    }

    private String resumablePhase(PostRunReviewRecord record) {
        return hasText(record.getReviewerOutputJson())
                ? PostRunReviewPhase.OUTPUT_PERSISTED.name()
                : PostRunReviewPhase.PREPARING.name();
    }

    private long generation(PostRunReviewRecord record) {
        return record == null || record.getGeneration() == null ? 0L : Math.max(0L, record.getGeneration());
    }

    private java.time.Duration positive(java.time.Duration value, java.time.Duration fallback) {
        return value == null || value.isZero() || value.isNegative() ? fallback : value;
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private Mono<PostRunReviewRecord> saveWithAudit(
            PostRunReviewRecord record,
            String eventType,
            String actor,
            String reason,
            Map<String, Object> details
    ) {
        return repository.save(record)
                .flatMap(saved -> auditService.record(saved, eventType, actor, reason, details).thenReturn(saved));
    }

    private Mono<PostRunReviewRecord> getRequired(UUID reviewId) {
        if (reviewId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать ID post-run review"));
        }
        return repository.findById(reviewId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Post-run review не найден: " + reviewId)));
    }

    private PostRunReviewWorkRepository durableWork() {
        if (workRepository == null) {
            throw new IllegalStateException("Durable post-run work repository is required");
        }
        return workRepository;
    }

    private Mono<PostRunReviewRecord> derivedReview(UUID sourceReviewId, String kind, String derivationKey) {
        return durableWork().findDerivedReviewId(sourceReviewId, kind, derivationKey)
                .flatMap(derivedReviewId -> repository.findById(derivedReviewId)
                        .switchIfEmpty(Mono.error(new IllegalStateException(
                                "Derived post-run review disappeared"))));
    }

    private boolean replayable(String status) {
        return PostRunReviewStatus.COMPLETED.name().equals(status)
                || PostRunReviewStatus.SKIPPED.name().equals(status)
                || PostRunReviewStatus.FAILED_FINAL.name().equals(status)
                || PostRunReviewStatus.CANCELLED.name().equals(status)
                || PostRunReviewStatus.RECOVERY_ACTION_REQUIRED.name().equals(status);
    }

    private String replayDerivationKey(PostRunReviewReplayCommand command) {
        return sha256(String.join("\u0000",
                "MANUAL_REPLAY",
                command.reviewId().toString(),
                command.safeApprovalScope(),
                command.safeActor(),
                command.safeReason()));
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is not available", impossible);
        }
    }

    private String reviewerVersion() {
        return hasText(properties.getReviewerVersion()) ? properties.getReviewerVersion().trim() : "v1";
    }

    private String normalizedFingerprint(String fingerprint) {
        return hasText(fingerprint) ? fingerprint.trim() : "";
    }

    private String trimToNull(String value) {
        return hasText(value) ? value.trim() : null;
    }

    private boolean matches(PostRunReviewRecord record, PostRunReviewQuery query) {
        if (record == null) {
            return false;
        }
        return matchesText(record.getStatus(), query.status())
                && matchesText(record.getOutcome(), query.outcome())
                && matchesText(record.getSource(), query.source())
                && matchesText(record.getRuntimeModeId(), query.runtimeModeId());
    }

    private boolean matchesText(String actual, String expected) {
        if (!hasText(expected)) {
            return true;
        }
        return normalize(actual).equals(normalize(expected));
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
