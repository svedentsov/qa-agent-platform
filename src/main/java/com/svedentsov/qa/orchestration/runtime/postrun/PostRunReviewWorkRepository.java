package com.svedentsov.qa.orchestration.runtime.postrun;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

/** PostgreSQL claim/lease/fencing boundary for durable post-run work. */
@Repository
class PostRunReviewWorkRepository {

    private static final String CLAIM_RETURNING = """
            RETURNING review.id AS id,
                      review.generation AS generation,
                      review.claim_token AS claim_token,
                      review.claimed_by AS claimed_by,
                      review.lease_expires_at AS lease_expires_at,
                      review.attempt_count AS attempt_count
            """;

    private final DatabaseClient databaseClient;

    public PostRunReviewWorkRepository(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    public Mono<PostRunReviewClaim> claimNext(String workerId, Duration leaseTtl) {
        UUID token = UUID.randomUUID();
        return databaseClient.sql("""
                        WITH candidate AS (
                            SELECT id
                            FROM agent_post_run_reviews
                            WHERE status IN ('QUEUED', 'FAILED_RETRYABLE')
                              AND available_at <= clock_timestamp()
                              AND attempt_count < max_attempts
                              AND cancel_requested_at IS NULL
                            ORDER BY available_at, created_at, id
                            FOR UPDATE SKIP LOCKED
                            LIMIT 1
                        )
                        UPDATE agent_post_run_reviews review
                        SET status = 'RUNNING',
                            phase = CASE
                                WHEN reviewer_output_json IS NULL THEN 'PREPARING'
                                ELSE 'OUTPUT_PERSISTED'
                            END,
                            claimed_by = :workerId,
                            claim_token = :claimToken,
                            claimed_at = clock_timestamp(),
                            heartbeat_at = clock_timestamp(),
                            lease_expires_at = clock_timestamp()
                                + (:leaseMillis * INTERVAL '1 millisecond'),
                            attempt_count = attempt_count + 1,
                            retry_count = attempt_count,
                            next_retry_at = NULL,
                            started_at = COALESCE(started_at, clock_timestamp()),
                            completed_at = NULL,
                            updated_at = clock_timestamp(),
                            optimistic_version = optimistic_version + 1
                        FROM candidate
                        WHERE review.id = candidate.id
                        """ + CLAIM_RETURNING)
                .bind("workerId", worker(workerId))
                .bind("claimToken", token)
                .bind("leaseMillis", leaseMillis(leaseTtl))
                .map((row, metadata) -> claim(row))
                .one();
    }

    public Mono<PostRunReviewClaim> claim(UUID reviewId, String workerId, Duration leaseTtl) {
        if (reviewId == null) {
            return Mono.empty();
        }
        UUID token = UUID.randomUUID();
        return databaseClient.sql("""
                        UPDATE agent_post_run_reviews review
                        SET status = 'RUNNING',
                            phase = CASE
                                WHEN reviewer_output_json IS NULL THEN 'PREPARING'
                                ELSE 'OUTPUT_PERSISTED'
                            END,
                            claimed_by = :workerId,
                            claim_token = :claimToken,
                            claimed_at = clock_timestamp(),
                            heartbeat_at = clock_timestamp(),
                            lease_expires_at = clock_timestamp()
                                + (:leaseMillis * INTERVAL '1 millisecond'),
                            attempt_count = attempt_count + 1,
                            retry_count = attempt_count,
                            next_retry_at = NULL,
                            started_at = COALESCE(started_at, clock_timestamp()),
                            completed_at = NULL,
                            updated_at = clock_timestamp(),
                            optimistic_version = optimistic_version + 1
                        WHERE id = :reviewId
                          AND status IN ('QUEUED', 'FAILED_RETRYABLE')
                          AND available_at <= clock_timestamp()
                          AND attempt_count < max_attempts
                          AND cancel_requested_at IS NULL
                        """ + CLAIM_RETURNING)
                .bind("reviewId", reviewId)
                .bind("workerId", worker(workerId))
                .bind("claimToken", token)
                .bind("leaseMillis", leaseMillis(leaseTtl))
                .map((row, metadata) -> claim(row))
                .one();
    }

    public Mono<Boolean> heartbeat(PostRunReviewClaim claim, Duration leaseTtl) {
        return fenced("""
                UPDATE agent_post_run_reviews
                SET heartbeat_at = clock_timestamp(),
                    lease_expires_at = clock_timestamp()
                        + (:leaseMillis * INTERVAL '1 millisecond'),
                    updated_at = clock_timestamp(),
                    optimistic_version = optimistic_version + 1
                WHERE id = :reviewId
                  AND generation = :generation
                  AND claim_token = :claimToken
                  AND claimed_by = :workerId
                  AND status = 'RUNNING'
                  AND lease_expires_at > clock_timestamp()
                  AND cancel_requested_at IS NULL
                """, claim)
                .bind("leaseMillis", leaseMillis(leaseTtl))
                .fetch().rowsUpdated().map(rows -> rows == 1);
    }

    public Mono<Boolean> saveEvidence(
            PostRunReviewClaim claim,
            String evidenceSummary,
            PostRunReviewPhase phase
    ) {
        return fenced("""
                UPDATE agent_post_run_reviews
                SET evidence_summary = :evidenceSummary,
                    phase = :phase,
                    updated_at = clock_timestamp(),
                    optimistic_version = optimistic_version + 1
                WHERE id = :reviewId
                  AND generation = :generation
                  AND claim_token = :claimToken
                  AND claimed_by = :workerId
                  AND status = 'RUNNING'
                  AND lease_expires_at > clock_timestamp()
                  AND cancel_requested_at IS NULL
                """, claim)
                .bind("evidenceSummary", text(evidenceSummary))
                .bind("phase", phase == null ? PostRunReviewPhase.REVIEWING.name() : phase.name())
                .fetch().rowsUpdated().map(rows -> rows == 1);
    }

    public Mono<Boolean> saveReviewerOutput(
            PostRunReviewClaim claim,
            String reviewerOutputJson,
            String reviewerOutputHash
    ) {
        return fenced("""
                UPDATE agent_post_run_reviews
                SET reviewer_output_json = :reviewerOutputJson,
                    reviewer_output_hash = :reviewerOutputHash,
                    phase = 'OUTPUT_PERSISTED',
                    updated_at = clock_timestamp(),
                    optimistic_version = optimistic_version + 1
                WHERE id = :reviewId
                  AND generation = :generation
                  AND claim_token = :claimToken
                  AND claimed_by = :workerId
                  AND status = 'RUNNING'
                  AND lease_expires_at > clock_timestamp()
                  AND cancel_requested_at IS NULL
                  AND (
                      reviewer_output_json IS NULL
                      OR (reviewer_output_json = :reviewerOutputJson
                          AND reviewer_output_hash = :reviewerOutputHash)
                  )
                """, claim)
                .bind("reviewerOutputJson", text(reviewerOutputJson))
                .bind("reviewerOutputHash", text(reviewerOutputHash))
                .fetch().rowsUpdated().map(rows -> rows == 1);
    }

    public Mono<Boolean> saveEvidenceGate(
            PostRunReviewClaim claim,
            PostRunQualityGateResult gateResult
    ) {
        PostRunQualityGateResult effective = gateResult == null
                ? new PostRunQualityGateResult(
                PostRunQualityGateVerdict.NOT_EVALUATED,
                new PostRunReviewScorecard(
                        0, 0, 0, 0, 0, 0,
                        PostRunQualityGateVerdict.NOT_EVALUATED,
                        java.util.List.of()
                ),
                "quality gate result is missing")
                : gateResult;
        return fenced("""
                UPDATE agent_post_run_reviews
                SET evidence_gate_verdict = :verdict,
                    evidence_gate_reason = :reason,
                    evidence_policy_version = 'post-run-evidence-v1',
                    updated_at = clock_timestamp(),
                    optimistic_version = optimistic_version + 1
                WHERE id = :reviewId
                  AND generation = :generation
                  AND claim_token = :claimToken
                  AND claimed_by = :workerId
                  AND status = 'RUNNING'
                  AND lease_expires_at > clock_timestamp()
                  AND cancel_requested_at IS NULL
                """, claim)
                .bind("verdict", effective.verdict().name())
                .bind("reason", text(effective.reason()))
                .fetch().rowsUpdated().map(rows -> rows == 1);
    }

    public Mono<Boolean> markPhase(PostRunReviewClaim claim, PostRunReviewPhase phase) {
        return fenced("""
                UPDATE agent_post_run_reviews
                SET phase = :phase,
                    updated_at = clock_timestamp(),
                    optimistic_version = optimistic_version + 1
                WHERE id = :reviewId
                  AND generation = :generation
                  AND claim_token = :claimToken
                  AND claimed_by = :workerId
                  AND status = 'RUNNING'
                  AND lease_expires_at > clock_timestamp()
                  AND cancel_requested_at IS NULL
                """, claim)
                .bind("phase", phase == null ? PostRunReviewPhase.PREPARING.name() : phase.name())
                .fetch().rowsUpdated().map(rows -> rows == 1);
    }

    public Mono<Boolean> complete(
            PostRunReviewClaim claim,
            PostRunReviewOutcome outcome,
            String evidenceSummary,
            String candidateRefsJson
    ) {
        return fenced("""
                UPDATE agent_post_run_reviews
                SET status = 'COMPLETED',
                    phase = 'TERMINAL',
                    outcome = :outcome,
                    evidence_summary = :evidenceSummary,
                    candidate_refs_json = :candidateRefsJson,
                    failure_type = NULL,
                    failure_message = NULL,
                    next_retry_at = NULL,
                    available_at = clock_timestamp(),
                    completed_at = clock_timestamp(),
                    claimed_by = NULL,
                    claim_token = NULL,
                    claimed_at = NULL,
                    lease_expires_at = NULL,
                    heartbeat_at = NULL,
                    updated_at = clock_timestamp(),
                    optimistic_version = optimistic_version + 1
                WHERE id = :reviewId
                  AND generation = :generation
                  AND claim_token = :claimToken
                  AND claimed_by = :workerId
                  AND status = 'RUNNING'
                  AND lease_expires_at > clock_timestamp()
                  AND cancel_requested_at IS NULL
                """, claim)
                .bind("outcome", (outcome == null ? PostRunReviewOutcome.NO_OP : outcome).name())
                .bind("evidenceSummary", text(evidenceSummary))
                .bind("candidateRefsJson", jsonArray(candidateRefsJson))
                .fetch().rowsUpdated().map(rows -> rows == 1);
    }

    public Mono<Boolean> skip(PostRunReviewClaim claim, String evidenceSummary, String reason) {
        return fenced("""
                UPDATE agent_post_run_reviews
                SET status = 'SKIPPED',
                    phase = 'TERMINAL',
                    outcome = 'SKIPPED_BY_POLICY',
                    evidence_summary = :evidenceSummary,
                    candidate_refs_json = '[]',
                    failure_type = 'SKIPPED_BY_POLICY',
                    failure_message = :reason,
                    next_retry_at = NULL,
                    available_at = clock_timestamp(),
                    completed_at = clock_timestamp(),
                    claimed_by = NULL,
                    claim_token = NULL,
                    claimed_at = NULL,
                    lease_expires_at = NULL,
                    heartbeat_at = NULL,
                    updated_at = clock_timestamp(),
                    optimistic_version = optimistic_version + 1
                WHERE id = :reviewId
                  AND generation = :generation
                  AND claim_token = :claimToken
                  AND claimed_by = :workerId
                  AND status = 'RUNNING'
                  AND lease_expires_at > clock_timestamp()
                  AND cancel_requested_at IS NULL
                """, claim)
                .bind("evidenceSummary", text(evidenceSummary))
                .bind("reason", text(reason))
                .fetch().rowsUpdated().map(rows -> rows == 1);
    }

    public Mono<Boolean> fail(
            PostRunReviewClaim claim,
            String failureType,
            String failureMessage,
            boolean retryable,
            Duration retryDelay,
            String candidateRefsJson
    ) {
        return fenced("""
                UPDATE agent_post_run_reviews
                SET status = CASE
                        WHEN :retryable AND attempt_count < max_attempts
                            THEN 'FAILED_RETRYABLE'
                        ELSE 'FAILED_FINAL'
                    END,
                    phase = CASE
                        WHEN :retryable AND attempt_count < max_attempts
                            THEN CASE
                                WHEN reviewer_output_json IS NULL THEN 'PREPARING'
                                ELSE 'OUTPUT_PERSISTED'
                            END
                        ELSE 'TERMINAL'
                    END,
                    outcome = 'FAILED',
                    failure_type = :failureType,
                    failure_message = :failureMessage,
                    candidate_refs_json = :candidateRefsJson,
                    available_at = CASE
                        WHEN :retryable AND attempt_count < max_attempts
                            THEN clock_timestamp() + (:retryDelayMillis * INTERVAL '1 millisecond')
                        ELSE clock_timestamp()
                    END,
                    next_retry_at = CASE
                        WHEN :retryable AND attempt_count < max_attempts
                            THEN clock_timestamp() + (:retryDelayMillis * INTERVAL '1 millisecond')
                        ELSE NULL
                    END,
                    completed_at = clock_timestamp(),
                    claimed_by = NULL,
                    claim_token = NULL,
                    claimed_at = NULL,
                    lease_expires_at = NULL,
                    heartbeat_at = NULL,
                    updated_at = clock_timestamp(),
                    optimistic_version = optimistic_version + 1
                WHERE id = :reviewId
                  AND generation = :generation
                  AND claim_token = :claimToken
                  AND claimed_by = :workerId
                  AND status = 'RUNNING'
                  AND lease_expires_at > clock_timestamp()
                  AND cancel_requested_at IS NULL
                """, claim)
                .bind("retryable", retryable)
                .bind("failureType", text(failureType))
                .bind("failureMessage", text(failureMessage))
                .bind("candidateRefsJson", jsonArray(candidateRefsJson))
                .bind("retryDelayMillis", Math.max(0L, durationMillis(retryDelay, 0L)))
                .fetch().rowsUpdated().map(rows -> rows == 1);
    }

    public Mono<Long> recoverExpiredLeases() {
        return recoverExpiredLeases(100);
    }

    public Mono<Long> recoverExpiredLeases(int limit) {
        return databaseClient.sql("""
                        WITH expired AS (
                            SELECT id
                            FROM agent_post_run_reviews
                            WHERE status = 'RUNNING'
                              AND lease_expires_at <= clock_timestamp()
                              AND (
                                  cancel_requested_at IS NOT NULL
                                  OR phase IN (
                                      'PREPARING', 'REVIEWING', 'OUTPUT_PERSISTED',
                                      'ROUTING', 'FINALIZING'
                                  )
                              )
                            ORDER BY lease_expires_at, id
                            FOR UPDATE SKIP LOCKED
                            LIMIT :limit
                        )
                        UPDATE agent_post_run_reviews review
                        SET status = CASE
                                WHEN review.cancel_requested_at IS NOT NULL THEN 'CANCELLED'
                                WHEN review.attempt_count >= review.max_attempts THEN 'FAILED_FINAL'
                                ELSE 'QUEUED'
                            END,
                            phase = CASE
                                WHEN review.cancel_requested_at IS NOT NULL THEN 'TERMINAL'
                                WHEN review.attempt_count >= review.max_attempts THEN 'TERMINAL'
                                WHEN review.reviewer_output_json IS NULL THEN 'PREPARING'
                                ELSE 'OUTPUT_PERSISTED'
                            END,
                            outcome = CASE
                                WHEN review.cancel_requested_at IS NOT NULL THEN 'FAILED'
                                WHEN review.attempt_count >= review.max_attempts THEN 'FAILED'
                                ELSE NULL
                            END,
                            failure_type = CASE
                                WHEN review.cancel_requested_at IS NOT NULL
                                    THEN COALESCE(review.failure_type, 'REMOTE_CANCELLED')
                                WHEN review.attempt_count >= review.max_attempts
                                    THEN 'POST_RUN_RETRY_LIMIT_EXCEEDED'
                                ELSE review.failure_type
                            END,
                            failure_message = CASE
                                WHEN review.cancel_requested_at IS NOT NULL
                                    THEN COALESCE(review.failure_message, review.cancel_reason_code)
                                WHEN review.attempt_count >= review.max_attempts
                                    THEN COALESCE(review.failure_message, 'Lease expired on the final allowed attempt.')
                                ELSE review.failure_message
                            END,
                            available_at = clock_timestamp(),
                            completed_at = CASE
                                WHEN review.cancel_requested_at IS NOT NULL THEN clock_timestamp()
                                WHEN review.attempt_count >= review.max_attempts THEN clock_timestamp()
                                ELSE NULL
                            END,
                            claimed_by = NULL,
                            claim_token = NULL,
                            claimed_at = NULL,
                            lease_expires_at = NULL,
                            heartbeat_at = NULL,
                            updated_at = clock_timestamp(),
                            optimistic_version = optimistic_version + 1
                        FROM expired
                        WHERE review.id = expired.id
                        """)
                .bind("limit", Math.max(1, Math.min(limit, 1_000)))
                .fetch().rowsUpdated();
    }

    /** Finds durable trajectories whose best-effort save event never reached the listener. */
    public Flux<UUID> findUnreviewedTrajectoryIds(Duration lookback, int limit) {
        Duration safeLookback = lookback == null || lookback.isZero() || lookback.isNegative()
                ? Duration.ofDays(30)
                : lookback;
        return databaseClient.sql("""
                        SELECT trajectory.id
                        FROM agent_runtime_trajectories trajectory
                        WHERE UPPER(COALESCE(trajectory.interaction_mode, '')) = 'AGENT'
                          AND trajectory.created_at >= clock_timestamp()
                              - (:lookbackMillis * INTERVAL '1 millisecond')
                          AND NOT EXISTS (
                              SELECT 1
                              FROM agent_post_run_reviews review
                              WHERE review.trajectory_id = trajectory.id
                          )
                          AND NOT EXISTS (
                              SELECT 1
                              FROM jsonb_array_elements(
                                  CASE
                                      WHEN jsonb_typeof(trajectory.trace_json) = 'array'
                                          THEN trajectory.trace_json
                                      ELSE '[]'::jsonb
                                  END
                              ) event
                              WHERE COALESCE(event ->> 'event', event ->> 'type', event ->> 'name') IN (
                                  'scheduled_no_agent_execution',
                                  'scheduled_no_agent_execution_failed'
                              )
                          )
                        ORDER BY trajectory.created_at, trajectory.id
                        LIMIT :limit
                        """)
                .bind("lookbackMillis", durationMillis(safeLookback, Duration.ofDays(30).toMillis()))
                .bind("limit", Math.max(1, Math.min(limit, 1_000)))
                .map((row, metadata) -> row.get("id", UUID.class))
                .all();
    }

    /**
     * Remote cancellation is cooperative for active work: ownership remains intact until
     * the worker observes the flag (or its lease expires), so another replica cannot run it.
     */
    public Mono<Boolean> requestCancellation(UUID reviewId, String requestedBy, String reasonCode) {
        if (reviewId == null) {
            return Mono.just(false);
        }
        return databaseClient.sql("""
                        UPDATE agent_post_run_reviews
                        SET cancel_requested_at = COALESCE(cancel_requested_at, clock_timestamp()),
                            cancel_requested_by = COALESCE(cancel_requested_by, :requestedBy),
                            cancel_reason_code = COALESCE(cancel_reason_code, :reasonCode),
                            status = CASE
                                WHEN status IN ('QUEUED', 'FAILED_RETRYABLE') THEN 'CANCELLED'
                                ELSE status
                            END,
                            phase = CASE
                                WHEN status IN ('QUEUED', 'FAILED_RETRYABLE') THEN 'TERMINAL'
                                ELSE phase
                            END,
                            outcome = CASE
                                WHEN status IN ('QUEUED', 'FAILED_RETRYABLE') THEN 'FAILED'
                                ELSE outcome
                            END,
                            completed_at = CASE
                                WHEN status IN ('QUEUED', 'FAILED_RETRYABLE') THEN clock_timestamp()
                                ELSE completed_at
                            END,
                            updated_at = clock_timestamp(),
                            optimistic_version = optimistic_version + 1
                        WHERE id = :reviewId
                          AND status IN ('QUEUED', 'FAILED_RETRYABLE', 'RUNNING')
                          AND cancel_requested_at IS NULL
                        """)
                .bind("reviewId", reviewId)
                .bind("requestedBy", actor(requestedBy))
                .bind("reasonCode", reason(reasonCode))
                .fetch().rowsUpdated().map(rows -> rows == 1);
    }

    /** Only the current, unexpired owner may acknowledge an active remote cancellation. */
    public Mono<Boolean> acknowledgeCancellation(PostRunReviewClaim claim) {
        return fenced("""
                UPDATE agent_post_run_reviews
                SET status = 'CANCELLED',
                    phase = 'TERMINAL',
                    outcome = 'FAILED',
                    failure_type = COALESCE(failure_type, 'REMOTE_CANCELLED'),
                    failure_message = COALESCE(failure_message, cancel_reason_code),
                    completed_at = clock_timestamp(),
                    claimed_by = NULL,
                    claim_token = NULL,
                    claimed_at = NULL,
                    lease_expires_at = NULL,
                    heartbeat_at = NULL,
                    updated_at = clock_timestamp(),
                    optimistic_version = optimistic_version + 1
                WHERE id = :reviewId
                  AND generation = :generation
                  AND claim_token = :claimToken
                  AND claimed_by = :workerId
                  AND status = 'RUNNING'
                  AND lease_expires_at > clock_timestamp()
                  AND cancel_requested_at IS NOT NULL
                """, claim)
                .fetch().rowsUpdated().map(rows -> rows == 1);
    }

    /** A database sequence removes generation-allocation races between forced requests. */
    public Mono<Long> nextGeneration() {
        return databaseClient.sql("""
                        SELECT nextval('agent_post_run_review_generation_seq') AS generation
                        """)
                .map((row, metadata) -> row.get("generation", Long.class))
                .one();
    }

    public Mono<UUID> findDerivedReviewId(UUID sourceReviewId, String kind, String derivationKey) {
        if (sourceReviewId == null || kind == null || derivationKey == null) {
            return Mono.empty();
        }
        return databaseClient.sql("""
                        SELECT id
                        FROM agent_post_run_reviews
                        WHERE derived_from_review_id = :sourceReviewId
                          AND derivation_kind = :kind
                          AND derivation_key = :derivationKey
                        """)
                .bind("sourceReviewId", sourceReviewId)
                .bind("kind", kind)
                .bind("derivationKey", derivationKey)
                .map((row, metadata) -> row.get("id", UUID.class))
                .one();
    }

    /**
     * Atomically retires one unclaimed retryable row and derives its single manual-retry generation.
     * The source row remains immutable history; candidate receipts stay attached to that generation.
     */
    public Mono<UUID> deriveManualRetry(
            UUID sourceReviewId,
            UUID newReviewId,
            String derivationKey,
            int maxAttempts
    ) {
        return databaseClient.sql("""
                        WITH source AS MATERIALIZED (
                            UPDATE agent_post_run_reviews review
                            SET status = 'FAILED_FINAL',
                                phase = 'TERMINAL',
                                next_retry_at = NULL,
                                available_at = clock_timestamp(),
                                completed_at = COALESCE(completed_at, clock_timestamp()),
                                updated_at = clock_timestamp(),
                                optimistic_version = optimistic_version + 1
                            WHERE review.id = :sourceReviewId
                              AND review.status = 'FAILED_RETRYABLE'
                              AND review.claim_token IS NULL
                              AND review.cancel_requested_at IS NULL
                            RETURNING review.*
                        ), inserted AS (
                            INSERT INTO agent_post_run_reviews (
                                id, trajectory_id, source_task_id, tenant_id, project_id, workspace_id,
                                session_id, runtime_mode_id, runtime_mode_fingerprint, reviewer_version,
                                source, status, outcome, failure_type, failure_message, evidence_summary,
                                candidate_refs_json, retry_count, next_retry_at, created_at, started_at,
                                completed_at, updated_at, generation, phase, available_at, claimed_by,
                                claim_token, claimed_at, lease_expires_at, heartbeat_at, attempt_count,
                                max_attempts, optimistic_version, cancel_requested_at, cancel_requested_by,
                                cancel_reason_code, reviewer_output_json, reviewer_output_hash,
                                derived_from_review_id, derivation_kind, derivation_key
                            )
                            SELECT
                                :newReviewId, source.trajectory_id, source.source_task_id, source.tenant_id,
                                source.project_id, source.workspace_id, source.session_id,
                                source.runtime_mode_id, source.runtime_mode_fingerprint,
                                source.reviewer_version, 'manual_retry', 'QUEUED', NULL, NULL, NULL,
                                source.evidence_summary, '[]', COALESCE(source.retry_count, 0) + 1,
                                NULL, clock_timestamp(), NULL, NULL, clock_timestamp(),
                                nextval('agent_post_run_review_generation_seq'),
                                CASE WHEN source.reviewer_output_json IS NULL
                                    THEN 'PREPARING' ELSE 'OUTPUT_PERSISTED' END,
                                clock_timestamp(), NULL, NULL, NULL, NULL, NULL, 0,
                                :maxAttempts, 0, NULL, NULL, NULL,
                                source.reviewer_output_json, source.reviewer_output_hash,
                                source.id, 'MANUAL_RETRY', :derivationKey
                            FROM source
                            ON CONFLICT (derived_from_review_id, derivation_kind, derivation_key)
                                WHERE derived_from_review_id IS NOT NULL
                            DO NOTHING
                            RETURNING id
                        ), source_audit AS (
                            INSERT INTO agent_post_run_review_audit_events (
                                id, review_id, event_type, actor, reason, details_json, created_at
                            )
                            SELECT gen_random_uuid(), source.id, 'RETRY_SUPERSEDED', 'manual-retry',
                                   'manual retry derived a new generation',
                                   jsonb_build_object(
                                       'traceEvent', 'post_run_review_retry_superseded',
                                       'derivedReviewId', inserted.id
                                   )::text,
                                   clock_timestamp()
                            FROM source CROSS JOIN inserted
                            RETURNING id
                        ), derived_audit AS (
                            INSERT INTO agent_post_run_review_audit_events (
                                id, review_id, event_type, actor, reason, details_json, created_at
                            )
                            SELECT gen_random_uuid(), inserted.id, 'RETRY_QUEUED', 'manual-retry',
                                   'manual retry queued',
                                   jsonb_build_object(
                                       'traceEvent', 'post_run_review_retry_queued',
                                       'sourceReviewId', :sourceReviewId
                                   )::text,
                                   clock_timestamp()
                            FROM inserted
                            RETURNING id
                        )
                        SELECT inserted.id
                        FROM inserted
                        CROSS JOIN (SELECT count(*) FROM source_audit) source_audit_done
                        CROSS JOIN (SELECT count(*) FROM derived_audit) derived_audit_done
                        """)
                .bind("sourceReviewId", sourceReviewId)
                .bind("newReviewId", newReviewId)
                .bind("derivationKey", derivationKey)
                .bind("maxAttempts", Math.max(1, Math.min(maxAttempts, 100)))
                .map((row, metadata) -> row.get("id", UUID.class))
                .one();
    }

    /** Derives a clean replay row without rewriting a terminal or cancelled source generation. */
    public Mono<UUID> deriveApprovedReplay(
            UUID sourceReviewId,
            UUID newReviewId,
            String derivationKey,
            String actor,
            String reason,
            String approvalScope,
            int maxAttempts
    ) {
        return databaseClient.sql("""
                        WITH source AS MATERIALIZED (
                            SELECT review.*
                            FROM agent_post_run_reviews review
                            WHERE review.id = :sourceReviewId
                              AND review.status IN (
                                  'COMPLETED', 'SKIPPED', 'FAILED_FINAL',
                                  'CANCELLED', 'RECOVERY_ACTION_REQUIRED'
                              )
                            FOR SHARE
                        ), inserted AS (
                            INSERT INTO agent_post_run_reviews (
                                id, trajectory_id, source_task_id, tenant_id, project_id, workspace_id,
                                session_id, runtime_mode_id, runtime_mode_fingerprint, reviewer_version,
                                source, status, outcome, failure_type, failure_message, evidence_summary,
                                candidate_refs_json, retry_count, next_retry_at, created_at, started_at,
                                completed_at, updated_at, generation, phase, available_at, claimed_by,
                                claim_token, claimed_at, lease_expires_at, heartbeat_at, attempt_count,
                                max_attempts, optimistic_version, cancel_requested_at, cancel_requested_by,
                                cancel_reason_code, reviewer_output_json, reviewer_output_hash,
                                derived_from_review_id, derivation_kind, derivation_key
                            )
                            SELECT
                                :newReviewId, source.trajectory_id, source.source_task_id, source.tenant_id,
                                source.project_id, source.workspace_id, source.session_id,
                                source.runtime_mode_id, source.runtime_mode_fingerprint,
                                source.reviewer_version, 'manual_replay', 'QUEUED', NULL, NULL, NULL,
                                NULL, '[]', COALESCE(source.retry_count, 0) + 1, NULL,
                                clock_timestamp(), NULL, NULL, clock_timestamp(),
                                nextval('agent_post_run_review_generation_seq'), 'PREPARING',
                                clock_timestamp(), NULL, NULL, NULL, NULL, NULL, 0,
                                :maxAttempts, 0, NULL, NULL, NULL, NULL, NULL,
                                source.id, 'MANUAL_REPLAY', :derivationKey
                            FROM source
                            ON CONFLICT (derived_from_review_id, derivation_kind, derivation_key)
                                WHERE derived_from_review_id IS NOT NULL
                            DO NOTHING
                            RETURNING id
                        ), source_audit AS (
                            INSERT INTO agent_post_run_review_audit_events (
                                id, review_id, event_type, actor, reason, details_json, created_at
                            )
                            SELECT gen_random_uuid(), source.id, 'REPLAY_DERIVED', :actor, :reason,
                                   jsonb_build_object(
                                       'traceEvent', 'post_run_review_replay_derived',
                                       'approvalScope', :approvalScope,
                                       'derivedReviewId', inserted.id
                                   )::text,
                                   clock_timestamp()
                            FROM source CROSS JOIN inserted
                            RETURNING id
                        ), derived_audit AS (
                            INSERT INTO agent_post_run_review_audit_events (
                                id, review_id, event_type, actor, reason, details_json, created_at
                            )
                            SELECT gen_random_uuid(), inserted.id, 'REPLAY_QUEUED', :actor, :reason,
                                   jsonb_build_object(
                                       'traceEvent', 'post_run_review_replay_requested',
                                       'approvalScope', :approvalScope,
                                       'sourceReviewId', :sourceReviewId
                                   )::text,
                                   clock_timestamp()
                            FROM inserted
                            RETURNING id
                        )
                        SELECT inserted.id
                        FROM inserted
                        CROSS JOIN (SELECT count(*) FROM source_audit) source_audit_done
                        CROSS JOIN (SELECT count(*) FROM derived_audit) derived_audit_done
                        """)
                .bind("sourceReviewId", sourceReviewId)
                .bind("newReviewId", newReviewId)
                .bind("derivationKey", derivationKey)
                .bind("actor", actor(actor))
                .bind("reason", text(reason))
                .bind("approvalScope", text(approvalScope))
                .bind("maxAttempts", Math.max(1, Math.min(maxAttempts, 100)))
                .map((row, metadata) -> row.get("id", UUID.class))
                .one();
    }

    public Mono<UUID> finalizeRetryLimit(UUID reviewId) {
        return databaseClient.sql("""
                        WITH finalized AS (
                            UPDATE agent_post_run_reviews review
                            SET status = 'FAILED_FINAL',
                                phase = 'TERMINAL',
                                failure_type = 'POST_RUN_RETRY_LIMIT_EXCEEDED',
                                failure_message = COALESCE(failure_message, 'retry limit exceeded'),
                                next_retry_at = NULL,
                                available_at = clock_timestamp(),
                                completed_at = COALESCE(completed_at, clock_timestamp()),
                                updated_at = clock_timestamp(),
                                optimistic_version = optimistic_version + 1
                            WHERE review.id = :reviewId
                              AND review.status = 'FAILED_RETRYABLE'
                              AND review.claim_token IS NULL
                              AND review.cancel_requested_at IS NULL
                            RETURNING review.id, review.retry_count
                        ), audit AS (
                            INSERT INTO agent_post_run_review_audit_events (
                                id, review_id, event_type, actor, reason, details_json, created_at
                            )
                            SELECT gen_random_uuid(), finalized.id, 'RETRY_LIMIT_EXCEEDED',
                                   'manual-retry', 'retry limit exceeded',
                                   jsonb_build_object(
                                       'traceEvent', 'post_run_review_retry_refused',
                                       'retryCount', finalized.retry_count
                                   )::text,
                                   clock_timestamp()
                            FROM finalized
                            RETURNING id
                        )
                        SELECT finalized.id
                        FROM finalized
                        CROSS JOIN (SELECT count(*) FROM audit) audit_done
                        """)
                .bind("reviewId", reviewId)
                .map((row, metadata) -> row.get("id", UUID.class))
                .one();
    }

    private DatabaseClient.GenericExecuteSpec fenced(String sql, PostRunReviewClaim claim) {
        if (claim == null) {
            throw new IllegalArgumentException("Post-run review claim is required");
        }
        return databaseClient.sql(sql)
                .bind("reviewId", claim.reviewId())
                .bind("generation", claim.generation())
                .bind("claimToken", claim.claimToken())
                .bind("workerId", claim.workerId());
    }

    private PostRunReviewClaim claim(io.r2dbc.spi.Row row) {
        OffsetDateTime lease = row.get("lease_expires_at", OffsetDateTime.class);
        Long generation = row.get("generation", Long.class);
        Integer attempts = row.get("attempt_count", Integer.class);
        return new PostRunReviewClaim(
                row.get("id", UUID.class),
                generation == null ? 0L : generation,
                row.get("claim_token", UUID.class),
                row.get("claimed_by", String.class),
                lease == null ? java.time.Instant.EPOCH : lease.toInstant(),
                attempts == null ? 1 : attempts
        );
    }

    private String worker(String workerId) {
        String value = workerId == null || workerId.isBlank() ? "post-run-worker" : workerId.trim();
        return value.length() <= 160 ? value : value.substring(0, 160);
    }

    private long leaseMillis(Duration leaseTtl) {
        return Math.max(1L, durationMillis(leaseTtl, Duration.ofMinutes(2).toMillis()));
    }

    private long durationMillis(Duration duration, long fallback) {
        if (duration == null || duration.isNegative() || duration.isZero()) {
            return fallback;
        }
        try {
            return duration.toMillis();
        } catch (ArithmeticException ignored) {
            return Long.MAX_VALUE / 1_000_000L;
        }
    }

    private String text(String value) {
        return value == null ? "" : value;
    }

    private String jsonArray(String value) {
        return value == null || value.isBlank() ? "[]" : value.trim();
    }

    private String reason(String value) {
        String normalized = value == null || value.isBlank() ? "REMOTE_CANCELLED" : value.trim();
        return normalized.length() <= 80 ? normalized : normalized.substring(0, 80);
    }

    private String actor(String value) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty() || normalized.length() > 160) {
            throw new IllegalArgumentException("Post-run actor must contain 1..160 characters");
        }
        return normalized;
    }
}
