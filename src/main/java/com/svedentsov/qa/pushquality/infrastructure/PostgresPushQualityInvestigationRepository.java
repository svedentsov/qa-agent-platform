package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityInvestigationQueryPort;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.AffectedRowsSort;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * PostgreSQL read model for quality investigation. Both operations are
 * bounded and expand the stored evaluator-result arrays only once.
 */
@Repository
public class PostgresPushQualityInvestigationRepository
    implements PushQualityInvestigationQueryPort {

    private static final String MAIN_SQL = """
        WITH selected_runs AS MATERIALIZED (
            SELECT run.id,
                   NULLIF(
                       run.preflight_summary_json ->> 'sourceFilename',
                       ''
                   ) AS source_filename,
                   run.effective_source_state AS source_state,
                   run.run_type,
                   run.status,
                   run.total_rows,
                   run.processed_rows,
                   run.total_score,
                   run.verdict AS system_batch_verdict,
                   run.config_fingerprint,
                   run.source_sha256 AS population_fingerprint,
                   run.profile_id,
                   run.profile_version,
                   run.created_at,
                   run.updated_at,
                   run.completed_at,
                   run.input_snapshot_json #> ARRAY[
                       'profileRuntime',
                       'evaluatorPublication',
                       'bindings'
                   ] AS bindings
              FROM push_quality_product_runs_v1 run
             WHERE run.project_id = :projectId
               AND COALESCE(
                       run.completed_at,
                       run.updated_at,
                       run.created_at
                   ) >= :from
               AND COALESCE(
                       run.completed_at,
                       run.updated_at,
                       run.created_at
                   ) <= :to
               AND run.run_type IN (
                   SELECT jsonb_array_elements_text(
                       CAST(:runTypes AS jsonb)
                   )
               )
             ORDER BY COALESCE(
                          run.completed_at,
                          run.updated_at,
                          run.created_at
                      ) DESC,
                      run.id DESC
             LIMIT :limit
        ),
        catalog AS MATERIALIZED (
            SELECT run.id AS run_id,
                   binding.ordinality::integer AS evaluator_ordinal,
                   binding.value ->> 'evaluatorCode' AS evaluator_code,
                   COALESCE(
                       definition.label,
                       binding.value ->> 'evaluatorCode'
                   ) AS evaluator_name,
                   definition.description AS evaluator_description,
                   COALESCE(
                       NULLIF(binding.value ->> 'familyCode', ''),
                       'OTHER'
                   ) AS family_code,
                   NULLIF(
                       binding.value ->> 'evaluatorVersionId',
                       ''
                   )::uuid AS evaluator_version_id,
                   CASE
                       WHEN binding.value ->> 'evaluatorVersion'
                           ~ '^[0-9]+$'
                       THEN (binding.value ->> 'evaluatorVersion')::integer
                       ELSE NULL
                   END AS evaluator_version
              FROM selected_runs run
              CROSS JOIN LATERAL jsonb_array_elements(
                  COALESCE(run.bindings, '[]'::jsonb)
              ) WITH ORDINALITY binding(value, ordinality)
              LEFT JOIN push_evaluator_template_definitions definition
                ON definition.evaluator_code =
                   binding.value ->> 'evaluatorCode'
             WHERE NULLIF(
                       binding.value ->> 'evaluatorCode',
                       ''
                   ) IS NOT NULL
        ),
        result_candidates AS MATERIALIZED (
            SELECT source_row.run_id,
                   source_row.id AS row_id,
                   candidate.priority,
                   candidate.value AS result,
                   catalog.evaluator_code
              FROM push_evaluation_rows source_row
              JOIN selected_runs run ON run.id = source_row.run_id
              CROSS JOIN LATERAL (
                  SELECT live.value, 0 AS priority
                    FROM jsonb_array_elements(COALESCE(
                         source_row.display_metrics_json
                             -> 'liveEvaluatorResults',
                         '[]'::jsonb
                    )) live(value)
                  UNION ALL
                  SELECT canonical.value, 1 AS priority
                    FROM jsonb_array_elements(COALESCE(
                         source_row.display_metrics_json
                             -> 'evaluatorResults',
                         '[]'::jsonb
                    )) canonical(value)
              ) candidate
              JOIN catalog
                ON catalog.run_id = source_row.run_id
               AND catalog.evaluator_code =
                   candidate.value ->> 'evaluatorCode'
             WHERE source_row.project_id = :projectId
        ),
        normalized AS MATERIALIZED (
            SELECT DISTINCT ON (
                       candidate.run_id,
                       candidate.row_id,
                       candidate.evaluator_code
                   )
                   candidate.run_id,
                   candidate.row_id,
                   candidate.evaluator_code,
                   candidate.result,
                   COALESCE(
                       candidate.result ->> 'executionStatus',
                       candidate.result ->> 'status',
                       'NOT_CALCULATED'
                   ) AS result_status,
                   COALESCE(
                       candidate.result ->> 'applicability',
                       CASE
                           WHEN COALESCE(
                               (candidate.result ->> 'applicable')::boolean,
                               TRUE
                           )
                           THEN 'APPLICABLE'
                           ELSE 'NOT_APPLICABLE'
                       END
                   ) AS applicability
              FROM result_candidates candidate
             ORDER BY candidate.run_id,
                      candidate.row_id,
                      candidate.evaluator_code,
                      candidate.priority
        ),
        evaluator_aggregates AS MATERIALIZED (
            SELECT result.run_id,
                   result.evaluator_code,
                   count(DISTINCT result.row_id)::integer AS observed_rows,
                   count(DISTINCT result.row_id) FILTER (
                       WHERE result.result_status = 'COMPLETED'
                         AND jsonb_typeof(result.result -> 'score') = 'number'
                   )::integer AS scored_rows,
                   count(DISTINCT result.row_id) FILTER (
                       WHERE result.applicability = 'NOT_APPLICABLE'
                   )::integer AS not_applicable_rows,
                   count(DISTINCT result.row_id) FILTER (
                       WHERE result.applicability <> 'NOT_APPLICABLE'
                         AND (
                             result.result_status <> 'COMPLETED'
                             OR jsonb_typeof(result.result -> 'score')
                                IS DISTINCT FROM 'number'
                         )
                   )::integer AS failed_rows,
                   count(DISTINCT result.row_id) FILTER (
                       WHERE result.applicability <> 'NOT_APPLICABLE'
                         AND (
                             result.result_status <> 'COMPLETED'
                             OR jsonb_typeof(result.result -> 'score')
                                IS DISTINCT FROM 'number'
                             OR (result.result ->> 'score')::numeric < 80
                         )
                   )::integer AS affected_observed_rows,
                   round(avg((result.result ->> 'score')::numeric) FILTER (
                       WHERE result.result_status = 'COMPLETED'
                         AND jsonb_typeof(result.result -> 'score') = 'number'
                   ), 3) AS average_score,
                   max(NULLIF(
                       result.result ->> 'scoreGroupId',
                       ''
                   )) AS score_group_id
              FROM normalized result
             GROUP BY result.run_id, result.evaluator_code
        ),
        run_rollup AS MATERIALIZED (
            SELECT run.id AS run_id,
                   GREATEST(
                       run.updated_at,
                       COALESCE(max(source_row.updated_at), run.updated_at)
                   ) AS data_watermark,
                   CASE max(CASE COALESCE(
                       source_row.effective_verdict,
                       source_row.system_verdict
                   )
                       WHEN 'BLOCK' THEN 3
                       WHEN 'REVIEW' THEN 2
                       WHEN 'WARN' THEN 1
                       WHEN 'PASS' THEN 0
                       ELSE NULL
                   END)
                       WHEN 3 THEN 'BLOCK'
                       WHEN 2 THEN 'REVIEW'
                       WHEN 1 THEN 'WARN'
                       WHEN 0 THEN 'PASS'
                       ELSE run.system_batch_verdict
                   END AS effective_batch_verdict
              FROM selected_runs run
              LEFT JOIN push_evaluation_rows source_row
                ON source_row.project_id = :projectId
               AND source_row.run_id = run.id
             GROUP BY run.id,
                      run.updated_at,
                      run.system_batch_verdict
        )
        SELECT run.id AS run_id,
               run.source_filename,
               run.source_state,
               run.run_type,
               run.status,
               run.total_rows,
               run.processed_rows,
               run.total_score,
               run.system_batch_verdict,
               rollup.effective_batch_verdict,
               run.config_fingerprint,
               run.population_fingerprint,
               run.profile_id,
               run.profile_version,
               run.created_at,
               run.updated_at,
               run.completed_at,
               rollup.data_watermark,
               catalog.evaluator_ordinal,
               catalog.evaluator_code,
               catalog.evaluator_name,
               catalog.evaluator_description,
               catalog.family_code,
               COALESCE(
                   aggregate.score_group_id,
                   'UNGROUPED'
               ) AS score_group_id,
               catalog.evaluator_version_id,
               catalog.evaluator_version,
               COALESCE(aggregate.observed_rows, 0)::integer
                   AS observed_rows,
               COALESCE(aggregate.scored_rows, 0)::integer
                   AS scored_rows,
               COALESCE(aggregate.not_applicable_rows, 0)::integer
                   AS not_applicable_rows,
               COALESCE(aggregate.failed_rows, 0)::integer
                   AS failed_rows,
               GREATEST(
                   run.total_rows - COALESCE(aggregate.observed_rows, 0),
                   0
               )::integer AS missing_rows,
               (
                   COALESCE(aggregate.affected_observed_rows, 0)
                   + GREATEST(
                       run.total_rows - COALESCE(
                           aggregate.observed_rows,
                           0
                       ),
                       0
                   )
               )::integer AS affected_rows,
               CASE
                   WHEN run.total_rows = 0 THEN 0::numeric
                   ELSE round(
                       100::numeric * COALESCE(
                           aggregate.scored_rows,
                           0
                       ) / run.total_rows,
                       2
                   )
               END AS coverage_percent,
               aggregate.average_score,
               CASE
                   WHEN catalog.evaluator_code IS NULL
                   THEN NULL
                   WHEN COALESCE(aggregate.scored_rows, 0) = 0
                    AND COALESCE(aggregate.not_applicable_rows, 0) = 0
                   THEN 'NOT_CALCULATED'
                   WHEN COALESCE(aggregate.failed_rows, 0) = 0
                    AND COALESCE(aggregate.observed_rows, 0) = run.total_rows
                   THEN 'COMPLETED'
                   ELSE 'PARTIAL'
               END AS evaluator_status
          FROM selected_runs run
          JOIN run_rollup rollup ON rollup.run_id = run.id
          LEFT JOIN catalog ON catalog.run_id = run.id
          LEFT JOIN evaluator_aggregates aggregate
            ON aggregate.run_id = run.id
           AND aggregate.evaluator_code = catalog.evaluator_code
         ORDER BY COALESCE(
                      run.completed_at,
                      run.updated_at,
                      run.created_at
                  ) DESC,
                  run.id DESC,
                  catalog.evaluator_ordinal NULLS LAST,
                  catalog.evaluator_code NULLS LAST
        """;

    private static final String AFFECTED_ROWS_SQL = """
        WITH selected_bindings AS MATERIALIZED (
            SELECT binding.ordinality::integer AS evaluator_ordinal,
                   binding.value ->> 'evaluatorCode' AS evaluator_code
              FROM push_quality_product_runs_v1 run
              CROSS JOIN LATERAL jsonb_array_elements(COALESCE(
                   run.input_snapshot_json #> ARRAY[
                       'profileRuntime',
                       'evaluatorPublication',
                       'bindings'
                   ],
                   '[]'::jsonb
              )) WITH ORDINALITY binding(value, ordinality)
             WHERE run.project_id = :projectId
               AND run.id = :runId
               AND binding.value ->> 'evaluatorCode' IN (
                   SELECT jsonb_array_elements_text(
                       CAST(:evaluatorCodes AS jsonb)
                   )
               )
        ),
        scoped_rows AS MATERIALIZED (
            SELECT snapshot.row_id,
                   snapshot.row_number,
                   snapshot.latest_row_evaluation_id,
                   snapshot.system_verdict,
                   snapshot.effective_verdict,
                   snapshot.source_state,
                   snapshot.content_visibility,
                   snapshot.display_metrics_json
              FROM push_quality_product_row_snapshots_v1(
                   :projectId,
                   :runId,
                   NULL
              ) snapshot
        ),
        matrix AS MATERIALIZED (
            SELECT source.row_id,
                   source.row_number,
                   source.latest_row_evaluation_id,
                   source.system_verdict,
                   source.effective_verdict,
                   source.source_state,
                   source.content_visibility,
                   binding.evaluator_ordinal,
                   binding.evaluator_code,
                   evaluator_result.value AS result
              FROM scoped_rows source
              CROSS JOIN selected_bindings binding
              LEFT JOIN LATERAL (
                  SELECT candidate.value
                    FROM (
                        SELECT live.value, 0 AS priority
                          FROM jsonb_array_elements(COALESCE(
                               source.display_metrics_json
                                   -> 'liveEvaluatorResults',
                               '[]'::jsonb
                          )) live(value)
                        UNION ALL
                        SELECT canonical.value, 1 AS priority
                          FROM jsonb_array_elements(COALESCE(
                               source.display_metrics_json
                                   -> 'evaluatorResults',
                               '[]'::jsonb
                          )) canonical(value)
                    ) candidate
                   WHERE candidate.value ->> 'evaluatorCode'
                       = binding.evaluator_code
                   ORDER BY candidate.priority
                   LIMIT 1
              ) evaluator_result ON TRUE
        ),
        normalized AS MATERIALIZED (
            SELECT matrix.*,
                   COALESCE(
                       matrix.result ->> 'executionStatus',
                       matrix.result ->> 'status',
                       'NOT_CALCULATED'
                   ) AS result_status,
                   COALESCE(
                       matrix.result ->> 'applicability',
                       CASE
                           WHEN COALESCE(
                               (matrix.result ->> 'applicable')::boolean,
                               TRUE
                           )
                           THEN 'APPLICABLE'
                           ELSE 'NOT_APPLICABLE'
                       END
                   ) AS applicability,
                   CASE
                       WHEN jsonb_typeof(matrix.result -> 'score') = 'number'
                       THEN (matrix.result ->> 'score')::numeric
                       ELSE NULL
                   END AS result_score
              FROM matrix
        ),
        affected AS MATERIALIZED (
            SELECT *
              FROM normalized
             WHERE applicability <> 'NOT_APPLICABLE'
               AND (
                   result_status <> 'COMPLETED'
                   OR result_score IS NULL
                   OR result_score < :attentionScoreExclusive
               )
        ),
        affected_row_order AS MATERIALIZED (
            SELECT row_id,
                   min(row_number)::integer AS row_number,
                   min(CASE
                       WHEN result_status IN ('FAILED', 'UNAVAILABLE') THEN 0
                       WHEN result_status <> 'COMPLETED' THEN 1
                       ELSE 2
                   END)::integer AS attention_rank,
                   min(result_score) AS worst_score
              FROM affected
             GROUP BY row_id
        ),
        row_count AS (
            SELECT count(*)::bigint AS total_items
              FROM affected_row_order
        ),
        row_page AS MATERIALIZED (
            SELECT ordered.row_id,
                   ordered.row_number
              FROM affected_row_order ordered
             ORDER BY CASE
                          WHEN :sort = 'ATTENTION_FIRST'
                          THEN ordered.attention_rank
                          ELSE 0
                      END,
                      CASE
                          WHEN :sort = 'ATTENTION_FIRST'
                          THEN ordered.worst_score
                          ELSE NULL
                      END ASC NULLS LAST,
                      ordered.row_number,
                      ordered.row_id
             LIMIT :limit OFFSET :offset
        )
        SELECT count.total_items,
               affected.row_id,
               affected.row_number,
               affected.latest_row_evaluation_id,
               affected.system_verdict,
               affected.effective_verdict,
               affected.source_state,
               affected.content_visibility,
               affected.evaluator_ordinal,
               affected.evaluator_code,
               affected.result_status,
               affected.result_score,
               CASE
                   WHEN affected.result_status = 'COMPLETED'
                   THEN left(NULLIF(affected.result ->> 'reason', ''), 500)
                   ELSE NULL
               END AS reason_summary,
               CASE
                   WHEN jsonb_typeof(affected.result -> 'evidence') = 'array'
                   THEN jsonb_array_length(
                       affected.result -> 'evidence'
                   ) > 0
                   ELSE FALSE
               END AS has_evidence
          FROM row_count count
          LEFT JOIN row_page page ON TRUE
          LEFT JOIN affected ON affected.row_id = page.row_id
         ORDER BY page.row_number NULLS LAST,
                  page.row_id NULLS LAST,
                  affected.evaluator_ordinal NULLS LAST,
                  affected.evaluator_code NULLS LAST
        """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;

    public PostgresPushQualityInvestigationRepository(
        DatabaseClient database,
        ObjectMapper objectMapper
    ) {
        this.database = database;
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<InvestigationFacts> investigate(
        UUID projectId,
        Instant from,
        Instant to,
        Set<String> runTypes,
        int limit
    ) {
        return database.sql(MAIN_SQL)
            .bind("projectId", projectId)
            .bind("from", timestamp(from))
            .bind("to", timestamp(to))
            .bind("runTypes", json(runTypes.stream().sorted().toList()))
            .bind("limit", limit)
            .map((row, metadata) -> mainRow(row))
            .all()
            .collectList()
            .map(rows -> investigation(rows, to));
    }

    @Override
    public Mono<AffectedRowsFacts> findAffectedRows(
        UUID projectId,
        UUID runId,
        List<String> evaluatorCodes,
        BigDecimal attentionScoreExclusive,
        AffectedRowsSort sort,
        int page,
        int size
    ) {
        return database.sql(AFFECTED_ROWS_SQL)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .bind("evaluatorCodes", json(evaluatorCodes))
            .bind("attentionScoreExclusive", attentionScoreExclusive)
            .bind("sort", sort.name())
            .bind("limit", size)
            .bind("offset", Math.multiplyExact(page, size))
            .map((row, metadata) -> affectedRow(row))
            .all()
            .collectList()
            .map(this::affectedRows);
    }

    private InvestigationFacts investigation(
        List<MainRow> rows,
        Instant emptyWatermark
    ) {
        Map<UUID, RunBuilder> grouped = new LinkedHashMap<>();
        for (MainRow row : rows) {
            RunBuilder builder = grouped.computeIfAbsent(
                row.runId(),
                ignored -> new RunBuilder(row)
            );
            if (row.evaluator() != null) {
                builder.evaluators().add(row.evaluator());
            }
        }
        List<RunFacts> runs = grouped.values().stream()
            .map(RunBuilder::build)
            .toList();
        Instant watermark = runs.stream()
            .map(RunFacts::dataWatermark)
            .max(Instant::compareTo)
            .orElse(emptyWatermark);
        return new InvestigationFacts(watermark, runs);
    }

    private AffectedRowsFacts affectedRows(List<AffectedFlatRow> rows) {
        if (rows.isEmpty()) {
            return new AffectedRowsFacts(0, List.of());
        }
        long totalItems = rows.getFirst().totalItems();
        Map<UUID, AffectedRowBuilder> grouped = new LinkedHashMap<>();
        rows.stream()
            .filter(row -> row.rowId() != null)
            .forEach(row -> grouped.computeIfAbsent(
                    row.rowId(),
                    ignored -> new AffectedRowBuilder(row)
                )
                .results()
                .add(row.result()));
        return new AffectedRowsFacts(
            totalItems,
            grouped.values().stream().map(AffectedRowBuilder::build).toList()
        );
    }

    private MainRow mainRow(Row row) {
        String evaluatorCode = row.get("evaluator_code", String.class);
        EvaluatorFacts evaluator = evaluatorCode == null
            ? null
            : new EvaluatorFacts(
                requiredInt(row, "evaluator_ordinal"),
                evaluatorCode,
                row.get("evaluator_name", String.class),
                row.get("evaluator_description", String.class),
                row.get("family_code", String.class),
                row.get("score_group_id", String.class),
                row.get("evaluator_version_id", UUID.class),
                nullableInteger(row.get("evaluator_version")),
                requiredInt(row, "total_rows"),
                requiredInt(row, "observed_rows"),
                requiredInt(row, "scored_rows"),
                requiredInt(row, "not_applicable_rows"),
                requiredInt(row, "failed_rows"),
                requiredInt(row, "missing_rows"),
                requiredInt(row, "affected_rows"),
                decimal(row.get("coverage_percent")),
                decimal(row.get("average_score")),
                row.get("evaluator_status", String.class)
            );
        return new MainRow(
            row.get("run_id", UUID.class),
            row.get("source_filename", String.class),
            row.get("source_state", String.class),
            row.get("run_type", String.class),
            row.get("status", String.class),
            requiredInt(row, "total_rows"),
            requiredInt(row, "processed_rows"),
            decimal(row.get("total_score")),
            row.get("system_batch_verdict", String.class),
            row.get("effective_batch_verdict", String.class),
            row.get("config_fingerprint", String.class),
            row.get("population_fingerprint", String.class),
            row.get("profile_id", UUID.class),
            nullableInteger(row.get("profile_version")),
            requiredInstant(row, "created_at"),
            requiredInstant(row, "updated_at"),
            nullableInstant(row.get("completed_at")),
            requiredInstant(row, "data_watermark"),
            evaluator
        );
    }

    private AffectedFlatRow affectedRow(Row row) {
        UUID rowId = row.get("row_id", UUID.class);
        return new AffectedFlatRow(
            requiredLong(row, "total_items"),
            rowId,
            rowId == null ? null : requiredInt(row, "row_number"),
            row.get("latest_row_evaluation_id", UUID.class),
            row.get("system_verdict", String.class),
            row.get("effective_verdict", String.class),
            row.get("source_state", String.class),
            row.get("content_visibility", String.class),
            rowId == null ? null : new AffectedResultFacts(
                row.get("evaluator_code", String.class),
                row.get("result_status", String.class),
                decimal(row.get("result_score")),
                row.get("reason_summary", String.class),
                Boolean.TRUE.equals(row.get("has_evidence", Boolean.class))
            )
        );
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException(
                "Investigation query values are invalid",
                exception
            );
        }
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(java.time.ZoneOffset.UTC);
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
            "Required investigation number is missing: " + column
        );
    }

    private static Integer nullableInteger(Object value) {
        return value instanceof Number number ? number.intValue() : null;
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
        throw new IllegalStateException("Investigation decimal is invalid");
    }

    private static Instant requiredInstant(Row row, String column) {
        Instant value = nullableInstant(row.get(column));
        if (value == null) {
            throw new IllegalStateException(
                "Required investigation timestamp is missing: " + column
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
            "Unsupported investigation timestamp: " + value.getClass()
        );
    }

    private record MainRow(
        UUID runId,
        String sourceFilename,
        String sourceState,
        String runType,
        String status,
        int totalRows,
        int processedRows,
        BigDecimal totalScore,
        String systemBatchVerdict,
        String effectiveBatchVerdict,
        String configFingerprint,
        String populationFingerprint,
        UUID profileId,
        Integer profileVersion,
        Instant createdAt,
        Instant updatedAt,
        Instant completedAt,
        Instant dataWatermark,
        EvaluatorFacts evaluator
    ) {
    }

    private record RunBuilder(MainRow first, List<EvaluatorFacts> evaluators) {

        private RunBuilder(MainRow first) {
            this(first, new ArrayList<>());
        }

        private RunFacts build() {
            return new RunFacts(
                first.runId(),
                first.sourceFilename(),
                first.sourceState(),
                first.runType(),
                first.status(),
                first.totalRows(),
                first.processedRows(),
                first.totalScore(),
                first.systemBatchVerdict(),
                first.effectiveBatchVerdict(),
                first.configFingerprint(),
                first.populationFingerprint(),
                first.profileId(),
                first.profileVersion(),
                first.createdAt(),
                first.updatedAt(),
                first.completedAt(),
                first.dataWatermark(),
                evaluators
            );
        }
    }

    private record AffectedFlatRow(
        long totalItems,
        UUID rowId,
        Integer rowNumber,
        UUID rowEvaluationId,
        String systemVerdict,
        String effectiveVerdict,
        String sourceState,
        String contentVisibility,
        AffectedResultFacts result
    ) {
    }

    private record AffectedRowBuilder(
        AffectedFlatRow first,
        List<AffectedResultFacts> results
    ) {

        private AffectedRowBuilder(AffectedFlatRow first) {
            this(first, new ArrayList<>());
        }

        private AffectedRowFacts build() {
            return new AffectedRowFacts(
                first.rowId(),
                first.rowNumber(),
                first.rowEvaluationId(),
                first.systemVerdict(),
                first.effectiveVerdict(),
                first.sourceState(),
                first.contentVisibility(),
                results
            );
        }
    }
}
