package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.application.PushRowReadPort;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.*;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
public class PostgresPushRowReadRepository
    implements PushRowReadPort {

    private static final String ROWS_SQL = """
        WITH live_run AS (
            SELECT id,
                   effective_source_state,
                   COALESCE(
                       jsonb_array_length(
                           input_snapshot_json #> ARRAY[
                               'profileRuntime',
                               'evaluatorPublication',
                               'bindings'
                           ]
                       ),
                       0
                   ) AS total_checks
              FROM push_quality_product_runs_v1
             WHERE project_id = :projectId
               AND id = :runId
        ),
        """ + PushBlockingAttributionSql.BLOCKING_CTES + """
        row_count AS (
            SELECT count(*) AS total_items,
                   count(*) FILTER (
                       WHERE r.effective_verdict = 'PASS'
                   ) AS pass_verdict_count,
                   count(*) FILTER (
                       WHERE r.effective_verdict = 'REVIEW'
                   ) AS review_verdict_count,
                   count(*) FILTER (
                       WHERE r.effective_verdict = 'WARN'
                   ) AS warn_verdict_count,
                   count(*) FILTER (
                       WHERE r.effective_verdict = 'BLOCK'
                   ) AS block_verdict_count,
                   count(*) FILTER (
                       WHERE r.max_severity = 'INFO'
                   ) AS info_severity_count,
                   count(*) FILTER (
                       WHERE r.max_severity = 'LOW'
                   ) AS low_severity_count,
                   count(*) FILTER (
                       WHERE r.max_severity = 'MEDIUM'
                   ) AS medium_severity_count,
                   count(*) FILTER (
                       WHERE r.max_severity = 'HIGH'
                   ) AS high_severity_count,
                   count(*) FILTER (
                       WHERE r.max_severity = 'CRITICAL'
                   ) AS critical_severity_count
              FROM push_evaluation_rows r
              JOIN live_run s ON s.id = r.run_id
             WHERE r.project_id = :projectId
               AND (
                   :blockingEvaluatorCode IS NULL
                   OR EXISTS (
                       SELECT 1
                         FROM blocked_row_attributions attribution
                        WHERE attribution.row_id = r.id
                          AND attribution.evaluator_code =
                              :blockingEvaluatorCode
                   )
               )
        ),
        row_page AS (
            SELECT r.id AS row_id,
                   r.row_number,
                   r.system_verdict,
                   r.effective_verdict,
                   r.quality_score,
                   r.max_severity,
                   r.requires_human_review,
                   r.cluster_id,
                   COALESCE(
                       (
                           r.display_metrics_json
                               ->> 'semanticClusterSize'
                       )::integer,
                       CASE
                           WHEN r.cluster_id IS NULL THEN 0
                           ELSE 1
                       END
                   ) AS cluster_size,
                   COALESCE(
                       (
                           r.display_metrics_json
                               ->> 'semanticNearDuplicate'
                       )::boolean,
                       FALSE
                   ) AS semantic_near_duplicate,
                   r.semantic_state,
                   r.review_state,
                   CASE
                       WHEN s.effective_source_state <> 'AVAILABLE'
                       THEN s.effective_source_state
                       ELSE r.source_state
                   END AS row_source_state,
                   CASE
                       WHEN s.effective_source_state <> 'AVAILABLE'
                       THEN s.effective_source_state
                       ELSE r.content_visibility
                   END AS content_visibility,
                   r.row_version,
                   r.review_version,
                   initial.id AS initial_row_evaluation_id,
                   COALESCE(
                       progress_evaluation.id,
                       latest.id
                   ) AS latest_row_evaluation_id,
                   COALESCE(
                       progress_evaluation.revision_number,
                       latest.revision_number
                   ) AS latest_revision_number,
                   COALESCE(
                       progress_evaluation.status,
                       latest.status
                   ) AS latest_revision_status,
                   COALESCE(progress.input_tokens, 0)::bigint
                       AS input_tokens,
                   COALESCE(progress.output_tokens, 0)::bigint
                       AS output_tokens,
                   COALESCE(progress.duration_millis, 0)::bigint
                       AS processing_duration_millis,
                   LEAST(
                       s.total_checks,
                       GREATEST(
                           COALESCE(
                               jsonb_array_length(
                                   r.display_metrics_json
                                       -> 'evaluatorResults'
                               ),
                               0
                           ),
                           COALESCE(
                               jsonb_array_length(
                                   r.display_metrics_json
                                       -> 'liveEvaluatorResults'
                               ),
                               0
                           ),
                           COALESCE(progress.completed_checks, 0)
                       )
                   )::integer AS completed_checks,
                   s.total_checks::integer AS total_checks,
                   r.updated_at AS row_updated_at
              FROM push_evaluation_rows r
              JOIN live_run s ON s.id = r.run_id
              LEFT JOIN push_row_evaluations initial
                ON initial.id = r.initial_row_evaluation_id
               AND initial.project_id = r.project_id
               AND initial.source_run_id = r.run_id
               AND initial.source_row_id = r.id
              LEFT JOIN push_row_evaluations latest
                ON latest.id = r.latest_row_evaluation_id
               AND latest.project_id = r.project_id
               AND latest.source_run_id = r.run_id
               AND latest.source_row_id = r.id
               AND latest.execution_kind
                   IS DISTINCT FROM 'EVALUATOR_RERUN'
              LEFT JOIN LATERAL (
                  SELECT candidate.id,
                         candidate.revision_number,
                         candidate.status
                    FROM push_row_evaluations candidate
                   WHERE candidate.project_id = r.project_id
                     AND candidate.source_run_id = r.run_id
                     AND candidate.source_row_id = r.id
                     AND candidate.execution_kind
                         IS DISTINCT FROM 'EVALUATOR_RERUN'
                   ORDER BY candidate.revision_number DESC,
                            candidate.created_at DESC,
                            candidate.id DESC
                   LIMIT 1
              ) progress_evaluation ON TRUE
              LEFT JOIN LATERAL (
                  SELECT COALESCE(sum(attempt.input_tokens), 0)::bigint
                             AS input_tokens,
                         COALESCE(sum(attempt.output_tokens), 0)::bigint
                             AS output_tokens,
                         COALESCE(sum(attempt.latency_millis), 0)::bigint
                             AS duration_millis,
                         count(DISTINCT attempt.semantic_batch_id) FILTER (
                             WHERE attempt.semantic_task_type =
                                   'CONFIGURABLE_EVALUATOR_EXECUTE'
                               AND attempt.status IN (
                                   'COMPLETED',
                                   'ABSTAINED',
                                   'INVALID_OUTPUT',
                                   'REJECTED_BY_VALIDATOR',
                                   'RETRYABLE_FAILURE',
                                   'FAILED'
                               )
                         )::integer AS completed_checks
                    FROM push_semantic_stage_attempts attempt
                   WHERE attempt.project_id = r.project_id
                     AND attempt.run_id = r.run_id
                     AND attempt.row_evaluation_id =
                         progress_evaluation.id
              ) progress ON TRUE
             WHERE r.project_id = :projectId
               AND (
                   :blockingEvaluatorCode IS NULL
                   OR EXISTS (
                       SELECT 1
                         FROM blocked_row_attributions attribution
                        WHERE attribution.row_id = r.id
                          AND attribution.evaluator_code =
                              :blockingEvaluatorCode
                   )
               )
             ORDER BY r.row_number ASC, r.id ASC
             LIMIT :limit
             OFFSET :offset
        )
        SELECT s.id AS run_id,
               c.total_items,
               c.pass_verdict_count,
               c.review_verdict_count,
               c.warn_verdict_count,
               c.block_verdict_count,
               c.info_severity_count,
               c.low_severity_count,
               c.medium_severity_count,
               c.high_severity_count,
               c.critical_severity_count,
               p.row_id,
               p.row_number,
               p.system_verdict,
               p.effective_verdict,
               p.quality_score,
               p.max_severity,
               p.requires_human_review,
               p.cluster_id,
               p.cluster_size,
               p.semantic_near_duplicate,
               p.semantic_state,
               p.review_state,
               p.row_source_state,
               p.content_visibility,
               p.row_version,
               p.review_version,
               p.initial_row_evaluation_id,
               p.latest_row_evaluation_id,
               p.latest_revision_number,
               p.latest_revision_status,
               p.input_tokens,
               p.output_tokens,
               p.processing_duration_millis,
               p.completed_checks,
               p.total_checks,
               p.row_updated_at
          FROM live_run s
          CROSS JOIN row_count c
          LEFT JOIN row_page p ON TRUE
         ORDER BY p.row_number ASC NULLS LAST, p.row_id ASC NULLS LAST
        """;

    private final DatabaseClient database;

    public PostgresPushRowReadRepository(DatabaseClient database) {
        this.database = database;
    }

    @Override
    public Mono<RowsPage> findRows(
        UUID projectId,
        UUID runId,
        String blockingEvaluatorCode,
        int page,
        int size
    ) {
        validatePage(page, size);
        if (projectId == null || runId == null) {
            return Mono.empty();
        }
        long offset = Math.multiplyExact((long) page, size);
        DatabaseClient.GenericExecuteSpec query = database.sql(ROWS_SQL)
            .bind("projectId", projectId)
            .bind("runId", runId);
        query = blockingEvaluatorCode == null
            ? query.bindNull("blockingEvaluatorCode", String.class)
            : query.bind("blockingEvaluatorCode", blockingEvaluatorCode);
        return query
            .bind("offset", offset)
            .bind("limit", size)
            .map((row, metadata) -> mapPageRow(row))
            .all()
            .collectList()
            .flatMap(rows -> rows.isEmpty()
                ? Mono.empty()
                : Mono.just(rowsPage(page, size, rows)));
    }

    private PageQueryRow mapPageRow(Row row) {
        UUID rowId = row.get("row_id", UUID.class);
        RowItem item = rowId == null ? null : new RowItem(
            rowId,
            requiredInt(row, "row_number"),
            nullableEnum(row.get("system_verdict", String.class), Verdict.class),
            nullableEnum(row.get("effective_verdict", String.class), Verdict.class),
            decimal(row.get("quality_score")),
            nullableEnum(row.get("max_severity", String.class), Severity.class),
            requiredBoolean(row, "requires_human_review"),
            row.get("cluster_id", UUID.class),
            requiredInt(row, "cluster_size"),
            requiredBoolean(row, "semantic_near_duplicate"),
            requiredEnum(row, "semantic_state", SemanticState.class),
            requiredEnum(row, "review_state", ReviewState.class),
            requiredEnum(row, "row_source_state", SourceState.class),
            requiredEnum(row, "content_visibility", ContentVisibility.class),
            requiredLong(row, "row_version"),
            requiredLong(row, "review_version"),
            row.get("initial_row_evaluation_id", UUID.class),
            row.get("latest_row_evaluation_id", UUID.class),
            nullableInteger(row.get("latest_revision_number")),
            nullableEnum(
                row.get("latest_revision_status", String.class),
                RowEvaluationStatus.class
            ),
            requiredLong(row, "input_tokens"),
            requiredLong(row, "output_tokens"),
            requiredLong(row, "processing_duration_millis"),
            requiredInt(row, "completed_checks"),
            requiredInt(row, "total_checks"),
            requiredInstant(row, "row_updated_at")
        );
        return new PageQueryRow(
            row.get("run_id", UUID.class),
            requiredLong(row, "total_items"),
            effectiveVerdictCounts(row),
            severityCounts(row),
            item
        );
    }

    private static Map<String, Long> effectiveVerdictCounts(Row row) {
        return Map.of(
            "PASS", requiredLong(row, "pass_verdict_count"),
            "REVIEW", requiredLong(row, "review_verdict_count"),
            "WARN", requiredLong(row, "warn_verdict_count"),
            "BLOCK", requiredLong(row, "block_verdict_count")
        );
    }

    private static Map<String, Long> severityCounts(Row row) {
        return Map.of(
            "INFO", requiredLong(row, "info_severity_count"),
            "LOW", requiredLong(row, "low_severity_count"),
            "MEDIUM", requiredLong(row, "medium_severity_count"),
            "HIGH", requiredLong(row, "high_severity_count"),
            "CRITICAL", requiredLong(row, "critical_severity_count")
        );
    }

    private static RowsPage rowsPage(
        int page,
        int size,
        List<PageQueryRow> rows
    ) {
        PageQueryRow first = rows.getFirst();
        List<RowItem> items = rows.stream()
            .map(PageQueryRow::item)
            .filter(java.util.Objects::nonNull)
            .toList();
        long totalPages = first.totalItems() / size
            + (first.totalItems() % size == 0 ? 0 : 1);
        return new RowsPage(
            first.runId(),
            page,
            size,
            first.totalItems(),
            totalPages,
            first.effectiveVerdictCounts(),
            first.severityCounts(),
            items
        );
    }

    private static int requiredInt(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.canConvertToInt()) {
            throw new IllegalArgumentException(
                "evaluator evaluator lineage integer is missing: " + field
            );
        }
        return value.intValue();
    }

    private static long requiredLong(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.canConvertToLong()) {
            throw new IllegalArgumentException(
                "evaluator evaluator lineage long is missing: " + field
            );
        }
        return value.longValue();
    }

    private static void validatePage(int page, int size) {
        if (page < 0) {
            throw new IllegalArgumentException("page must be zero-based");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("size must be between one and 200");
        }
    }

    private static int requiredInt(Row row, String column) {
        return requiredNumber(row, column).intValue();
    }

    private static long requiredLong(Row row, String column) {
        return requiredNumber(row, column).longValue();
    }

    private static Number requiredNumber(Row row, String column) {
        Object value = row.get(column);
        if (value instanceof Number number) {
            return number;
        }
        throw new IllegalStateException(
            "Required Push Quality numeric column is missing: " + column
        );
    }

    private static boolean requiredBoolean(Row row, String column) {
        Boolean value = row.get(column, Boolean.class);
        if (value == null) {
            throw new IllegalStateException(
                "Required Push Quality boolean column is missing: " + column
            );
        }
        return value;
    }

    private static Integer nullableInteger(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }

    private static Long nullableLong(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    private static Double nullableDouble(Object value) {
        return value instanceof Number number ? number.doubleValue() : null;
    }

    private static BigDecimal decimal(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        throw new IllegalStateException("Push Quality score has an invalid type");
    }

    private static Instant requiredInstant(Row row, String column) {
        Instant value = nullableInstant(row.get(column));
        if (value == null) {
            throw new IllegalStateException(
                "Required Push Quality timestamp is missing: " + column
            );
        }
        return value;
    }

    private static Instant nullableInstant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime.toInstant();
        }
        throw new IllegalStateException(
            "Unsupported Push Quality timestamp type: " + value.getClass()
        );
    }

    private static <T extends Enum<T>> T requiredEnum(
        Row row,
        String column,
        Class<T> type
    ) {
        T value = nullableEnum(row.get(column, String.class), type);
        if (value == null) {
            throw new IllegalStateException(
                "Required Push Quality enum column is missing: " + column
            );
        }
        return value;
    }

    private static <T extends Enum<T>> T nullableEnum(
        String value,
        Class<T> type
    ) {
        return value == null ? null : Enum.valueOf(type, value);
    }

    private record PageQueryRow(
        UUID runId,
        long totalItems,
        Map<String, Long> effectiveVerdictCounts,
        Map<String, Long> severityCounts,
        RowItem item
    ) {
    }
}
