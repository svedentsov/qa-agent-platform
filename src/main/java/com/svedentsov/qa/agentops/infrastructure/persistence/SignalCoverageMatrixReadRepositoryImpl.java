package com.svedentsov.qa.agentops.infrastructure.persistence;

import com.svedentsov.qa.agentops.api.dto.request.SignalCoverageMatrixQuery;
import com.svedentsov.qa.agentops.domain.metrics.repository.SignalCoverageMatrixReadRepository;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

@Repository
public class SignalCoverageMatrixReadRepositoryImpl implements SignalCoverageMatrixReadRepository {

    private final DatabaseClient databaseClient;

    public SignalCoverageMatrixReadRepositoryImpl(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    @Override
    public Flux<RunRow> findRuns(SignalCoverageMatrixQuery query, OffsetDateTime periodStart, OffsetDateTime periodEnd, int limit) {
        String sql = """
                WITH base AS (
                    SELECT
                        aeh.id AS run_id,
                        aeh.project_id,
                        scorecard.id AS scorecard_id,
                        scorecard.model_version_id,
                        aeh.agent_name,
                        COALESCE(
                            NULLIF(aeh.input_payload->>'agentLevel', ''),
                            NULLIF(aeh.input_payload->>'agent_level', ''),
                            NULLIF(aeh.input_payload->>'level', ''),
                            NULLIF(aeh.output_result->>'agentLevel', ''),
                            NULLIF(aeh.output_result->>'agent_level', ''),
                            NULLIF(aeh.output_result#>>'{data,agentLevel}', ''),
                            NULLIF(aeh.output_result#>>'{data,agent_level}', ''),
                            scorecard.agent_level,
                            agent_profile.agent_level
                        ) AS agent_level,
                        COALESCE(
                            NULLIF(aeh.input_payload->>'agentGroup', ''),
                            NULLIF(aeh.input_payload->>'agent_group', ''),
                            NULLIF(aeh.input_payload->>'group', ''),
                            NULLIF(aeh.output_result->>'agentGroup', ''),
                            NULLIF(aeh.output_result->>'agent_group', ''),
                            NULLIF(aeh.output_result#>>'{data,agentGroup}', ''),
                            NULLIF(aeh.output_result#>>'{data,agent_group}', '')
                        ) AS agent_group,
                        COALESCE(
                            NULLIF(aeh.input_payload->>'environment', ''),
                            NULLIF(aeh.input_payload->>'env', ''),
                            NULLIF(aeh.output_result->>'environment', ''),
                            NULLIF(aeh.output_result->>'env', ''),
                            NULLIF(aeh.output_result#>>'{data,environment}', ''),
                            NULLIF(aeh.output_result#>>'{metrics,environment}', ''),
                            'prod'
                        ) AS environment,
                        COALESCE(
                            NULLIF(aeh.input_payload->>'profile', ''),
                            NULLIF(aeh.input_payload->>'profileCode', ''),
                            NULLIF(aeh.input_payload->>'evaluationProfile', ''),
                            NULLIF(aeh.output_result->>'profile', ''),
                            NULLIF(aeh.output_result->>'profileCode', ''),
                            NULLIF(aeh.output_result#>>'{data,profile}', ''),
                            NULLIF(aeh.output_result#>>'{metrics,profile}', ''),
                            'default'
                        ) AS profile,
                        aeh.status,
                        aeh.duration_ms,
                        aeh.started_at,
                        usage_stats.total_cost_usd AS cost_usd,
                        usage_stats.total_tokens,
                        usage_stats.input_tokens,
                        usage_stats.output_tokens,
                        NULL::integer AS retry_count,
                        COALESCE(NULLIF(aeh.output_result->>'verdict', ''), scorecard.verdict) AS verdict,
                        NULL::double precision AS baseline_cost_delta_percent,
                        COALESCE(aeh.input_payload, '{}'::jsonb) AS input_payload,
                        COALESCE(aeh.output_result, '{}'::jsonb) AS output_result
                    FROM agent_execution_history aeh
                    LEFT JOIN LATERAL (
                        SELECT sc.id, sc.model_version_id, sc.agent_level, sc.verdict
                        FROM agentops_scorecards sc
                        WHERE sc.run_id = aeh.id
                        ORDER BY sc.calculated_at DESC
                        LIMIT 1
                    ) scorecard ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT sc.agent_level
                        FROM agentops_scorecards sc
                        WHERE NULLIF(TRIM(aeh.agent_name), '') IS NOT NULL
                          AND NULLIF(TRIM(sc.agent_name), '') IS NOT NULL
                          AND LOWER(TRIM(sc.agent_name)) = LOWER(TRIM(aeh.agent_name))
                          AND NULLIF(TRIM(sc.agent_level), '') IS NOT NULL
                          AND (aeh.project_id IS NULL OR sc.project_id = aeh.project_id OR sc.project_id IS NULL)
                        ORDER BY
                            CASE
                                WHEN sc.project_id = aeh.project_id THEN 0
                                WHEN sc.project_id IS NULL THEN 1
                                ELSE 2
                            END,
                            sc.calculated_at DESC
                        LIMIT 1
                    ) agent_profile ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT
                            SUM(atu.total_cost_usd)::double precision AS total_cost_usd,
                            SUM(atu.total_tokens)::integer AS total_tokens,
                            SUM(atu.prompt_tokens)::integer AS input_tokens,
                            SUM(atu.completion_tokens)::integer AS output_tokens
                        FROM agent_token_usage atu
                        WHERE atu.execution_id = aeh.id::text
                           OR (aeh.execution_id IS NOT NULL AND atu.execution_id = aeh.execution_id::text)
                    ) usage_stats ON TRUE
                    WHERE aeh.started_at >= :periodStart
                      AND aeh.started_at <= :periodEnd
                      AND (:projectId IS NULL OR aeh.project_id = :projectId)
                )
                SELECT *
                FROM base
                WHERE (:modelVersionId IS NULL OR model_version_id = :modelVersionId)
                  AND (:environment IS NULL OR LOWER(environment) = LOWER(:environment))
                  AND (:profile IS NULL OR LOWER(profile) = LOWER(:profile))
                  AND (
                    :agentLevel IS NULL
                    OR UPPER(TRIM(COALESCE(agent_level, ''))) = UPPER(TRIM(:agentLevel))
                    OR (
                        LOWER(TRIM(:agentLevel)) = 'unknown'
                        AND NOT (UPPER(TRIM(COALESCE(agent_level, ''))) ~ '^L[2-6]$')
                    )
                  )
                  AND (:agentName IS NULL OR LOWER(COALESCE(agent_name, '')) LIKE LOWER(CONCAT('%', :agentName, '%')))
                ORDER BY started_at DESC
                LIMIT :limit
                """;

        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("periodStart", periodStart)
                .bind("periodEnd", periodEnd)
                .bind("limit", Math.max(limit, 1));
        spec = bindNullable(spec, "projectId", query == null ? null : query.projectId(), UUID.class);
        spec = bindNullable(spec, "modelVersionId", query == null ? null : query.modelVersionId(), UUID.class);
        spec = bindNullableText(spec, "environment", query == null ? null : query.environment());
        spec = bindNullableText(spec, "profile", query == null ? null : query.profile());
        spec = bindNullableText(spec, "agentLevel", query == null ? null : query.agentLevel());
        spec = bindNullableText(spec, "agentName", query == null ? null : query.agentName());
        return spec.map(this::mapRunRow).all();
    }

    @Override
    public Mono<RunRow> findRun(UUID runId) {
        String sql = """
                WITH base AS (
                    SELECT
                        aeh.id AS run_id,
                        aeh.project_id,
                        scorecard.id AS scorecard_id,
                        scorecard.model_version_id,
                        aeh.agent_name,
                        COALESCE(
                            NULLIF(aeh.input_payload->>'agentLevel', ''),
                            NULLIF(aeh.input_payload->>'agent_level', ''),
                            NULLIF(aeh.input_payload->>'level', ''),
                            NULLIF(aeh.output_result->>'agentLevel', ''),
                            NULLIF(aeh.output_result->>'agent_level', ''),
                            scorecard.agent_level,
                            agent_profile.agent_level
                        ) AS agent_level,
                        COALESCE(
                            NULLIF(aeh.input_payload->>'agentGroup', ''),
                            NULLIF(aeh.input_payload->>'agent_group', ''),
                            NULLIF(aeh.output_result->>'agentGroup', ''),
                            NULLIF(aeh.output_result->>'agent_group', '')
                        ) AS agent_group,
                        COALESCE(NULLIF(aeh.input_payload->>'environment', ''), NULLIF(aeh.output_result->>'environment', ''), 'prod') AS environment,
                        COALESCE(NULLIF(aeh.input_payload->>'profile', ''), NULLIF(aeh.output_result->>'profile', ''), 'default') AS profile,
                        aeh.status,
                        aeh.duration_ms,
                        aeh.started_at,
                        usage_stats.total_cost_usd AS cost_usd,
                        usage_stats.total_tokens,
                        usage_stats.input_tokens,
                        usage_stats.output_tokens,
                        NULL::integer AS retry_count,
                        COALESCE(NULLIF(aeh.output_result->>'verdict', ''), scorecard.verdict) AS verdict,
                        NULL::double precision AS baseline_cost_delta_percent,
                        COALESCE(aeh.input_payload, '{}'::jsonb) AS input_payload,
                        COALESCE(aeh.output_result, '{}'::jsonb) AS output_result
                    FROM agent_execution_history aeh
                    LEFT JOIN LATERAL (
                        SELECT sc.id, sc.model_version_id, sc.agent_level, sc.verdict
                        FROM agentops_scorecards sc
                        WHERE sc.run_id = aeh.id
                        ORDER BY sc.calculated_at DESC
                        LIMIT 1
                    ) scorecard ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT sc.agent_level
                        FROM agentops_scorecards sc
                        WHERE NULLIF(TRIM(aeh.agent_name), '') IS NOT NULL
                          AND NULLIF(TRIM(sc.agent_name), '') IS NOT NULL
                          AND LOWER(TRIM(sc.agent_name)) = LOWER(TRIM(aeh.agent_name))
                          AND NULLIF(TRIM(sc.agent_level), '') IS NOT NULL
                          AND (aeh.project_id IS NULL OR sc.project_id = aeh.project_id OR sc.project_id IS NULL)
                        ORDER BY
                            CASE
                                WHEN sc.project_id = aeh.project_id THEN 0
                                WHEN sc.project_id IS NULL THEN 1
                                ELSE 2
                            END,
                            sc.calculated_at DESC
                        LIMIT 1
                    ) agent_profile ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT
                            SUM(atu.total_cost_usd)::double precision AS total_cost_usd,
                            SUM(atu.total_tokens)::integer AS total_tokens,
                            SUM(atu.prompt_tokens)::integer AS input_tokens,
                            SUM(atu.completion_tokens)::integer AS output_tokens
                        FROM agent_token_usage atu
                        WHERE atu.execution_id = aeh.id::text
                           OR (aeh.execution_id IS NOT NULL AND atu.execution_id = aeh.execution_id::text)
                    ) usage_stats ON TRUE
                    WHERE aeh.id = :runId
                    LIMIT 1
                )
                SELECT * FROM base
                """;

        return databaseClient.sql(sql)
                .bind("runId", runId)
                .map(this::mapRunRow)
                .one();
    }

    @Override
    public Flux<RuntimeSignalRow> findRuntimeSignals(UUID[] runIds) {
        if (runIds == null || runIds.length == 0) {
            return Flux.empty();
        }
        String sql = """
                SELECT DISTINCT ON (run_id, signal_code)
                    run_id,
                    signal_code,
                    signal_type,
                    observed_at,
                    quality_status,
                    used_metric_codes
                FROM agentops_run_signal_values
                WHERE run_id = ANY(:runIds)
                ORDER BY run_id, signal_code, observed_at DESC NULLS LAST, created_at DESC
                """;
        return databaseClient.sql(sql)
                .bind("runIds", runIds)
                .map(this::mapRuntimeSignalRow)
                .all();
    }

    @Override
    public Flux<CatalogSignalRow> findCatalogSignals() {
        String sql = """
                SELECT
                    raw.code AS signal_code,
                    raw.display_name,
                    raw.category,
                    source.code AS source_code,
                    source.name AS source_name,
                    raw.quality_status,
                    raw.freshness_seconds,
                    raw.last_seen_at,
                    metric.id AS metric_id,
                    metric.code AS metric_code,
                    metric.name AS metric_name,
                    metric.profiles AS metric_profiles
                FROM agentops_raw_signals raw
                LEFT JOIN agentops_signal_sources source ON source.id = raw.source_id
                LEFT JOIN agentops_raw_signal_metric_links link ON link.signal_id = raw.id
                LEFT JOIN agentops_metric_definitions metric ON metric.id = link.metric_id
                WHERE COALESCE(raw.status, 'active') <> 'deprecated'
                ORDER BY raw.code ASC, metric.code ASC NULLS LAST
                """;
        return databaseClient.sql(sql)
                .map(this::mapCatalogSignalRow)
                .all();
    }

    private RunRow mapRunRow(Row row, RowMetadata metadata) {
        return new RunRow(
                row.get("run_id", UUID.class),
                row.get("project_id", UUID.class),
                row.get("scorecard_id", UUID.class),
                row.get("model_version_id", UUID.class),
                row.get("agent_name", String.class),
                row.get("agent_level", String.class),
                row.get("agent_group", String.class),
                row.get("environment", String.class),
                row.get("profile", String.class),
                row.get("status", String.class),
                row.get("duration_ms", Long.class),
                row.get("started_at", OffsetDateTime.class),
                row.get("cost_usd", Double.class),
                row.get("total_tokens", Integer.class),
                row.get("input_tokens", Integer.class),
                row.get("output_tokens", Integer.class),
                row.get("retry_count", Integer.class),
                row.get("verdict", String.class),
                row.get("baseline_cost_delta_percent", Double.class),
                row.get("input_payload", io.r2dbc.postgresql.codec.Json.class),
                row.get("output_result", io.r2dbc.postgresql.codec.Json.class)
        );
    }

    private RuntimeSignalRow mapRuntimeSignalRow(Row row, RowMetadata metadata) {
        return new RuntimeSignalRow(
                row.get("run_id", UUID.class),
                row.get("signal_code", String.class),
                row.get("signal_type", String.class),
                row.get("observed_at", OffsetDateTime.class),
                row.get("quality_status", String.class),
                row.get("used_metric_codes", io.r2dbc.postgresql.codec.Json.class)
        );
    }

    private CatalogSignalRow mapCatalogSignalRow(Row row, RowMetadata metadata) {
        return new CatalogSignalRow(
                row.get("signal_code", String.class),
                row.get("display_name", String.class),
                row.get("category", String.class),
                row.get("source_code", String.class),
                row.get("source_name", String.class),
                row.get("quality_status", String.class),
                row.get("freshness_seconds", Long.class),
                row.get("last_seen_at", OffsetDateTime.class),
                row.get("metric_id", UUID.class),
                row.get("metric_code", String.class),
                row.get("metric_name", String.class),
                row.get("metric_profiles", io.r2dbc.postgresql.codec.Json.class)
        );
    }

    private <T> DatabaseClient.GenericExecuteSpec bindNullable(DatabaseClient.GenericExecuteSpec spec, String name, T value, Class<T> type) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }

    private DatabaseClient.GenericExecuteSpec bindNullableText(DatabaseClient.GenericExecuteSpec spec, String name, String value) {
        return value == null || value.isBlank() ? spec.bindNull(name, String.class) : spec.bind(name, value.trim());
    }
}
