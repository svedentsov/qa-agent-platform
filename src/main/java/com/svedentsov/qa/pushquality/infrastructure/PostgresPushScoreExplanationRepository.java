package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushScoreExplanationPort;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts.AuditScoreSnapshot;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts.ScoreFormulaSnapshot;
import io.r2dbc.postgresql.codec.Json;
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

import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.*;

/**
 * PostgreSQL read model that mirrors the production batch aggregation set.
 */
@Repository
public class PostgresPushScoreExplanationRepository
    implements PushScoreExplanationPort {

    static final String AGGREGATE_SQL = """
        WITH scoped_run AS (
            SELECT run.id,
                   run.project_id,
                   run.status,
                   run.total_score,
                   run.verdict,
                   run.total_rows,
                   run.partial_failure_count,
                   run.score_formula_result_json,
                   profile.thresholds_json -> 'scoreFormula'
                       AS score_formula_json
              FROM push_evaluation_runs run
              LEFT JOIN push_evaluation_profiles profile
                ON profile.project_id = run.project_id
               AND profile.id = run.profile_id
               AND (
                   profile.version = run.profile_version
                   OR EXISTS (
                       SELECT 1
                         FROM push_evaluator_profile_publications exact_publication
                        WHERE exact_publication.project_id = run.project_id
                          AND exact_publication.profile_id = run.profile_id
                          AND exact_publication.profile_version = run.profile_version
                   )
               )
             WHERE run.project_id = :projectId
               AND run.id = :runId
        ),
        scored_rows AS (
            SELECT row.id AS row_id,
                   row.quality_score,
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
        dimension_observations AS (
            SELECT scored.row_id,
                   dimension.key AS dimension_code,
                   (dimension.value #>> '{}')::numeric AS score
              FROM scored_rows scored
              CROSS JOIN LATERAL jsonb_each(COALESCE(
                  scored.display_metrics_json -> 'dimensions',
                  '{}'::jsonb
              )) dimension
             WHERE jsonb_typeof(dimension.value) = 'number'
        ),
        dimension_counts AS (
            SELECT row_id,
                   count(*)::numeric AS dimension_count
              FROM dimension_observations
             GROUP BY row_id
        ),
        dimension_rollup AS (
            SELECT observation.dimension_code,
                   avg(observation.score) AS average_score,
                   avg(100::numeric / count.dimension_count)
                       AS average_weight
              FROM dimension_observations observation
              JOIN dimension_counts count
                ON count.row_id = observation.row_id
             GROUP BY observation.dimension_code
        ),
        dimension_stats AS (
            SELECT COALESCE(jsonb_object_agg(
                       dimension_code,
                       average_score
                       ORDER BY dimension_code
                   ), '{}'::jsonb) AS dimension_averages,
                   COALESCE(jsonb_object_agg(
                       dimension_code,
                       average_weight
                       ORDER BY dimension_code
                   ), '{}'::jsonb) AS dimension_weights,
                   COALESCE(jsonb_object_agg(
                       dimension_code,
                       average_score * average_weight / 100
                       ORDER BY dimension_code
                   ), '{}'::jsonb) AS dimension_contributions
              FROM dimension_rollup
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
               run.score_formula_json,
               run.score_formula_result_json,
               row_stats.*,
               dimension_stats.*,
               semantic_stats.*
          FROM scoped_run run
          CROSS JOIN row_stats
          CROSS JOIN dimension_stats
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
                batch.run_id AS semantic_run_id,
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
    private final ObjectMapper objectMapper;

    public PostgresPushScoreExplanationRepository(
        DatabaseClient database,
        ObjectMapper objectMapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.objectMapper = Objects.requireNonNull(
            objectMapper,
            "objectMapper"
        );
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

    private ScoreAggregate aggregate(Row row) {
        Map<String, Integer> verdicts = new LinkedHashMap<>();
        verdicts.put("PASS", integer(row, "passed_rows"));
        verdicts.put("WARN", integer(row, "warning_rows"));
        verdicts.put("REVIEW", integer(row, "review_rows"));
        verdicts.put("BLOCK", integer(row, "blocked_rows"));
        Map<String, BigDecimal> dimensions = decimalMap(
            row,
            "dimension_averages"
        );
        Map<String, BigDecimal> weights = decimalMap(
            row,
            "dimension_weights"
        );
        Map<String, BigDecimal> contributions = decimalMap(
            row,
            "dimension_contributions"
        );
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
            longValue(row, "latency_millis"),
            jsonObject(
                row,
                "score_formula_json",
                ScoreFormulaSnapshot.class
            ),
            jsonObject(
                row,
                "score_formula_result_json",
                AuditScoreSnapshot.class
            )
        );
    }

    private <T> T jsonObject(Row row, String column, Class<T> type) {
        Json encoded = row.get(column, Json.class);
        if (encoded == null) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(encoded.asString());
            if (node == null || node.isNull() || !node.isObject()) {
                throw new IllegalStateException(column + " is not an object");
            }
            return objectMapper.treeToValue(node, type);
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored numeric score explanation is invalid: " + column,
                error
            );
        }
    }

    private Map<String, BigDecimal> decimalMap(Row row, String column) {
        Json encoded = row.get(column, Json.class);
        if (encoded == null) {
            return Map.of();
        }
        try {
            JsonNode object = objectMapper.readTree(encoded.asString());
            if (object == null || !object.isObject()) {
                throw new IllegalStateException(column + " is not an object");
            }
            Map<String, BigDecimal> values = new LinkedHashMap<>();
            object.fields().forEachRemaining(entry -> {
                if (!entry.getValue().isNumber()) {
                    throw new IllegalStateException(
                        column + " contains a non-numeric value"
                    );
                }
                values.put(entry.getKey(), entry.getValue().decimalValue());
            });
            return values;
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored score dimension map is invalid: " + column,
                error
            );
        }
    }

    private static SemanticAttemptBinding attempt(Row row) {
        return new SemanticAttemptBinding(
            required(row, "project_id", UUID.class),
            required(row, "route_run_id", UUID.class),
            required(row, "route_row_id", UUID.class),
            required(row, "row_evaluation_id", UUID.class),
            required(row, "stage_attempt_id", UUID.class),
            required(row, "semantic_batch_id", UUID.class),
            required(row, "semantic_run_id", UUID.class),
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
