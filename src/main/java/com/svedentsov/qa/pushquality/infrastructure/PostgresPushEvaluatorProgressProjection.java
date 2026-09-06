package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application
    .PushEvaluatorProgressProjectionPort;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .EvaluatorOutcome;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Atomic live read-model projection for validated evaluator results.
 *
 * <p>Live results are kept in a separate JSON member so they cannot mutate
 * the canonical evaluator result array. The canonical row commit replaces
 * the complete display-metrics document and therefore removes this temporary
 * member once the row has finished.</p>
 */
@Repository
public class PostgresPushEvaluatorProgressProjection
    implements PushEvaluatorProgressProjectionPort {

    static final String LIVE_RESULTS_MEMBER = "liveEvaluatorResults";

    private static final String UPSERT_SQL = """
        UPDATE push_evaluation_rows source_row
           SET display_metrics_json = jsonb_set(
                   COALESCE(source_row.display_metrics_json, '{}'::jsonb),
                   '{liveEvaluatorResults}',
                   (
                       SELECT jsonb_agg(
                                  merged.result
                                  ORDER BY merged.result ->> 'evaluatorCode'
                              )
                         FROM (
                             SELECT existing.value AS result
                               FROM jsonb_array_elements(COALESCE(
                                    source_row.display_metrics_json
                                        -> 'liveEvaluatorResults',
                                    '[]'::jsonb
                               )) existing(value)
                              WHERE existing.value ->> 'evaluatorCode'
                                  <> :evaluatorCode
                             UNION ALL
                             SELECT CAST(:resultJson AS jsonb)
                         ) merged
                   ),
                   TRUE
               ),
               updated_at = clock_timestamp()
          FROM push_row_evaluations evaluation
         WHERE evaluation.id = :rowEvaluationId
           AND evaluation.project_id = :projectId
           AND evaluation.source_run_id = :runId
           AND evaluation.source_row_id = source_row.id
           AND source_row.project_id = evaluation.project_id
           AND source_row.run_id = evaluation.source_run_id
           AND evaluation.execution_kind
               IS DISTINCT FROM 'EVALUATOR_RERUN'
           AND evaluation.status IN ('EVALUATING', 'COMPLETED')
           AND (evaluation.command_reason IS DISTINCT FROM 'EVALUATOR_TEST_DIAGNOSTIC' OR evaluation.status = 'EVALUATING')
        """;

    private static final String VERIFIED_RERUN_ANCHOR_SQL = """
        SELECT EXISTS (
            SELECT 1
              FROM push_row_evaluations evaluation
              JOIN push_evaluator_rerun_targets target
                ON target.id = evaluation.id
               AND target.project_id = evaluation.project_id
               AND target.source_run_id = evaluation.source_run_id
               AND target.source_row_id = evaluation.source_row_id
              JOIN push_evaluator_rerun_operations operation
                ON operation.id = target.operation_id
               AND operation.project_id = target.project_id
               AND operation.source_run_id = target.source_run_id
             WHERE evaluation.id = :rowEvaluationId
               AND evaluation.project_id = :projectId
               AND evaluation.source_run_id = :runId
               AND evaluation.execution_kind = 'EVALUATOR_RERUN'
               AND operation.evaluator_code = :evaluatorCode
        ) AS verified_rerun_anchor
        """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;

    public PostgresPushEvaluatorProgressProjection(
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
    public Mono<Void> project(
        UUID projectId,
        UUID runId,
        UUID rowEvaluationId,
        ConfigurableEvaluatorTaskOutput output
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
        Objects.requireNonNull(output, "output");
        return Flux.fromIterable(projectedResults(output))
            .concatMap(result -> upsert(
                projectId,
                runId,
                rowEvaluationId,
                result
            ))
            .then();
    }

    List<ObjectNode> projectedResults(
        ConfigurableEvaluatorTaskOutput output
    ) {
        if (output instanceof ConfigurableEvaluatorScoreOutput numeric) {
            return numeric.results().stream()
                .map(this::numericResult)
                .toList();
        }
        if (output instanceof ConfigurableEvaluatorOutput categorical) {
            return categorical.results().stream()
                .map(this::categoricalResult)
                .toList();
        }
        throw new IllegalArgumentException(
            "Unsupported configurable evaluator output"
        );
    }

    private Mono<Void> upsert(
        UUID projectId,
        UUID runId,
        UUID rowEvaluationId,
        ObjectNode result
    ) {
        String evaluatorCode = result.path("evaluatorCode").asText();
        return database.sql(UPSERT_SQL)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .bind("rowEvaluationId", rowEvaluationId)
            .bind("evaluatorCode", evaluatorCode)
            .bind("resultJson", json(result))
            .fetch()
            .rowsUpdated()
            .flatMap(updated -> {
                if (updated == 1) {
                    return Mono.empty();
                }
                return database.sql(VERIFIED_RERUN_ANCHOR_SQL)
                    .bind("projectId", projectId)
                    .bind("runId", runId)
                    .bind("rowEvaluationId", rowEvaluationId)
                    .bind("evaluatorCode", evaluatorCode)
                    .map((row, metadata) -> Boolean.TRUE.equals(
                        row.get("verified_rerun_anchor", Boolean.class)
                    ))
                    .one()
                    .defaultIfEmpty(false)
                    .flatMap(verified -> verified
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                            "Evaluator progress projection target is unavailable"
                        )));
            });
    }

    private ObjectNode numericResult(
        ConfigurableEvaluatorScoreResult result
    ) {
        ObjectNode projected = common(
            result.ruleCode().name(),
            "COMPLETED",
            "push-evaluator-result-envelope-v2",
            "EVALUATOR_SCORE_AVAILABLE"
        );
        projected.put(
            "score",
            result.score().multiply(BigDecimal.valueOf(100))
                .setScale(3, RoundingMode.HALF_UP)
        );
        projected.put("rawScore", result.score());
        projected.put("reason", result.reason());
        ArrayNode evidence = objectMapper.valueToTree(result.evidence());
        projected.set("evidence", evidence);
        return projected;
    }

    private ObjectNode categoricalResult(
        ConfigurableEvaluatorResult result
    ) {
        String status = result.outcome() == EvaluatorOutcome.ABSTAIN
            ? "ABSTAINED"
            : "COMPLETED";
        String summary = result.reasonCode() == null
            ? result.outcome().name()
            : result.reasonCode().name();
        ObjectNode projected = common(
            result.ruleCode().name(),
            status,
            "push-evaluator-result-envelope-v1",
            summary
        );
        projected.put("outcomeCode", result.outcome().name());
        BigDecimal score = categoricalScore(result.outcome());
        if (score != null) {
            projected.put("score", score);
        }
        return projected;
    }

    private ObjectNode common(
        String evaluatorCode,
        String status,
        String schemaVersion,
        String summaryCode
    ) {
        ObjectNode result = objectMapper.createObjectNode();
        result.put("evaluatorCode", evaluatorCode);
        result.put("status", status);
        result.put("applicable", true);
        result.put("resultSchemaVersion", schemaVersion);
        result.put("safeSummaryCode", summaryCode);
        result.put("decisionAuthority", "DECISION_ELIGIBLE");
        result.put("applicability", "APPLICABLE");
        result.put("executionStatus", "COMPLETED");
        return result;
    }

    private Json json(JsonNode value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                "Cannot encode evaluator progress projection",
                exception
            );
        }
    }

    private static BigDecimal categoricalScore(EvaluatorOutcome outcome) {
        return switch (outcome) {
            case COMPLIANT -> BigDecimal.valueOf(100);
            case MINOR_DEVIATION -> BigDecimal.valueOf(75);
            case MAJOR_DEVIATION -> BigDecimal.valueOf(40);
            case VIOLATION -> BigDecimal.ZERO;
            case REVIEW, ABSTAIN -> null;
        };
    }
}
