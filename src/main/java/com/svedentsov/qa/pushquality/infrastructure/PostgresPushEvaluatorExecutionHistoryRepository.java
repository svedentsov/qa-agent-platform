package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionHistoryPort;
import com.svedentsov.qa.pushquality.application.PushPackagedEvaluatorRegistry;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.*;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * PostgreSQL projection of exact evaluator pins onto completed/active runs.
 */
@Repository
public class PostgresPushEvaluatorExecutionHistoryRepository
    implements PushEvaluatorExecutionHistoryPort {

    private static final String SELECT = """
        SELECT run.project_id,
               evaluator.evaluator_code,
               evaluator.evaluator_version_id,
               evaluator.evaluator_version,
               run.id AS run_id,
               run.profile_id,
               binding.profile_family_id,
               profile.name AS profile_name,
               run.profile_version,
               evaluator.family_code,
               evaluator.mechanisms,
               evaluator.execution_mechanism,
               evaluator.task_type,
               CASE
                   WHEN evaluator.result_schema_version
                            = 'configurable-evaluator-score-v2'
                       OR evaluator_results.observed_result_schema_version
                            = 'push-evaluator-result-envelope-v2'
                   THEN 'push-evaluator-result-envelope-v2'
                   ELSE evaluator_results.observed_result_schema_version
               END AS result_schema_version,
               run.status AS run_status,
               run.source_state,
               run.verdict AS run_verdict,
               run.total_rows,
               run.processed_rows,
               GREATEST(
                   COALESCE(findings.finding_count, 0),
                   COALESCE(evaluator_results.violation_count, 0)
               )::integer
                   AS finding_count,
               COALESCE(attempts.attempt_count, 0)::integer
                   AS semantic_attempt_count,
               COALESCE(attempts.incomplete_attempt_count, 0)::integer
                   AS incomplete_semantic_attempt_count,
               COALESCE(attempts.input_tokens, 0)::integer
                   AS input_tokens,
               COALESCE(attempts.output_tokens, 0)::integer
                   AS output_tokens,
               COALESCE(attempts.latency_millis, 0)::bigint
                   AS semantic_latency_millis,
               COALESCE(
                   evaluator_results.numeric_not_applicable_count,
                   0
               )::integer AS numeric_not_applicable_count,
               COALESCE(
                   evaluator_results.numeric_scored_count,
                   0
               )::integer AS numeric_scored_count,
               evaluator_results.numeric_average_score,
               latest_attempt.id AS latest_semantic_attempt_id,
               evaluator.execution_mechanism = 'LLM'
                   OR COALESCE(attempts.llm_exchange_count, 0) > 0
                   AS llm_execution,
               COALESCE(semantic_members.member_count, 0) > 1
                   AND COALESCE(attempts.attempt_count, 0) > 0
                   AS shared_semantic_trace,
               run.started_at,
               run.completed_at
          FROM push_evaluation_runs run
          JOIN push_evaluation_profiles profile
            ON profile.project_id = run.project_id
           AND profile.id = run.profile_id
           AND profile.version = run.profile_version
          LEFT JOIN push_evaluation_profile_version_bindings binding
            ON binding.project_id = run.project_id
           AND binding.profile_id = run.profile_id
          JOIN LATERAL (
                SELECT value ->> 'evaluatorCode' AS evaluator_code,
                       (value ->> 'evaluatorVersionId')::uuid
                           AS evaluator_version_id,
                       (value ->> 'evaluatorVersion')::integer
                           AS evaluator_version,
                       value ->> 'familyCode' AS family_code,
                       CASE
                           WHEN value -> 'executionConfiguration'
                                    ->> 'mechanism'
                                IN ('LLM', 'DETERMINISTIC')
                           THEN jsonb_build_array(
                                value -> 'executionConfiguration'
                                    ->> 'mechanism'
                           )
                           ELSE NULL::jsonb
                       END AS mechanisms,
                       value -> 'executionConfiguration'
                           ->> 'mechanism' AS execution_mechanism,
                       value ->> 'taskType' AS task_type,
                       value -> 'executionConfiguration' -> 'output'
                           ->> 'schemaVersion' AS result_schema_version
                  FROM push_evaluator_profile_publications publication
                 CROSS JOIN LATERAL jsonb_array_elements(
                       publication.evaluator_bindings_json
                 ) value
                 WHERE publication.project_id = run.project_id
                   AND publication.profile_id = run.profile_id
                   AND publication.profile_version = run.profile_version
                UNION ALL
                SELECT value ->> 'evaluatorCode' AS evaluator_code,
                       (value -> 'versionBinding' ->>
                           'evaluatorVersionId')::uuid
                           AS evaluator_version_id,
                       (value -> 'versionBinding' ->>
                           'evaluatorVersion')::integer
                           AS evaluator_version,
                       value ->> 'familyCode' AS family_code,
                       value -> 'mechanisms' AS mechanisms,
                       CASE
                           WHEN value -> 'mechanisms'
                                ?| ARRAY['SEMANTIC', 'HYBRID']
                           THEN 'LLM'
                           ELSE 'DETERMINISTIC'
                       END AS execution_mechanism,
                       COALESCE(
                           value ->> 'taskType',
                           'CONFIGURABLE_EVALUATOR_EXECUTE'
                        ) AS task_type,
                       value -> 'executionConfiguration' -> 'output'
                           ->> 'schemaVersion' AS result_schema_version
                  FROM push_profile_publication_snapshots snapshot
                 CROSS JOIN LATERAL jsonb_array_elements(
                       snapshot.publication_snapshot_json
                           -> 'resolvedEvaluators'
                 ) value
                 WHERE snapshot.project_id = run.project_id
                   AND snapshot.profile_id = run.profile_id
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_evaluator_profile_publications current
                        WHERE current.project_id = run.project_id
                          AND current.profile_id = run.profile_id
                          AND current.profile_version = run.profile_version
                   )
                UNION ALL
                SELECT :evaluatorCode AS evaluator_code,
                       CAST(:systemEvaluatorVersionId AS uuid)
                           AS evaluator_version_id,
                       1 AS evaluator_version,
                       :systemFamilyCode AS family_code,
                       CAST(:systemMechanisms AS jsonb) AS mechanisms,
                       'DETERMINISTIC' AS execution_mechanism,
                       'SYSTEM_EVALUATE' AS task_type,
                       NULL::text AS result_schema_version
                 WHERE :systemEvaluator
          ) evaluator ON TRUE
          LEFT JOIN LATERAL (
                SELECT count(*) AS finding_count
                  FROM push_evaluation_findings finding
                 WHERE finding.project_id = run.project_id
                   AND finding.run_id = run.id
                   AND finding.rule_code = evaluator.evaluator_code
          ) findings ON TRUE
          LEFT JOIN LATERAL (
                SELECT count(*) FILTER (
                           WHERE rule_result ->> 'status' = 'COMPLETED'
                             AND rule_result ->> 'outcomeCode' IN (
                                 'MINOR_DEVIATION',
                                 'MAJOR_DEVIATION',
                                 'VIOLATION'
                             )
                       ) AS violation_count,
                       count(*) FILTER (
                           WHERE rule_result ->> 'resultSchemaVersion'
                               = 'push-evaluator-result-envelope-v2'
                             AND rule_result ->> 'applicability'
                               = 'NOT_APPLICABLE'
                       ) AS numeric_not_applicable_count,
                       count(*) FILTER (
                           WHERE rule_result ->> 'resultSchemaVersion'
                               = 'push-evaluator-result-envelope-v2'
                             AND rule_result ->> 'applicability'
                               = 'APPLICABLE'
                             AND rule_result ->> 'executionStatus'
                               = 'COMPLETED'
                             AND jsonb_typeof(rule_result -> 'rawScore')
                               = 'number'
                       ) AS numeric_scored_count,
                       avg((rule_result ->> 'rawScore')::numeric) FILTER (
                           WHERE rule_result ->> 'resultSchemaVersion'
                               = 'push-evaluator-result-envelope-v2'
                             AND rule_result ->> 'applicability'
                               = 'APPLICABLE'
                             AND rule_result ->> 'executionStatus'
                               = 'COMPLETED'
                             AND jsonb_typeof(rule_result -> 'rawScore')
                               = 'number'
                       ) AS numeric_average_score,
                       max(rule_result ->> 'resultSchemaVersion') FILTER (
                           WHERE rule_result ->> 'resultSchemaVersion'
                               = 'push-evaluator-result-envelope-v2'
                       ) AS observed_result_schema_version
                  FROM push_evaluation_rows evaluated_row
                 CROSS JOIN LATERAL jsonb_array_elements(COALESCE(
                       evaluated_row.display_metrics_json
                           -> 'evaluatorResults',
                       '[]'::jsonb
                 )) rule_result
                 WHERE evaluated_row.project_id = run.project_id
                   AND evaluated_row.run_id = run.id
                   AND rule_result ->> 'evaluatorCode'
                       = evaluator.evaluator_code
          ) evaluator_results ON TRUE
          LEFT JOIN LATERAL (
                SELECT count(*) AS attempt_count,
                       count(*) FILTER (
                           WHERE attempt.status <> 'COMPLETED'
                       ) AS incomplete_attempt_count,
                       count(exchange.attempt_id)
                           AS llm_exchange_count,
                       sum(attempt.input_tokens) AS input_tokens,
                       sum(attempt.output_tokens) AS output_tokens,
                       sum(attempt.latency_millis) AS latency_millis
                  FROM push_semantic_stage_attempts attempt
                  JOIN push_semantic_batches batch
                    ON batch.project_id = attempt.project_id
                   AND batch.run_id = attempt.run_id
                   AND batch.id = attempt.semantic_batch_id
                  JOIN push_row_evaluations row_evaluation
                    ON row_evaluation.project_id = run.project_id
                   AND row_evaluation.source_run_id = run.id
                   AND row_evaluation.id = attempt.row_evaluation_id
                  LEFT JOIN push_semantic_llm_exchanges exchange
                    ON exchange.attempt_id = attempt.id
                   AND exchange.project_id = run.project_id
                   AND exchange.run_id = run.id
                 WHERE (
                       evaluator.execution_mechanism = 'LLM'
                       OR exchange.attempt_id IS NOT NULL
                   )
                   AND attempt.semantic_task_type
                       = evaluator.task_type
                   AND (
                       attempt.semantic_task_type
                           <> 'CONFIGURABLE_EVALUATOR_EXECUTE'
                       OR EXISTS (
                           SELECT 1
                             FROM jsonb_array_elements(
                                  batch.expected_references_json
                             ) reference
                            WHERE right(
                                  lower(reference ->> 'itemRef'),
                                  length(evaluator.evaluator_code) + 1
                            ) = ':' || lower(evaluator.evaluator_code)
                       )
                   )
          ) attempts ON TRUE
          LEFT JOIN LATERAL (
                SELECT attempt.id
                  FROM push_semantic_stage_attempts attempt
                  JOIN push_semantic_batches batch
                    ON batch.project_id = attempt.project_id
                   AND batch.run_id = attempt.run_id
                   AND batch.id = attempt.semantic_batch_id
                  JOIN push_row_evaluations row_evaluation
                    ON row_evaluation.project_id = run.project_id
                   AND row_evaluation.source_run_id = run.id
                   AND row_evaluation.id = attempt.row_evaluation_id
                  LEFT JOIN push_semantic_llm_exchanges exchange
                    ON exchange.attempt_id = attempt.id
                   AND exchange.project_id = run.project_id
                   AND exchange.run_id = run.id
                 WHERE (
                       evaluator.execution_mechanism = 'LLM'
                       OR exchange.attempt_id IS NOT NULL
                   )
                   AND attempt.semantic_task_type
                       = evaluator.task_type
                   AND (
                       attempt.semantic_task_type
                           <> 'CONFIGURABLE_EVALUATOR_EXECUTE'
                       OR EXISTS (
                           SELECT 1
                             FROM jsonb_array_elements(
                                  batch.expected_references_json
                             ) reference
                            WHERE right(
                                  lower(reference ->> 'itemRef'),
                                  length(evaluator.evaluator_code) + 1
                            ) = ':' || lower(evaluator.evaluator_code)
                       )
                   )
                 ORDER BY attempt.started_at DESC, attempt.id DESC
                 LIMIT 1
          ) latest_attempt ON TRUE
          LEFT JOIN LATERAL (
                SELECT COALESCE(max(jsonb_array_length(
                           batch.expected_references_json
                       )), 0) AS member_count
                  FROM push_semantic_stage_attempts attempt
                  JOIN push_semantic_batches batch
                    ON batch.project_id = attempt.project_id
                   AND batch.run_id = attempt.run_id
                   AND batch.id = attempt.semantic_batch_id
                  LEFT JOIN push_semantic_llm_exchanges exchange
                    ON exchange.attempt_id = attempt.id
                   AND exchange.project_id = run.project_id
                   AND exchange.run_id = run.id
                 WHERE (
                       evaluator.execution_mechanism = 'LLM'
                       OR exchange.attempt_id IS NOT NULL
                   )
                   AND attempt.run_id = run.id
                   AND attempt.semantic_task_type = evaluator.task_type
                   AND (
                       attempt.semantic_task_type
                           <> 'CONFIGURABLE_EVALUATOR_EXECUTE'
                       OR EXISTS (
                           SELECT 1
                             FROM jsonb_array_elements(
                                  batch.expected_references_json
                             ) reference
                            WHERE right(
                                  lower(reference ->> 'itemRef'),
                                  length(evaluator.evaluator_code) + 1
                            ) = ':' || lower(evaluator.evaluator_code)
                       )
                   )
          ) semantic_members ON TRUE
         WHERE run.started_at IS NOT NULL
           AND run.deleted_at IS NULL
           AND evaluator.evaluator_version_id IS NOT NULL
        """;

    private static final String SELECT_ROWS = """
        SELECT source_row.id AS row_id,
               source_row.row_number,
               source_row.source_state,
               jsonb_strip_nulls(jsonb_build_object(
                   'titleCodePoints', source_row.display_metrics_json
                       -> 'titleCodePoints',
                   'titleGraphemes', source_row.display_metrics_json
                       -> 'titleGraphemes',
                   'titleUtf8Bytes', source_row.display_metrics_json
                       -> 'titleUtf8Bytes',
                   'descriptionCodePoints', source_row.display_metrics_json
                       -> 'descriptionCodePoints',
                   'descriptionGraphemes', source_row.display_metrics_json
                       -> 'descriptionGraphemes',
                   'descriptionUtf8Bytes', source_row.display_metrics_json
                       -> 'descriptionUtf8Bytes',
                   'payloadUtf8Bytes', source_row.display_metrics_json
                       -> 'payloadUtf8Bytes',
                   'recipientGroupSize', source_row.display_metrics_json
                       -> 'recipientGroupSize',
                   'exactContentGroupSize', source_row.display_metrics_json
                       -> 'exactContentGroupSize',
                   'dimensions', source_row.display_metrics_json
                       -> 'dimensions'
               )) AS input_values,
               COALESCE(
                   evaluator_result.value,
                   jsonb_build_object(
                       'evaluatorCode', :evaluatorCode,
                       'status', 'UNAVAILABLE',
                       'safeSummaryCode',
                           'EVALUATOR_RESULT_NOT_MATERIALIZED'
                   )
               ) AS evaluator_result,
               COALESCE(findings.items, '[]'::jsonb) AS findings
          FROM push_evaluation_rows source_row
          LEFT JOIN LATERAL (
                SELECT value
                  FROM jsonb_array_elements(COALESCE(
                       source_row.display_metrics_json
                           -> 'evaluatorResults',
                       '[]'::jsonb
                  )) value
                 WHERE value ->> 'evaluatorCode' = :evaluatorCode
                 LIMIT 1
          ) evaluator_result ON TRUE
          LEFT JOIN LATERAL (
                SELECT jsonb_agg(jsonb_build_object(
                           'findingId', finding.id,
                           'severity', finding.severity,
                           'verificationStatus',
                               finding.verification_status,
                           'evidence', finding.evidence,
                           'details', finding.details_json
                       ) ORDER BY finding.created_at, finding.id) AS items
                  FROM push_evaluation_findings finding
                 WHERE finding.project_id = source_row.project_id
                   AND finding.run_id = source_row.run_id
                   AND finding.row_id = source_row.id
                   AND finding.rule_code = :evaluatorCode
          ) findings ON TRUE
         WHERE source_row.project_id = :projectId
           AND source_row.run_id = :runId
         ORDER BY source_row.row_number
        """;

    private static final String SELECT_LLM_EXCHANGES = """
        SELECT attempt.id AS attempt_id,
               attempt.status,
               attempt.semantic_task_type,
               exchange.model_name,
               attempt.prompt_version,
               exchange.request_text,
               exchange.response_text,
               exchange.unavailable_reason,
               attempt.input_tokens,
               attempt.output_tokens,
               attempt.latency_millis,
               attempt.started_at,
               attempt.completed_at
          FROM push_evaluation_runs run
          JOIN LATERAL (
                SELECT value ->> 'evaluatorCode' AS evaluator_code,
                       value ->> 'taskType' AS task_type,
                       NULL::jsonb AS mechanisms
                  FROM push_evaluator_profile_publications publication
                 CROSS JOIN LATERAL jsonb_array_elements(
                       publication.evaluator_bindings_json
                 ) value
                 WHERE publication.project_id = run.project_id
                   AND publication.profile_id = run.profile_id
                   AND publication.profile_version = run.profile_version
                UNION ALL
                SELECT value ->> 'evaluatorCode' AS evaluator_code,
                       COALESCE(
                           value ->> 'taskType',
                           'CONFIGURABLE_EVALUATOR_EXECUTE'
                       ) AS task_type,
                       value -> 'mechanisms' AS mechanisms
                  FROM push_profile_publication_snapshots snapshot
                 CROSS JOIN LATERAL jsonb_array_elements(
                       snapshot.publication_snapshot_json
                           -> 'resolvedEvaluators'
                 ) value
                 WHERE snapshot.project_id = run.project_id
                   AND snapshot.profile_id = run.profile_id
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_evaluator_profile_publications current
                        WHERE current.project_id = run.project_id
                          AND current.profile_id = run.profile_id
                          AND current.profile_version = run.profile_version
                   )
          ) evaluator ON TRUE
          JOIN push_row_evaluations row_evaluation
            ON row_evaluation.project_id = run.project_id
           AND row_evaluation.source_run_id = run.id
          JOIN push_semantic_stage_attempts attempt
            ON attempt.row_evaluation_id = row_evaluation.id
          JOIN push_semantic_batches batch
            ON batch.project_id = attempt.project_id
           AND batch.run_id = attempt.run_id
           AND batch.id = attempt.semantic_batch_id
          JOIN push_semantic_llm_exchanges exchange
            ON exchange.attempt_id = attempt.id
           AND exchange.project_id = run.project_id
           AND exchange.run_id = run.id
         WHERE run.project_id = :projectId
           AND run.id = :runId
           AND run.deleted_at IS NULL
           AND evaluator.evaluator_code = :evaluatorCode
           AND attempt.semantic_task_type = evaluator.task_type
           AND (
               attempt.semantic_task_type <> 'CONFIGURABLE_EVALUATOR_EXECUTE'
               OR EXISTS (
                   SELECT 1
                     FROM jsonb_array_elements(
                          batch.expected_references_json
                     ) reference
                    WHERE right(
                          lower(reference ->> 'itemRef'),
                          length(evaluator.evaluator_code) + 1
                    ) = ':' || lower(evaluator.evaluator_code)
               )
           )
         ORDER BY attempt.started_at, attempt.id
        """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;

    public PostgresPushEvaluatorExecutionHistoryRepository(
        DatabaseClient database,
        ObjectMapper objectMapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    @Override
    public Flux<ExecutionSummary> list(ExecutionQuery query) {
        var system = PushPackagedEvaluatorRegistry.findSystem(
            query.evaluatorCode()
        );
        UUID systemVersionId = system.map(value -> UUID.nameUUIDFromBytes((
            "push-system-evaluator-v1|" + value.evaluatorCode() + '|'
                + value.definitionDigest()
        ).getBytes(StandardCharsets.UTF_8))).orElse(new UUID(0L, 0L));
        String systemMechanisms = system
            .map(value -> "[\"" + value.mechanism().name() + "\"]")
            .orElse("[\"DETERMINISTIC\"]");
        String systemFamilyCode = system
            .map(PushPackagedEvaluatorRegistry.SystemDefinition
                ::familyCode)
            .orElse("GENERAL");
        StringBuilder sql = new StringBuilder(SELECT)
            .append(" AND run.project_id = :projectId")
            .append(" AND evaluator.evaluator_code = :evaluatorCode");
        if (query.evaluatorVersion() != null) {
            sql.append(" AND evaluator.evaluator_version = :evaluatorVersion");
        }
        if (query.status() != null) {
            sql.append(" AND run.status = :status");
        }
        if (query.profileId() != null) {
            sql.append(" AND run.profile_id = :profileId");
        }
        if (query.runId() != null) {
            sql.append(" AND run.id = :runId");
        }
        if (query.from() != null) {
            sql.append(" AND run.started_at >= :fromTime");
        }
        if (query.to() != null) {
            sql.append(" AND run.started_at < :toTime");
        }
        if (query.cursorStartedAt() != null) {
            sql.append(" AND (run.started_at, run.id) < "
                + "(:cursorStartedAt, :cursorRunId)");
        }
        sql.append(" ORDER BY run.started_at DESC, run.id DESC")
            .append(" LIMIT :queryLimit");
        DatabaseClient.GenericExecuteSpec statement = database.sql(
                sql.toString()
            )
            .bind("projectId", query.projectId())
            .bind("evaluatorCode", query.evaluatorCode())
            .bind("systemEvaluator", system.isPresent())
            .bind("systemEvaluatorVersionId", systemVersionId)
            .bind("systemMechanisms", systemMechanisms)
            .bind("systemFamilyCode", systemFamilyCode)
            .bind("queryLimit", query.limit());
        if (query.evaluatorVersion() != null) {
            statement = statement.bind("evaluatorVersion", query.evaluatorVersion());
        }
        if (query.status() != null) {
            statement = statement.bind("status", query.status());
        }
        if (query.profileId() != null) {
            statement = statement.bind("profileId", query.profileId());
        }
        if (query.runId() != null) {
            statement = statement.bind("runId", query.runId());
        }
        if (query.from() != null) {
            statement = statement.bind("fromTime", timestamp(query.from()));
        }
        if (query.to() != null) {
            statement = statement.bind("toTime", timestamp(query.to()));
        }
        if (query.cursorStartedAt() != null) {
            statement = statement
                .bind("cursorStartedAt", timestamp(
                    query.cursorStartedAt()
                ))
                .bind("cursorRunId", query.cursorRunId());
        }
        return statement.map((row, ignored) -> summary(row)).all();
    }

    @Override
    public Mono<ExecutionSummary> find(
        UUID projectId,
        String evaluatorCode,
        UUID runId
    ) {
        return list(new ExecutionQuery(
            projectId,
            evaluatorCode,
            null,
            null,
            null,
            runId,
            null,
            null,
            null,
            null,
            1
        )).next();
    }

    @Override
    public Flux<ExecutionRow> findRows(
        UUID projectId,
        String evaluatorCode,
        UUID runId
    ) {
        return database.sql(SELECT_ROWS)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .bind("runId", runId)
            .map((row, ignored) -> executionRow(row))
            .all();
    }

    @Override
    public Flux<LlmExchange> findLlmExchanges(
        UUID projectId,
        String evaluatorCode,
        UUID runId
    ) {
        return database.sql(SELECT_LLM_EXCHANGES)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .bind("runId", runId)
            .map((row, ignored) -> new LlmExchange(
                uuid(row, "attempt_id"),
                text(row, "status"),
                text(row, "semantic_task_type"),
                text(row, "model_name"),
                text(row, "prompt_version"),
                text(row, "request_text"),
                row.get("response_text", String.class),
                row.get("unavailable_reason", String.class),
                integer(row, "input_tokens"),
                integer(row, "output_tokens"),
                number(row, "latency_millis"),
                instant(row, "started_at"),
                optionalInstant(row, "completed_at")
            ))
            .all();
    }

    private ExecutionRow executionRow(Row row) {
        return new ExecutionRow(
            uuid(row, "row_id"),
            integer(row, "row_number"),
            text(row, "source_state"),
            json(row, "input_values"),
            json(row, "evaluator_result"),
            findings(row)
        );
    }

    private List<ExecutionFinding> findings(Row row) {
        try {
            return objectMapper.convertValue(
                json(row, "findings"),
                new TypeReference<List<ExecutionFinding>>() {
                }
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not decode evaluator execution findings",
                error
            );
        }
    }

    private com.fasterxml.jackson.databind.JsonNode json(
        Row row,
        String column
    ) {
        Json value = Objects.requireNonNull(row.get(column, Json.class), column);
        try {
            return objectMapper.readTree(value.asString());
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not decode evaluator execution " + column,
                error
            );
        }
    }

    private ExecutionSummary summary(Row row) {
        Instant startedAt = instant(row, "started_at");
        Instant completedAt = optionalInstant(row, "completed_at");
        long runLatency = completedAt == null
            ? 0 : Math.max(0, completedAt.toEpochMilli()
                              - startedAt.toEpochMilli());
        long semanticLatency = number(row, "semantic_latency_millis");
        UUID projectId = uuid(row, "project_id");
        UUID runId = uuid(row, "run_id");
        String status = text(row, "run_status");
        int findings = integer(row, "finding_count");
        int semanticAttempts = integer(row, "semantic_attempt_count");
        int incompleteSemanticAttempts = integer(
            row,
            "incomplete_semantic_attempt_count"
        );
        int totalRows = integer(row, "total_rows");
        String resultSchemaVersion = row.get(
            "result_schema_version",
            String.class
        );
        boolean numeric = "push-evaluator-result-envelope-v2".equals(
            resultSchemaVersion
        );
        int numericNotApplicable = integer(
            row,
            "numeric_not_applicable_count"
        );
        int numericScored = integer(row, "numeric_scored_count");
        int numericExpected = Math.max(0, totalRows - numericNotApplicable);
        BigDecimal averageScore = numeric
            ? row.get("numeric_average_score", BigDecimal.class)
            : null;
        if (averageScore != null) {
            averageScore = averageScore
                .setScale(6, RoundingMode.HALF_UP)
                .stripTrailingZeros();
        }
        BigDecimal scoreCoverage = numeric && numericExpected > 0
            ? BigDecimal.valueOf(numericScored)
                .divide(
                    BigDecimal.valueOf(numericExpected),
                    6,
                    RoundingMode.HALF_UP
                ).stripTrailingZeros()
            : null;
        return new ExecutionSummary(
            projectId,
            text(row, "evaluator_code"),
            uuid(row, "evaluator_version_id"),
            integer(row, "evaluator_version"),
            runId,
            uuid(row, "profile_id"),
            row.get("profile_family_id", UUID.class),
            text(row, "profile_name"),
            integer(row, "profile_version"),
            text(row, "family_code"),
            mechanisms(row),
            status,
            text(row, "source_state"),
            outcome(
                status,
                findings,
                numeric,
                averageScore,
                scoreCoverage,
                Boolean.TRUE.equals(row.get(
                    "llm_execution",
                    Boolean.class
                )),
                semanticAttempts,
                incompleteSemanticAttempts
            ),
            row.get("run_verdict", String.class),
            totalRows,
            integer(row, "processed_rows"),
            findings,
            semanticAttempts,
            integer(row, "input_tokens"),
            integer(row, "output_tokens"),
            semanticLatency > 0 ? semanticLatency : runLatency,
            row.get("latest_semantic_attempt_id", UUID.class),
            Boolean.TRUE.equals(row.get(
                "shared_semantic_trace",
                Boolean.class
            )),
            startedAt,
            completedAt,
            "/ai-agent-testing/push-quality/" + runId
                + "?projectId=" + projectId,
            resultSchemaVersion,
            averageScore,
            scoreCoverage
        );
    }

    private List<String> mechanisms(Row row) {
        Json encoded = row.get("mechanisms", Json.class);
        if (encoded != null) {
            try {
                List<String> values = objectMapper.readValue(
                    encoded.asString(),
                    new TypeReference<List<String>>() {
                    }
                );
                if (!values.isEmpty()) {
                    return values;
                }
            } catch (Exception error) {
                throw new IllegalStateException(
                    "Could not decode evaluator execution mechanisms",
                    error
                );
            }
        }
        if (Boolean.TRUE.equals(row.get("llm_execution", Boolean.class))) {
            return List.of("LLM");
        }
        String executionMechanism = row.get(
            "execution_mechanism",
            String.class
        );
        if (executionMechanism != null && !executionMechanism.isBlank()) {
            return List.of(executionMechanism);
        }
        throw new IllegalStateException(
            "Exact evaluator execution mechanism is missing"
        );
    }

    private static OutcomeState outcome(
        String status,
        int findings,
        boolean numeric,
        BigDecimal averageScore,
        BigDecimal scoreCoverage,
        boolean llmExecution,
        int semanticAttempts,
        int incompleteSemanticAttempts
    ) {
        return switch (status) {
            case "COMPLETED" -> numeric
                ? averageScore != null
                    && scoreCoverage != null
                    && BigDecimal.ONE.compareTo(scoreCoverage) == 0
                    ? OutcomeState.SCORED
                    : OutcomeState.INCOMPLETE
                : llmExecution
                && (semanticAttempts == 0
                || incompleteSemanticAttempts > 0)
                ? OutcomeState.INCOMPLETE
                : findings == 0
                  ? OutcomeState.NO_VIOLATIONS
                  : OutcomeState.VIOLATIONS_FOUND;
            case "FAILED" -> OutcomeState.FAILED;
            case "CANCELLED" -> OutcomeState.CANCELLED;
            default -> OutcomeState.INCOMPLETE;
        };
    }

    private static UUID uuid(Row row, String column) {
        return Objects.requireNonNull(row.get(column, UUID.class), column);
    }

    private static String text(Row row, String column) {
        return Objects.requireNonNull(row.get(column, String.class), column);
    }

    private static int integer(Row row, String column) {
        return Objects.requireNonNull(row.get(column, Integer.class), column);
    }

    private static long number(Row row, String column) {
        return Objects.requireNonNull(row.get(column, Long.class), column);
    }

    private static Instant instant(Row row, String column) {
        return Objects.requireNonNull(
            row.get(column, OffsetDateTime.class),
            column
        ).toInstant();
    }

    private static Instant optionalInstant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return OffsetDateTime.ofInstant(instant, java.time.ZoneOffset.UTC);
    }
}
