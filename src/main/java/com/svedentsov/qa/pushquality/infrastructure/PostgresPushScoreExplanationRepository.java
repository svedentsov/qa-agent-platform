package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushScoreExplanationPort;
import com.svedentsov.qa.pushquality.application.PushScoreExplanationPort
        .ScoreAggregate;
import com.svedentsov.qa.pushquality.application.PushScoreExplanationPort
        .SemanticAttemptBinding;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.BREVITY;
import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.CLARITY;
import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.LANGUAGE_STYLE;
import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.PROFILE_CLAIMS;
import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.PROFILE_LANGUAGE;
import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.PROFILE_REMEDIATION;
import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.PROFILE_TONE;
import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.PROFILE_VERIFICATION;
import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.TITLE_BODY_COMPLEMENTARITY;
import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.TITLE_BODY_CONSISTENCY;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluationAggregationContracts.SCORE_DEFINITION_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluationAggregationContracts.THRESHOLD_VERSION;

/** PostgreSQL read model that mirrors the production batch aggregation set. */
@Repository
public class PostgresPushScoreExplanationRepository
        implements PushScoreExplanationPort {

    private static final String AGGREGATE_SQL = """
            WITH scoped_run AS (
                SELECT run.id,
                       run.project_id,
                       run.status,
                       run.total_score,
                       run.verdict,
                       run.total_rows,
                       run.partial_failure_count,
                       NULLIF(profile.thresholds_json -> 'weights'
                           ->> 'CLAIMS', '')::numeric AS claims_weight,
                       NULLIF(profile.thresholds_json -> 'weights'
                           ->> 'LANGUAGE', '')::numeric AS language_weight,
                       NULLIF(profile.thresholds_json -> 'weights'
                           ->> 'TONE', '')::numeric AS tone_weight,
                       NULLIF(profile.thresholds_json -> 'weights'
                           ->> 'VERIFICATION', '')::numeric
                           AS verification_weight,
                       NULLIF(profile.thresholds_json -> 'weights'
                           ->> 'REMEDIATION', '')::numeric
                           AS remediation_weight
                  FROM push_evaluation_runs run
                  JOIN push_evaluation_profiles profile
                    ON profile.id = run.profile_id
                   AND profile.project_id = run.project_id
                   AND profile.version = run.profile_version
                 WHERE run.project_id = :projectId
                   AND run.id = :runId
            ),
            scored_rows AS (
                SELECT row.quality_score,
                       row.effective_verdict,
                       row.display_metrics_json
                  FROM push_evaluation_rows row
                  JOIN scoped_run run
                    ON run.project_id = row.project_id
                   AND run.id = row.run_id
                 WHERE row.initial_row_evaluation_id IS NOT NULL
                   AND row.quality_score IS NOT NULL
            ),
            row_stats AS (
                SELECT count(*)::integer AS included_rows,
                       COALESCE(sum(quality_score), 0)::numeric
                           AS score_sum,
                       min(quality_score) AS minimum_score,
                       max(quality_score) AS maximum_score,
                       count(*) FILTER (
                           WHERE effective_verdict = 'PASS'
                       )::integer AS passed_rows,
                       count(*) FILTER (
                           WHERE effective_verdict = 'WARN'
                       )::integer AS warning_rows,
                       count(*) FILTER (
                           WHERE effective_verdict = 'REVIEW'
                       )::integer AS review_rows,
                       count(*) FILTER (
                           WHERE effective_verdict = 'BLOCK'
                       )::integer AS blocked_rows,
                       avg(NULLIF(
                           display_metrics_json -> 'dimensions'
                               ->> 'clarity', ''
                       )::numeric) AS clarity_average,
                       avg(NULLIF(
                           display_metrics_json -> 'dimensions'
                               ->> 'brevity', ''
                       )::numeric) AS brevity_average,
                       avg(NULLIF(
                           display_metrics_json -> 'dimensions'
                               ->> 'title_body_consistency', ''
                       )::numeric) AS consistency_average,
                       avg(NULLIF(
                           display_metrics_json -> 'dimensions'
                               ->> 'title_body_complementarity', ''
                       )::numeric) AS complementarity_average,
                       avg(NULLIF(
                           display_metrics_json -> 'dimensions'
                               ->> 'language_style', ''
                       )::numeric) AS language_style_average,
                       avg(NULLIF(
                           display_metrics_json -> 'dimensions'
                               ->> 'claims', ''
                       )::numeric) AS claims_average,
                       avg(NULLIF(
                           display_metrics_json -> 'dimensions'
                               ->> 'language', ''
                       )::numeric) AS profile_language_average,
                       avg(NULLIF(
                           display_metrics_json -> 'dimensions'
                               ->> 'tone', ''
                       )::numeric) AS tone_average,
                       avg(NULLIF(
                           display_metrics_json -> 'dimensions'
                               ->> 'verification', ''
                       )::numeric) AS verification_average,
                       avg(NULLIF(
                           display_metrics_json -> 'dimensions'
                               ->> 'remediation', ''
                       )::numeric) AS remediation_average,
                       avg(NULLIF(
                           display_metrics_json -> 'profileEffectiveWeights'
                               ->> 'claims', ''
                       )::numeric) AS claims_effective_weight_average,
                       avg(NULLIF(
                           display_metrics_json -> 'profileEffectiveWeights'
                               ->> 'language', ''
                       )::numeric) AS language_effective_weight_average,
                       avg(NULLIF(
                           display_metrics_json -> 'profileEffectiveWeights'
                               ->> 'tone', ''
                       )::numeric) AS tone_effective_weight_average,
                       avg(NULLIF(
                           display_metrics_json -> 'profileEffectiveWeights'
                               ->> 'verification', ''
                       )::numeric) AS verification_effective_weight_average,
                       avg(NULLIF(
                           display_metrics_json -> 'profileEffectiveWeights'
                               ->> 'remediation', ''
                       )::numeric) AS remediation_effective_weight_average,
                       avg(NULLIF(
                           display_metrics_json -> 'profileContributions'
                               ->> 'claims', ''
                       )::numeric) AS claims_contribution_average,
                       avg(NULLIF(
                           display_metrics_json -> 'profileContributions'
                               ->> 'language', ''
                       )::numeric) AS language_contribution_average,
                       avg(NULLIF(
                           display_metrics_json -> 'profileContributions'
                               ->> 'tone', ''
                       )::numeric) AS tone_contribution_average,
                       avg(NULLIF(
                           display_metrics_json -> 'profileContributions'
                               ->> 'verification', ''
                       )::numeric) AS verification_contribution_average,
                       avg(NULLIF(
                           display_metrics_json -> 'profileContributions'
                               ->> 'remediation', ''
                       )::numeric) AS remediation_contribution_average,
                       min(display_metrics_json
                               ->> 'scoreDefinitionVersion')
                           AS score_definition_version,
                       min(display_metrics_json
                               ->> 'thresholdVersion')
                           AS threshold_version,
                       min(display_metrics_json
                               ->> 'hardGatePolicyVersion')
                           AS hard_gate_policy_version,
                       (
                           count(*) = count(display_metrics_json
                               ->> 'scoreDefinitionVersion')
                           AND count(DISTINCT display_metrics_json
                               ->> 'scoreDefinitionVersion') <= 1
                           AND count(*) = count(display_metrics_json
                               ->> 'thresholdVersion')
                           AND count(DISTINCT display_metrics_json
                               ->> 'thresholdVersion') <= 1
                           AND count(*) = count(display_metrics_json
                               ->> 'hardGatePolicyVersion')
                           AND count(DISTINCT display_metrics_json
                               ->> 'hardGatePolicyVersion') <= 1
                       ) AS versions_consistent
                  FROM scored_rows
            ),
            semantic_stats AS (
                SELECT count(attempt.id)::integer AS attempt_count,
                       count(attempt.id) FILTER (
                           WHERE attempt.status = 'COMPLETED'
                       )::integer AS completed_attempt_count,
                       COALESCE(sum(attempt.input_tokens), 0)::bigint
                           AS input_tokens,
                       COALESCE(sum(attempt.output_tokens), 0)::bigint
                           AS output_tokens,
                       COALESCE(sum(attempt.latency_millis), 0)::bigint
                           AS latency_millis
                  FROM scoped_run run
                  JOIN push_evaluation_rows row
                    ON row.project_id = run.project_id
                   AND row.run_id = run.id
                  LEFT JOIN push_semantic_stage_attempts attempt
                    ON attempt.project_id = row.project_id
                   AND attempt.row_evaluation_id =
                       row.latest_row_evaluation_id
            )
            SELECT run.id AS run_id,
                   run.project_id,
                   run.status AS run_status,
                   run.total_score,
                   run.verdict,
                   run.total_rows,
                   run.partial_failure_count,
                   run.claims_weight,
                   run.language_weight,
                   run.tone_weight,
                   run.verification_weight,
                   run.remediation_weight,
                   row_stats.*,
                   semantic_stats.*
              FROM scoped_run run
              CROSS JOIN row_stats
              CROSS JOIN semantic_stats
            """;

    private static final String ATTEMPT_SQL = """
            WITH authorized_route AS (
                SELECT route_run.id AS route_run_id,
                       route_run.project_id,
                       COALESCE(
                           route_run.root_run_id,
                           route_run.id
                       ) AS canonical_root_run_id,
                       route_row.id AS route_row_id,
                       route_row.origin_row_id
                  FROM push_quality_product_runs_v1 route_run
                  JOIN push_evaluation_rows route_row
                    ON route_row.project_id = route_run.project_id
                   AND route_row.run_id = route_run.id
                 WHERE route_run.project_id = :projectId
                   AND route_run.id = :runId
                   AND route_row.id = :rowId
            )
            SELECT route.route_run_id,
                   route.project_id,
                   route.route_row_id,
                   evaluation.id AS row_evaluation_id,
                   attempt.id AS stage_attempt_id,
                   attempt.semantic_batch_id,
                   attempt.semantic_task_type,
                   attempt.attempt_number,
                   attempt.status AS attempt_status,
                   attempt.failure_reason_code,
                   attempt.semantic_execution_id,
                   attempt.started_at,
                   attempt.completed_at,
                   batch.status AS batch_status,
                   batch.retention_deadline,
                   result.id AS stage_result_id,
                   result.output_fingerprint
              FROM authorized_route route
              JOIN push_row_evaluations evaluation
                ON evaluation.project_id = route.project_id
               AND evaluation.root_run_id =
                   route.canonical_root_run_id
               AND evaluation.origin_row_id = route.origin_row_id
               AND evaluation.id = :rowEvaluationId
              JOIN push_semantic_stage_attempts attempt
                ON attempt.project_id = evaluation.project_id
               AND attempt.row_evaluation_id = evaluation.id
               AND attempt.id = :stageAttemptId
              JOIN push_semantic_batches batch
                ON batch.project_id = attempt.project_id
               AND batch.id = attempt.semantic_batch_id
              LEFT JOIN push_semantic_stage_results result
                ON result.project_id = attempt.project_id
               AND result.semantic_batch_id = attempt.semantic_batch_id
               AND result.semantic_execution_id =
                   attempt.semantic_execution_id
               AND result.stage_attempt_id = attempt.id
             LIMIT 1
            """;

    private final DatabaseClient database;

    public PostgresPushScoreExplanationRepository(DatabaseClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Mono<ScoreAggregate> aggregate(UUID projectId, UUID runId) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(runId, "runId");
        return database.sql(AGGREGATE_SQL)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .map((row, metadata) -> aggregate(row))
                .one();
    }

    @Override
    public Mono<SemanticAttemptBinding> findAttempt(
            UUID projectId,
            UUID runId,
            UUID rowId,
            UUID rowEvaluationId,
            UUID stageAttemptId
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(rowId, "rowId");
        Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
        Objects.requireNonNull(stageAttemptId, "stageAttemptId");
        return database.sql(ATTEMPT_SQL)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .bind("rowId", rowId)
                .bind("rowEvaluationId", rowEvaluationId)
                .bind("stageAttemptId", stageAttemptId)
                .map((row, metadata) -> attempt(row))
                .one();
    }

    private static ScoreAggregate aggregate(Row row) {
        Map<String, Integer> verdicts = new LinkedHashMap<>();
        verdicts.put("PASS", integer(row, "passed_rows"));
        verdicts.put("WARN", integer(row, "warning_rows"));
        verdicts.put("REVIEW", integer(row, "review_rows"));
        verdicts.put("BLOCK", integer(row, "blocked_rows"));
        Map<String, BigDecimal> dimensions = new LinkedHashMap<>();
        putIfPresent(dimensions, CLARITY, decimal(row, "clarity_average"));
        putIfPresent(dimensions, BREVITY, decimal(row, "brevity_average"));
        putIfPresent(
                dimensions,
                TITLE_BODY_CONSISTENCY,
                decimal(row, "consistency_average")
        );
        putIfPresent(
                dimensions,
                TITLE_BODY_COMPLEMENTARITY,
                decimal(row, "complementarity_average")
        );
        putIfPresent(
                dimensions,
                LANGUAGE_STYLE,
                decimal(row, "language_style_average")
        );
        putIfPresent(dimensions, PROFILE_CLAIMS, decimal(
                row,
                "claims_average"
        ));
        putIfPresent(dimensions, PROFILE_LANGUAGE, decimal(
                row,
                "profile_language_average"
        ));
        putIfPresent(dimensions, PROFILE_TONE, decimal(
                row,
                "tone_average"
        ));
        putIfPresent(dimensions, PROFILE_VERIFICATION, decimal(
                row,
                "verification_average"
        ));
        putIfPresent(dimensions, PROFILE_REMEDIATION, decimal(
                row,
                "remediation_average"
        ));
        Map<String, BigDecimal> weights = new LinkedHashMap<>();
        putIfPresent(weights, PROFILE_CLAIMS, decimalOr(
                row, "claims_effective_weight_average", "claims_weight"
        ));
        putIfPresent(weights, PROFILE_LANGUAGE, decimalOr(
                row, "language_effective_weight_average", "language_weight"
        ));
        putIfPresent(weights, PROFILE_TONE, decimalOr(
                row, "tone_effective_weight_average", "tone_weight"
        ));
        putIfPresent(weights, PROFILE_VERIFICATION, decimalOr(
                row,
                "verification_effective_weight_average",
                "verification_weight"
        ));
        putIfPresent(weights, PROFILE_REMEDIATION, decimalOr(
                row,
                "remediation_effective_weight_average",
                "remediation_weight"
        ));
        Map<String, BigDecimal> contributions = new LinkedHashMap<>();
        putIfPresent(contributions, PROFILE_CLAIMS, decimal(
                row, "claims_contribution_average"
        ));
        putIfPresent(contributions, PROFILE_LANGUAGE, decimal(
                row, "language_contribution_average"
        ));
        putIfPresent(contributions, PROFILE_TONE, decimal(
                row, "tone_contribution_average"
        ));
        putIfPresent(contributions, PROFILE_VERIFICATION, decimal(
                row, "verification_contribution_average"
        ));
        putIfPresent(contributions, PROFILE_REMEDIATION, decimal(
                row, "remediation_contribution_average"
        ));
        return new ScoreAggregate(
                required(row, "run_id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "run_status", String.class),
                decimal(row, "total_score"),
                row.get("verdict", String.class),
                integer(row, "total_rows"),
                integer(row, "partial_failure_count"),
                integer(row, "included_rows"),
                requiredDecimal(row, "score_sum"),
                decimal(row, "minimum_score"),
                decimal(row, "maximum_score"),
                verdicts,
                dimensions,
                weights,
                contributions,
                textOr(row, "score_definition_version",
                        SCORE_DEFINITION_VERSION),
                textOr(row, "threshold_version", THRESHOLD_VERSION),
                textOr(row, "hard_gate_policy_version",
                        HARD_GATE_POLICY_VERSION),
                Boolean.TRUE.equals(row.get(
                        "versions_consistent",
                        Boolean.class
                )),
                integer(row, "attempt_count"),
                integer(row, "completed_attempt_count"),
                longValue(row, "input_tokens"),
                longValue(row, "output_tokens"),
                longValue(row, "latency_millis")
        );
    }

    private static SemanticAttemptBinding attempt(Row row) {
        return new SemanticAttemptBinding(
                required(row, "project_id", UUID.class),
                required(row, "route_run_id", UUID.class),
                required(row, "route_row_id", UUID.class),
                required(row, "row_evaluation_id", UUID.class),
                required(row, "stage_attempt_id", UUID.class),
                required(row, "semantic_batch_id", UUID.class),
                required(row, "semantic_task_type", String.class),
                integer(row, "attempt_number"),
                required(row, "attempt_status", String.class),
                row.get("failure_reason_code", String.class),
                required(row, "semantic_execution_id", UUID.class),
                row.get("stage_result_id", UUID.class),
                row.get("output_fingerprint", String.class),
                required(row, "batch_status", String.class),
                instant(row, "retention_deadline"),
                instant(row, "started_at"),
                nullableInstant(row, "completed_at")
        );
    }

    private static void putIfPresent(
            Map<String, BigDecimal> values,
            String key,
            BigDecimal value
    ) {
        if (value != null) {
            values.put(key, value);
        }
    }

    private static int integer(Row row, String name) {
        Number value = number(row, name);
        return Math.toIntExact(value.longValue());
    }

    private static long longValue(Row row, String name) {
        return number(row, name).longValue();
    }

    private static Number number(Row row, String name) {
        Object value = Objects.requireNonNull(row.get(name), name);
        if (value instanceof Number number) {
            return number;
        }
        throw new IllegalStateException(name + " is not numeric");
    }

    private static BigDecimal requiredDecimal(Row row, String name) {
        return Objects.requireNonNull(decimal(row, name), name);
    }

    private static BigDecimal decimal(Row row, String name) {
        Object value = row.get(name);
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return new BigDecimal(number.toString());
        }
        return new BigDecimal(value.toString());
    }

    private static BigDecimal decimalOr(
            Row row,
            String preferred,
            String fallback
    ) {
        BigDecimal value = decimal(row, preferred);
        return value == null ? decimal(row, fallback) : value;
    }

    private static String textOr(Row row, String name, String fallback) {
        String value = row.get(name, String.class);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static Instant instant(Row row, String name) {
        return Objects.requireNonNull(nullableInstant(row, name), name);
    }

    private static Instant nullableInstant(Row row, String name) {
        Object value = row.get(name);
        if (value == null) {
            return null;
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime offset) {
            return offset.toInstant();
        }
        throw new IllegalStateException(name + " has an unsupported type");
    }

    private static <T> T required(Row row, String name, Class<T> type) {
        return Objects.requireNonNull(row.get(name, type), name);
    }
}
