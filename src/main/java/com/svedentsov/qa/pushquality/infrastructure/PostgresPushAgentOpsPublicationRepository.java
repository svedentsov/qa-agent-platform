package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
        .PushAgentOpsPublicationPort;
import com.svedentsov.qa.pushquality.application
        .PushAgentOpsPublicationPort.ClaimedPublication;
import com.svedentsov.qa.pushquality.application
        .PushAgentOpsScorecardAdapter;
import com.svedentsov.qa.pushquality.application
        .PushAgentOpsScorecardAdapter.CanonicalRunDecision;
import com.svedentsov.qa.pushquality.application
        .PushAgentOpsScorecardAdapter.ScorecardProjection;
import com.svedentsov.qa.pushquality.domain
        .PushEvaluationAggregationContracts.Verdict;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Fenced publisher from the Push transactional outbox into AgentOps.
 */
@Repository
public class PostgresPushAgentOpsPublicationRepository
        implements PushAgentOpsPublicationPort {

    private static final String AGENT_NAME =
            "push-content-quality-gate";
    private static final String AGENT_LEVEL = "SERVICE";

    private final DatabaseClient database;
    private final TransactionalOperator transactions;
    private final ObjectMapper objectMapper;

    public PostgresPushAgentOpsPublicationRepository(
            DatabaseClient database,
            ReactiveTransactionManager transactionManager,
            ObjectMapper objectMapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.transactions = TransactionalOperator.create(
                Objects.requireNonNull(
                        transactionManager,
                        "transactionManager"
                )
        );
        this.objectMapper = Objects.requireNonNull(
                objectMapper,
                "objectMapper"
        );
    }

    @Override
    public Mono<ClaimedPublication> claimNext(
            String leaseOwner,
            Duration leaseDuration
    ) {
        String owner = bounded(leaseOwner, "leaseOwner", 160);
        long leaseSeconds = leaseSeconds(leaseDuration);
        return database.sql("""
                        WITH candidate AS (
                            SELECT publication.id
                            FROM push_agentops_publication_outbox publication
                            WHERE (
                                publication.status IN (
                                    'PENDING',
                                    'RETRY_WAIT'
                                )
                                AND publication.next_attempt_at
                                    <= clock_timestamp()
                            )
                            OR (
                                publication.status = 'CLAIMED'
                                AND publication.lease_expires_at
                                    <= clock_timestamp()
                            )
                            ORDER BY
                                publication.next_attempt_at,
                                publication.created_at,
                                publication.id
                            FOR UPDATE SKIP LOCKED
                            LIMIT 1
                        ),
                        claimed AS (
                            UPDATE push_agentops_publication_outbox
                            SET status = 'CLAIMED',
                                attempt_count = attempt_count + 1,
                                lease_owner = :leaseOwner,
                                lease_token = gen_random_uuid(),
                                lease_expires_at = clock_timestamp()
                                    + (:leaseSeconds * interval '1 second'),
                                failure_code = NULL,
                                updated_at = clock_timestamp()
                            WHERE id = (SELECT id FROM candidate)
                            RETURNING *
                        )
                        SELECT
                            claimed.id AS outbox_id,
                            claimed.lease_token,
                            claimed.lease_owner,
                            claimed.lease_expires_at,
                            claimed.attempt_count,
                            run.project_id,
                            run.id AS run_id,
                            COALESCE(run.root_run_id, run.id)
                                AS root_run_id,
                            run.parent_run_id,
                            run.decision_version,
                            run.total_score,
                            run.verdict,
                            run.total_rows,
                            run.partial_failure_count,
                            run.completed_at,
                            completed.metadata_json
                                ->> 'thresholdVersion'
                                AS threshold_version,
                            completed.metadata_json
                                ->> 'hardGatePolicyVersion'
                                AS hard_gate_policy_version,
                            COALESCE((
                                completed.metadata_json
                                    ->> 'blockedRows'
                            )::integer, 0) AS blocked_rows,
                            COALESCE((
                                completed.metadata_json
                                    ->> 'reviewRows'
                            )::integer, 0) AS review_rows,
                            COALESCE((
                                completed.metadata_json
                                    ->> 'warningRows'
                            )::integer, 0) AS warning_rows,
                            COALESCE((
                                completed.metadata_json
                                    ->> 'passedRows'
                            )::integer, 0) AS passed_rows
                        FROM claimed
                        JOIN push_evaluation_runs run
                          ON run.id = claimed.run_id
                         AND run.project_id = claimed.project_id
                        JOIN LATERAL (
                            SELECT event.metadata_json
                            FROM push_evaluation_state_events event
                            WHERE event.run_id = run.id
                              AND event.project_id = run.project_id
                              AND event.new_status = 'COMPLETED'
                            ORDER BY event.sequence_number DESC
                            LIMIT 1
                        ) completed ON TRUE
                        WHERE run.status = 'COMPLETED'
                          AND run.total_score IS NOT NULL
                          AND run.verdict IS NOT NULL
                          AND run.decision_version > 0
                          AND run.completed_at IS NOT NULL
                        """)
                .bind("leaseOwner", owner)
                .bind("leaseSeconds", leaseSeconds)
                .map((row, metadata) -> new ClaimedPublication(
                        row.get("outbox_id", UUID.class),
                        row.get("lease_token", UUID.class),
                        row.get("lease_owner", String.class),
                        instant(row.get("lease_expires_at")),
                        number(row.get("attempt_count")).intValue(),
                        new CanonicalRunDecision(
                                row.get("project_id", UUID.class),
                                row.get("run_id", UUID.class),
                                row.get("root_run_id", UUID.class),
                                row.get("parent_run_id", UUID.class),
                                number(row.get(
                                        "decision_version"
                                )).longValue(),
                                row.get(
                                        "total_score",
                                        BigDecimal.class
                                ),
                                Verdict.valueOf(row.get(
                                        "verdict",
                                        String.class
                                )),
                                number(row.get(
                                        "total_rows"
                                )).intValue(),
                                number(row.get(
                                        "blocked_rows"
                                )).intValue(),
                                number(row.get(
                                        "review_rows"
                                )).intValue(),
                                number(row.get(
                                        "warning_rows"
                                )).intValue(),
                                number(row.get(
                                        "passed_rows"
                                )).intValue(),
                                number(row.get(
                                        "partial_failure_count"
                                )).intValue(),
                                row.get(
                                        "threshold_version",
                                        String.class
                                ),
                                row.get(
                                        "hard_gate_policy_version",
                                        String.class
                                ),
                                instant(row.get("completed_at"))
                        )
                ))
                .one();
    }

    @Override
    public Mono<Boolean> renewLease(
            ClaimedPublication claim,
            Duration leaseDuration
    ) {
        ClaimedPublication required = Objects.requireNonNull(
                claim,
                "claim"
        );
        long seconds = leaseSeconds(leaseDuration);
        return database.sql("""
                        UPDATE push_agentops_publication_outbox
                           SET lease_expires_at = GREATEST(
                                   lease_expires_at,
                                   clock_timestamp()
                                       + (:leaseSeconds
                                           * interval '1 second')
                               ),
                               updated_at = GREATEST(
                                   updated_at,
                                   clock_timestamp()
                               )
                         WHERE id = :outboxId
                           AND status = 'CLAIMED'
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > clock_timestamp()
                        """)
                .bind("leaseSeconds", seconds)
                .bind("outboxId", required.outboxId())
                .bind("leaseOwner", required.leaseOwner())
                .bind("leaseToken", required.leaseToken())
                .fetch()
                .rowsUpdated()
                .map(updated -> updated == 1);
    }

    @Override
    public Mono<com.svedentsov.qa.pushquality.application
            .PushWorkerLeaseMetricsPort.QueueSnapshot> queueSnapshot() {
        return database.sql("""
                        WITH observed AS MATERIALIZED (
                            SELECT clock_timestamp() AS now
                        ), eligible AS (
                            SELECT CASE
                                       WHEN status = 'CLAIMED'
                                           THEN lease_expires_at
                                       ELSE GREATEST(created_at, next_attempt_at)
                                   END AS ready_at
                              FROM push_agentops_publication_outbox
                              CROSS JOIN observed
                             WHERE (
                                     status IN ('PENDING', 'RETRY_WAIT')
                                     AND next_attempt_at <= observed.now
                                   )
                                OR (
                                     status = 'CLAIMED'
                                     AND lease_expires_at <= observed.now
                                   )
                        )
                        SELECT COUNT(eligible.ready_at) AS queue_depth,
                               COALESCE(
                                   GREATEST(
                                       0,
                                       EXTRACT(EPOCH FROM (
                                           observed.now - MIN(eligible.ready_at)
                                       ))
                                   ),
                                   0
                               ) AS oldest_ready_age_seconds,
                               observed.now AS observed_at
                          FROM observed
                          LEFT JOIN eligible ON TRUE
                         GROUP BY observed.now
                        """)
                .map((row, metadata) ->
                        PostgresPushWorkerQueueSnapshotMapper.map(row))
                .one();
    }

    @Override
    public Mono<Boolean> publish(
            ClaimedPublication claim,
            ScorecardProjection projection
    ) {
        ClaimedPublication requiredClaim = Objects.requireNonNull(
                claim,
                "claim"
        );
        ScorecardProjection requiredProjection = Objects.requireNonNull(
                projection,
                "projection"
        );
        requireProjectionBinding(requiredClaim, requiredProjection);

        Mono<Boolean> work = persistScorecard(requiredProjection)
                .flatMap(scorecard -> {
                    requireExistingBinding(
                            scorecard,
                            requiredProjection
                    );
                    return persistMetric(
                            requiredClaim,
                            requiredProjection,
                            scorecard.id()
                    ).then(persistLineage(
                            requiredClaim,
                            requiredProjection,
                            scorecard.id()
                    )).then(persistAlert(
                            requiredProjection,
                            scorecard.id()
                    )).then(markPublished(
                            requiredClaim,
                            scorecard.id()
                    ));
                });
        return transactions.transactional(work);
    }

    @Override
    public Mono<Boolean> retryOrFail(
            ClaimedPublication claim,
            String failureCode,
            Duration retryDelay,
            int maxAttempts
    ) {
        ClaimedPublication requiredClaim = Objects.requireNonNull(
                claim,
                "claim"
        );
        String code = bounded(
                failureCode,
                "failureCode",
                80
        ).toUpperCase();
        long retrySeconds = positiveSeconds(
                retryDelay,
                "retryDelay",
                Duration.ofMinutes(30)
        );
        if (maxAttempts < 1 || maxAttempts > 20) {
            throw new IllegalArgumentException(
                    "maxAttempts must be between 1 and 20"
            );
        }
        return database.sql("""
                        UPDATE push_agentops_publication_outbox
                        SET status = CASE
                                WHEN attempt_count >= :maxAttempts
                                    THEN 'FAILED'
                                ELSE 'RETRY_WAIT'
                            END,
                            next_attempt_at = CASE
                                WHEN attempt_count >= :maxAttempts
                                    THEN next_attempt_at
                                ELSE clock_timestamp()
                                    + (:retrySeconds * interval '1 second')
                            END,
                            lease_owner = NULL,
                            lease_token = NULL,
                            lease_expires_at = NULL,
                            failure_code = :failureCode,
                            updated_at = clock_timestamp()
                        WHERE id = :outboxId
                          AND status = 'CLAIMED'
                          AND lease_owner = :leaseOwner
                          AND lease_token = :leaseToken
                          AND lease_expires_at > clock_timestamp()
                        """)
                .bind("maxAttempts", maxAttempts)
                .bind("retrySeconds", retrySeconds)
                .bind("failureCode", code)
                .bind("outboxId", requiredClaim.outboxId())
                .bind("leaseOwner", requiredClaim.leaseOwner())
                .bind("leaseToken", requiredClaim.leaseToken())
                .fetch()
                .rowsUpdated()
                .map(updated -> updated == 1);
    }

    private Mono<ScorecardBinding> persistScorecard(
            ScorecardProjection projection
    ) {
        Map<String, String> links = links(
                projection.runId(),
                null
        );
        return database.sql("""
                        WITH inserted AS (
                            INSERT INTO agentops_scorecards (
                                id,
                                model_version_id,
                                project_id,
                                agent_name,
                                agent_level,
                                run_id,
                                period_start,
                                period_end,
                                total_score,
                                verdict,
                                group_scores,
                                metric_scores,
                                hard_gate_results,
                                recommendation_refs,
                                calculated_at
                            ) VALUES (
                                gen_random_uuid(),
                                :modelVersionId,
                                :projectId,
                                :agentName,
                                :agentLevel,
                                :runId,
                                :calculatedAt,
                                :calculatedAt,
                                :totalScore,
                                :verdict,
                                :groupScores,
                                :metricScores,
                                :hardGateResults,
                                :recommendationRefs,
                                :calculatedAt
                            )
                            ON CONFLICT (
                                model_version_id,
                                run_id
                            ) WHERE run_id IS NOT NULL
                            DO NOTHING
                            RETURNING
                                id,
                                project_id,
                                run_id,
                                total_score,
                                verdict
                        )
                        SELECT * FROM inserted
                        UNION ALL
                        SELECT
                            scorecard.id,
                            scorecard.project_id,
                            scorecard.run_id,
                            scorecard.total_score,
                            scorecard.verdict
                        FROM agentops_scorecards scorecard
                        WHERE scorecard.model_version_id
                            = :modelVersionId
                          AND scorecard.run_id = :runId
                        LIMIT 1
                        """)
                .bind(
                        "modelVersionId",
                        projection.modelVersionId()
                )
                .bind("projectId", projection.projectId())
                .bind("agentName", AGENT_NAME)
                .bind("agentLevel", AGENT_LEVEL)
                .bind("runId", projection.runId())
                .bind(
                        "calculatedAt",
                        timestamp(projection.calculatedAt())
                )
                .bind("totalScore", projection.totalScore())
                .bind("verdict", projection.verdict())
                .bind("groupScores", json(projection.groupScores()))
                .bind("metricScores", json(projection.metricScores()))
                .bind(
                        "hardGateResults",
                        json(projection.hardGateResults())
                )
                .bind("recommendationRefs", json(List.of(links)))
                .map((row, metadata) -> new ScorecardBinding(
                        row.get("id", UUID.class),
                        row.get("project_id", UUID.class),
                        row.get("run_id", UUID.class),
                        row.get("total_score", BigDecimal.class),
                        row.get("verdict", String.class)
                ))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "AgentOps scorecard was not resolved"
                )));
    }

    private Mono<Void> persistMetric(
            ClaimedPublication claim,
            ScorecardProjection projection,
            UUID scorecardId
    ) {
        var metric = projection.metricScores().getFirst();
        return database.sql("""
                        INSERT INTO agentops_metric_results (
                            id,
                            scorecard_id,
                            model_version_id,
                            project_id,
                            agent_name,
                            metric_code,
                            metric_name,
                            group_code,
                            group_name,
                            raw_value,
                            normalized_score,
                            weight_percent,
                            contribution,
                            status,
                            hard_gate,
                            collector_type,
                            source_confidence,
                            provenance,
                            period_start,
                            period_end,
                            calculated_at
                        ) VALUES (
                            :metricResultId,
                            :scorecardId,
                            :modelVersionId,
                            :projectId,
                            :agentName,
                            :metricCode,
                            'Push content canonical score',
                            'quality',
                            'Quality',
                            :rawValue,
                            :normalizedScore,
                            100.000,
                            :contribution,
                            :status,
                            false,
                            'pushquality_adapter',
                            1.000,
                            :provenance,
                            :calculatedAt,
                            :calculatedAt,
                            :calculatedAt
                        )
                        ON CONFLICT (id) DO NOTHING
                        """)
                .bind("metricResultId", claim.outboxId())
                .bind("scorecardId", scorecardId)
                .bind(
                        "modelVersionId",
                        projection.modelVersionId()
                )
                .bind("projectId", projection.projectId())
                .bind("agentName", AGENT_NAME)
                .bind("metricCode", metric.metricCode())
                .bind("rawValue", metric.rawValue())
                .bind(
                        "normalizedScore",
                        metric.normalizedScore()
                )
                .bind("contribution", metric.contribution())
                .bind("status", metric.status())
                .bind("provenance", json(Map.of(
                        "source", "pushquality",
                        "recalculated", false,
                        "runLink", runLink(projection.runId())
                )))
                .bind(
                        "calculatedAt",
                        timestamp(projection.calculatedAt())
                )
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> persistLineage(
            ClaimedPublication claim,
            ScorecardProjection projection,
            UUID scorecardId
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("source", "pushquality");
        payload.put("modelCode", projection.modelCode());
        payload.put("projectScoped", true);
        payload.put("recalculated", false);
        payload.put("rootRunId", projection.lineage().rootRunId());
        payload.put("parentRunId", projection.lineage().parentRunId());
        payload.put(
                "decisionVersion",
                projection.lineage().decisionVersion()
        );
        payload.put(
                "thresholdVersion",
                projection.lineage().thresholdVersion()
        );
        payload.put(
                "hardGatePolicyVersion",
                projection.lineage().hardGatePolicyVersion()
        );
        payload.put("links", links(projection.runId(), scorecardId));
        return database.sql("""
                        INSERT INTO agentops_run_lineage_events (
                            id,
                            run_id,
                            scorecard_id,
                            event_time,
                            event_type,
                            event_status,
                            raw_signal_code,
                            raw_value,
                            transformation_rule,
                            derived_signal_code,
                            derived_value,
                            metric_code,
                            metric_impact,
                            verdict_impact,
                            payload,
                            created_at
                        ) VALUES (
                            :lineageId,
                            :runId,
                            :scorecardId,
                            :eventTime,
                            'push_content_scorecard_published',
                            'info',
                            'push_evaluation_runs.total_score',
                            :rawValue,
                            'canonical_passthrough',
                            'push_content_canonical_score',
                            :score,
                            'push_content_canonical_score',
                            :score,
                            0.000000,
                            :payload,
                            :eventTime
                        )
                        ON CONFLICT (id) DO NOTHING
                        """)
                .bind("lineageId", claim.outboxId())
                .bind("runId", projection.runId())
                .bind("scorecardId", scorecardId)
                .bind(
                        "eventTime",
                        timestamp(projection.calculatedAt())
                )
                .bind("rawValue", json(Map.of(
                        "score", projection.totalScore(),
                        "verdict", projection.verdict()
                )))
                .bind("score", projection.totalScore())
                .bind("payload", json(payload))
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> persistAlert(
            ScorecardProjection projection,
            UUID scorecardId
    ) {
        if ("PASS".equals(projection.verdict())) {
            return Mono.empty();
        }
        String severity = "BLOCK".equals(projection.verdict())
                ? "CRITICAL"
                : "WARNING";
        Map<String, Object> details = Map.of(
                "source", "pushquality",
                "verdict", projection.verdict(),
                "decisionVersion",
                projection.lineage().decisionVersion(),
                "links",
                links(projection.runId(), scorecardId)
        );
        return database.sql("""
                        INSERT INTO agent_alerts (
                            id,
                            alert_type,
                            severity,
                            agent_name,
                            title,
                            message,
                            details,
                            metric_name,
                            metric_value,
                            status,
                            triggered_at,
                            created_at,
                            updated_at,
                            project_id,
                            model_version_id,
                            scorecard_id,
                            run_id,
                            source_type,
                            source_code,
                            dedupe_key,
                            notification_channels,
                            action_codes
                        ) VALUES (
                            gen_random_uuid(),
                            'PUSH_CONTENT_VERDICT',
                            :severity,
                            :agentName,
                            'Push content quality verdict requires attention',
                            'Open the project-scoped Push Quality run.',
                            :details,
                            'push_content_canonical_score',
                            :score,
                            'ACTIVE',
                            :triggeredAt,
                            :triggeredAt,
                            :triggeredAt,
                            :projectId,
                            :modelVersionId,
                            :scorecardId,
                            :runId,
                            'SCORECARD',
                            :sourceCode,
                            :dedupeKey,
                            '[]'::jsonb,
                            '["OPEN_PUSH_QUALITY_RUN"]'::jsonb
                        )
                        ON CONFLICT DO NOTHING
                        """)
                .bind("severity", severity)
                .bind("agentName", AGENT_NAME)
                .bind("details", json(details))
                .bind("score", projection.totalScore())
                .bind(
                        "triggeredAt",
                        timestamp(projection.calculatedAt())
                )
                .bind("projectId", projection.projectId())
                .bind(
                        "modelVersionId",
                        projection.modelVersionId()
                )
                .bind("scorecardId", scorecardId)
                .bind("runId", projection.runId())
                .bind("sourceCode", projection.verdict())
                .bind(
                        "dedupeKey",
                        projection.modelCode() + ":" + projection.runId()
                )
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Boolean> markPublished(
            ClaimedPublication claim,
            UUID scorecardId
    ) {
        return database.sql("""
                        UPDATE push_agentops_publication_outbox
                        SET status = 'PUBLISHED',
                            scorecard_id = :scorecardId,
                            published_at = clock_timestamp(),
                            lease_owner = NULL,
                            lease_token = NULL,
                            lease_expires_at = NULL,
                            failure_code = NULL,
                            updated_at = clock_timestamp()
                        WHERE id = :outboxId
                          AND status = 'CLAIMED'
                          AND lease_owner = :leaseOwner
                          AND lease_token = :leaseToken
                          AND lease_expires_at > clock_timestamp()
                        """)
                .bind("scorecardId", scorecardId)
                .bind("outboxId", claim.outboxId())
                .bind("leaseOwner", claim.leaseOwner())
                .bind("leaseToken", claim.leaseToken())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> {
                    if (updated != 1) {
                        return Mono.error(new IllegalStateException(
                                "Push AgentOps publication lease was lost"
                        ));
                    }
                    return Mono.just(true);
                });
    }

    private void requireProjectionBinding(
            ClaimedPublication claim,
            ScorecardProjection projection
    ) {
        CanonicalRunDecision decision = claim.decision();
        if (!PushAgentOpsScorecardAdapter.MODEL_VERSION_ID.equals(
                projection.modelVersionId()
        )
                || !decision.projectId().equals(projection.projectId())
                || !decision.runId().equals(projection.runId())
                || decision.totalScore().compareTo(
                projection.totalScore()
        ) != 0
                || !decision.verdict().name().equals(
                projection.verdict()
        )) {
            throw new IllegalArgumentException(
                    "AgentOps projection binding is invalid"
            );
        }
    }

    private static void requireExistingBinding(
            ScorecardBinding scorecard,
            ScorecardProjection projection
    ) {
        if (!projection.projectId().equals(scorecard.projectId())
                || !projection.runId().equals(scorecard.runId())
                || projection.totalScore().compareTo(
                scorecard.totalScore()
        ) != 0
                || !projection.verdict().equals(scorecard.verdict())) {
            throw new IllegalStateException(
                    "Existing AgentOps scorecard conflicts with "
                            + "canonical Push decision"
            );
        }
    }

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException(
                    "Could not serialize safe AgentOps projection",
                    exception
            );
        }
    }

    private static Map<String, String> links(
            UUID runId,
            UUID scorecardId
    ) {
        Map<String, String> links = new LinkedHashMap<>();
        links.put("pushQualityRun", runLink(runId));
        String scorecard = "/agentops/evaluation-panel?runId=" + runId;
        if (scorecardId != null) {
            scorecard += "&scorecardId=" + scorecardId;
        }
        links.put("agentOpsScorecard", scorecard);
        return Map.copyOf(links);
    }

    private static String runLink(UUID runId) {
        return "/ai-agent-testing/push-quality/" + runId;
    }

    private static String bounded(
            String value,
            String name,
            int maximumLength
    ) {
        if (value == null
                || value.isBlank()
                || value.trim().length() > maximumLength) {
            throw new IllegalArgumentException(
                    name + " is required and bounded"
            );
        }
        return value.trim();
    }

    private static long leaseSeconds(Duration duration) {
        return positiveSeconds(
                duration,
                "leaseDuration",
                Duration.ofMinutes(5)
        );
    }

    private static long positiveSeconds(
            Duration duration,
            String name,
            Duration maximum
    ) {
        if (duration == null
                || duration.isZero()
                || duration.isNegative()
                || duration.compareTo(maximum) > 0) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return Math.max(1L, duration.toSeconds());
    }

    private static Number number(Object value) {
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException(
                    "numeric database value is required"
            );
        }
        return number;
    }

    private static Instant instant(Object value) {
        if (value instanceof OffsetDateTime offset) {
            return offset.toInstant();
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        throw new IllegalArgumentException(
                "timestamp database value is required"
        );
    }

    private static OffsetDateTime timestamp(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private record ScorecardBinding(
            UUID id,
            UUID projectId,
            UUID runId,
            BigDecimal totalScore,
            String verdict
    ) {

        private ScorecardBinding {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(totalScore, "totalScore");
            Objects.requireNonNull(verdict, "verdict");
        }
    }
}
