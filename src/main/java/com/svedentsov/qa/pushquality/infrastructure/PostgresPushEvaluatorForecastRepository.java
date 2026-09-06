package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluatorForecastPort;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.UUID;

@Repository
public class PostgresPushEvaluatorForecastRepository implements PushEvaluatorForecastPort {
    private final DatabaseClient database;
    public PostgresPushEvaluatorForecastRepository(DatabaseClient database) { this.database = database; }

    @Override
    public Mono<Population> population(UUID projectId, Instant from, Instant to, Instant asOf, int limit) {
        // A single statement gives count and sample the same MVCC snapshot. Only original
        // operational rows: dataset/comparison/diagnostic execution bindings are excluded.
        return database.sql("""
            WITH population AS MATERIALIZED (
                SELECT run.id AS run_id, row.id AS row_id, row.origin_row_id, row.content_hash,
                       run.input_snapshot_json ->> 'campaignContext' AS campaign_context,
                       run.effective_source_state = 'AVAILABLE'
                           AND row.source_state = 'AVAILABLE'
                           AND row.content_visibility = 'AVAILABLE' AS available,
                       run.created_at AS run_created_at, row.row_number
                  FROM push_quality_product_runs_v1 run
                  JOIN push_evaluation_rows row ON row.project_id = run.project_id AND row.run_id = run.id
                 WHERE run.project_id = :projectId AND run.run_type = 'INITIAL'
                   AND run.parent_run_id IS NULL
                   AND push_quality_execution_scope_v1(run.project_id, run.id) = 'PRODUCTION'
                   AND run.created_at >= :from AND run.created_at < :to
                   AND run.created_at <= :asOf AND row.created_at <= :asOf
                   AND NOT EXISTS (SELECT 1 FROM push_quality_dataset_test_run_bindings binding
                        WHERE binding.run_id = run.id)
            ), sample AS (
                SELECT * FROM population ORDER BY run_created_at, run_id, row_number, row_id LIMIT :limit
            )
            SELECT totals.total, sample.* FROM (SELECT count(*) AS total FROM population) totals
            LEFT JOIN sample ON TRUE ORDER BY sample.run_created_at, sample.run_id, sample.row_number, sample.row_id
            """).bind("projectId", projectId).bind("from", at(from)).bind("to", at(to))
            .bind("asOf", at(asOf)).bind("limit", limit)
            .map((row, metadata) -> {
                UUID rowId = row.get("row_id", UUID.class);
                Source source = rowId == null ? null : new Source(row.get("run_id", UUID.class), rowId, row.get("origin_row_id", UUID.class),
                    row.get("content_hash", String.class), row.get("campaign_context", String.class),
                    Boolean.TRUE.equals(row.get("available", Boolean.class)));
                return new Counted(row.get("total", Long.class), source);
            }).all().collectList().map(values -> {
                var sources = new ArrayList<Source>();
                values.forEach(value -> { if (value.source() != null) sources.add(value.source()); });
                return new Population(projectId, asOf, values.getFirst().total(), sources);
            });
    }

    @Override
    public Mono<Price> price(String provider, String model, String currency, Instant asOf) {
        return database.sql("""
            SELECT id, provider, model, currency, input_token_rate, output_token_rate, effective_from, effective_until
              FROM push_evaluator_quality_rate_card_versions
             WHERE provider = :provider AND model = :model AND currency = :currency
               AND effective_from <= :asOf AND (effective_until IS NULL OR effective_until > :asOf)
             ORDER BY effective_from DESC, id DESC LIMIT 1
            """).bind("provider", provider).bind("model", model).bind("currency", currency).bind("asOf", at(asOf))
            .map((row, metadata) -> new Price(row.get("id", UUID.class), row.get("provider", String.class),
                row.get("model", String.class), row.get("currency", String.class).trim(),
                row.get("input_token_rate", BigDecimal.class), row.get("output_token_rate", BigDecimal.class),
                row.get("effective_from", OffsetDateTime.class).toInstant(),
                row.get("effective_until", OffsetDateTime.class) == null ? null
                    : row.get("effective_until", OffsetDateTime.class).toInstant())).one();
    }

    private record Counted(long total, Source source) { }
    private static OffsetDateTime at(Instant value) { return value.atOffset(ZoneOffset.UTC); }
}
