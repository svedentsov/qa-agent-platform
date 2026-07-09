package com.svedentsov.qa.orchestration.runtime.postrun;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;

/**
 * Описывает вложенный компонент Post Run Review Service, используемый в контуре post-run анализа agent runtime.
 */
@Service
public class PostRunReviewService {

    private static final String EMPTY_JSON_ARRAY = "[]";

    private final PostRunReviewRepository repository;
    private final R2dbcEntityTemplate entityTemplate;
    private final PostRunReviewProperties properties;
    private final PostRunReviewAuditService auditService;
    private final PostRunReviewMetrics metrics;
    private final Clock clock;

    @Autowired
    public PostRunReviewService(
            PostRunReviewRepository repository,
            R2dbcEntityTemplate entityTemplate,
            PostRunReviewProperties properties,
            PostRunReviewAuditService auditService,
            PostRunReviewMetrics metrics
    ) {
        this(repository, entityTemplate, properties, auditService, metrics, Clock.systemUTC());
    }

    PostRunReviewService(
            PostRunReviewRepository repository,
            R2dbcEntityTemplate entityTemplate,
            PostRunReviewProperties properties,
            Clock clock
    ) {
        this(repository, entityTemplate, properties, PostRunReviewAuditService.noop(), PostRunReviewMetrics.noop(), clock);
    }

    PostRunReviewService(
            PostRunReviewRepository repository,
            R2dbcEntityTemplate entityTemplate,
            PostRunReviewProperties properties,
            PostRunReviewAuditService auditService,
            PostRunReviewMetrics metrics,
            Clock clock
    ) {
        this.repository = repository;
        this.entityTemplate = entityTemplate;
        this.properties = properties == null ? new PostRunReviewProperties() : properties;
        this.auditService = auditService == null ? PostRunReviewAuditService.noop() : auditService;
        this.metrics = metrics == null ? PostRunReviewMetrics.noop() : metrics;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    public Mono<PostRunReviewRecord> queue(PostRunReviewRequest request) {
        if (request == null || request.trajectoryId() == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать trajectoryId для post-run review"));
        }
        String reviewerVersion = reviewerVersion();
        String fingerprint = normalizedFingerprint(request.runtimeModeFingerprint());
        if (!request.force()) {
            return repository.findByTrajectoryIdAndReviewerVersionAndRuntimeModeFingerprint(
                            request.trajectoryId(),
                            reviewerVersion,
                            fingerprint
                    )
                    .switchIfEmpty(Mono.defer(() -> insertQueued(request, reviewerVersion, fingerprint)));
        }
        return insertQueued(request, reviewerVersion, fingerprint);
    }

    public Mono<PostRunReviewRecord> markRunning(UUID reviewId) {
        Instant now = Instant.now(clock);
        return getRequired(reviewId)
                .flatMap(record -> {
                    record.setStatus(PostRunReviewStatus.RUNNING.name());
                    record.setStartedAt(now);
                    record.setUpdatedAt(now);
                    return saveWithAudit(record, "RUNNING", null, null, Map.of(
                            "traceEvent", "post_run_review_running"
                    ));
                })
                .doOnNext(metrics::recordRunning);
    }

    public Mono<PostRunReviewRecord> attachEvidence(UUID reviewId, String evidenceSummary) {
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

    public Mono<PostRunReviewRecord> complete(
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
                    record.setUpdatedAt(now);
                    return saveWithAudit(record, "COMPLETED", null, "post-run review completed", Map.of(
                            "traceEvent", "post_run_review_completed",
                            "outcome", record.getOutcome(),
                            "candidateRefsPresent", hasText(record.getCandidateRefsJson())
                    ));
                })
                .doOnNext(metrics::recordCompleted);
    }

    public Mono<PostRunReviewRecord> skip(UUID reviewId, String reason) {
        Instant now = Instant.now(clock);
        return getRequired(reviewId)
                .flatMap(record -> {
                    record.setStatus(PostRunReviewStatus.SKIPPED.name());
                    record.setOutcome(PostRunReviewOutcome.SKIPPED_BY_POLICY.name());
                    record.setFailureType(PostRunReviewFailureTypes.SKIPPED_BY_POLICY);
                    record.setFailureMessage(trimToNull(reason));
                    record.setCompletedAt(now);
                    record.setUpdatedAt(now);
                    return saveWithAudit(record, "SKIPPED", null, reason, Map.of(
                            "traceEvent", "post_run_review_skipped",
                            "outcome", record.getOutcome()
                    ));
                })
                .doOnNext(metrics::recordSkipped);
    }

    public Mono<PostRunReviewRecord> fail(UUID reviewId, String failureType, String message, boolean retryable) {
        return fail(reviewId, failureType, message, retryable, null);
    }

    public Mono<PostRunReviewRecord> fail(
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
                    record.setCompletedAt(now);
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
        Instant now = Instant.now(clock);
        return getRequired(reviewId)
                .flatMap(record -> {
                    if (!PostRunReviewStatus.FAILED_RETRYABLE.name().equals(record.getStatus())) {
                        return Mono.error(new IllegalStateException("Повторить можно только FAILED_RETRYABLE post-run review"));
                    }
                    int retries = record.getRetryCount() == null ? 0 : record.getRetryCount();
                    if (retries >= properties.getRetryLimit()) {
                        record.setStatus(PostRunReviewStatus.FAILED_FINAL.name());
                        record.setFailureType(PostRunReviewFailureTypes.RETRY_LIMIT_EXCEEDED);
                        record.setNextRetryAt(null);
                        record.setUpdatedAt(now);
                        return saveWithAudit(record, "RETRY_LIMIT_EXCEEDED", null, "retry limit exceeded", Map.of(
                                "traceEvent", "post_run_review_retry_refused",
                                "retryCount", retries
                        )).doOnNext(saved -> metrics.recordRetry(saved, "limit_exceeded"));
                    }
                    record.setStatus(PostRunReviewStatus.QUEUED.name());
                    record.setOutcome(null);
                    record.setFailureType(null);
                    record.setFailureMessage(null);
                    record.setRetryCount(retries + 1);
                    record.setNextRetryAt(null);
                    record.setStartedAt(null);
                    record.setCompletedAt(null);
                    record.setUpdatedAt(now);
                    return saveWithAudit(record, "RETRY_QUEUED", null, "manual retry queued", Map.of(
                            "traceEvent", "post_run_review_retry_queued",
                            "retryCount", retries + 1
                    )).doOnNext(saved -> metrics.recordRetry(saved, "queued"));
                });
    }

    public Mono<PostRunReviewRecord> replay(PostRunReviewReplayCommand command) {
        if (command == null || command.reviewId() == null) {
            return Mono.error(new IllegalArgumentException("Need reviewId for post-run review replay"));
        }
        if (!command.hasAdminApproval()) {
            return Mono.error(new IllegalStateException("post_run_review_replay_requires_admin_approval"));
        }
        Instant now = Instant.now(clock);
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
                    int retries = record.getRetryCount() == null ? 0 : record.getRetryCount();
                    record.setStatus(PostRunReviewStatus.QUEUED.name());
                    record.setOutcome(null);
                    record.setFailureType(null);
                    record.setFailureMessage(null);
                    record.setSource("manual_replay");
                    record.setRetryCount(retries + 1);
                    record.setNextRetryAt(null);
                    record.setStartedAt(null);
                    record.setCompletedAt(null);
                    record.setUpdatedAt(now);
                    return saveWithAudit(record, "REPLAY_QUEUED", command.safeActor(), command.safeReason(), Map.of(
                            "traceEvent", "post_run_review_replay_requested",
                            "approvalScope", command.safeApprovalScope(),
                            "force", command.force(),
                            "dryRun", false,
                            "retryCount", retries + 1
                    )).doOnNext(saved -> metrics.recordReplay(saved, "queued", command.safeApprovalScope()));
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

    private Mono<PostRunReviewRecord> insertQueued(
            PostRunReviewRequest request,
            String reviewerVersion,
            String runtimeModeFingerprint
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
        record.setCreatedAt(now);
        record.setUpdatedAt(now);
        return entityTemplate.insert(PostRunReviewRecord.class).using(record)
                .flatMap(saved -> auditService.record(saved, "QUEUED", null, "post-run review queued", Map.of(
                        "traceEvent", "post_run_review_queued",
                        "source", saved.getSource(),
                        "runtimeModeId", saved.getRuntimeModeId()
                )).thenReturn(saved))
                .doOnNext(metrics::recordQueued);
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
