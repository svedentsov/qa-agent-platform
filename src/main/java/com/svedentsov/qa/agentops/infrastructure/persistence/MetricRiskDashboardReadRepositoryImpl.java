package com.svedentsov.qa.agentops.infrastructure.persistence;

import com.svedentsov.qa.agentops.domain.metrics.repository.MetricRiskDashboardReadRepository;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Repository
public class MetricRiskDashboardReadRepositoryImpl implements MetricRiskDashboardReadRepository {

    private final DatabaseClient databaseClient;

    public MetricRiskDashboardReadRepositoryImpl(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    @Override
    public Flux<MetricResultRow> findMetricResults(
            String metricCode,
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            String agentLevel,
            String scenarioPackageCode,
            String environment,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    ) {
        String sql = """
                SELECT
                    mr.id AS metric_result_id,
                    mr.scorecard_id,
                    COALESCE(mr.model_version_id, sc.model_version_id) AS model_version_id,
                    COALESCE(mr.project_id, sc.project_id) AS project_id,
                    sc.run_id,
                    COALESCE(sc.agent_name, mr.agent_name) AS agent_name,
                    COALESCE(
                        sc.agent_level,
                        er.agent_level,
                        NULLIF(aeh.input_payload->>'agentLevel', ''),
                        NULLIF(aeh.input_payload->>'agent_level', ''),
                        NULLIF(aeh.output_result->>'agentLevel', ''),
                        NULLIF(aeh.output_result->>'agent_level', ''),
                        NULLIF(aeh.output_result#>>'{data,agentLevel}', ''),
                        NULLIF(aeh.output_result#>>'{data,agent_level}', '')
                    ) AS agent_level,
                    mr.metric_code,
                    mr.metric_name,
                    mr.group_code,
                    mr.group_name,
                    mr.raw_value,
                    mr.normalized_score,
                    mr.weight_percent,
                    mr.contribution,
                    mr.status,
                    mr.hard_gate,
                    mr.collector_type,
                    mr.source_confidence,
                    mr.missing_data_reason,
                    mr.provenance,
                    mr.period_start,
                    mr.period_end,
                    mr.calculated_at,
                    COALESCE(er.started_at, aeh.started_at, mr.calculated_at) AS run_started_at,
                    COALESCE(sc.verdict, er.verdict, NULLIF(aeh.output_result->>'verdict', '')) AS verdict,
                    COALESCE(
                        er.environment,
                        NULLIF(aeh.input_payload->>'environment', ''),
                        NULLIF(aeh.input_payload->>'env', ''),
                        NULLIF(aeh.output_result->>'environment', ''),
                        NULLIF(aeh.output_result->>'env', ''),
                        NULLIF(aeh.output_result#>>'{data,environment}', ''),
                        NULLIF(aeh.output_result#>>'{data,env}', '')
                    ) AS environment,
                    pkg.code AS scenario_package_code,
                    pkg.name AS scenario_package_name,
                    COALESCE(
                        scenario.scenario_name,
                        NULLIF(aeh.input_payload->>'scenarioName', ''),
                        NULLIF(aeh.input_payload->>'scenario_name', ''),
                        NULLIF(aeh.input_payload->>'scenario', ''),
                        NULLIF(aeh.output_result->>'scenarioName', ''),
                        NULLIF(aeh.output_result->>'scenario_name', ''),
                        NULLIF(aeh.output_result->>'scenario', ''),
                        NULLIF(aeh.output_result#>>'{data,scenarioName}', ''),
                        NULLIF(aeh.output_result#>>'{data,scenario_name}', ''),
                        NULLIF(aeh.output_result#>>'{data,scenario}', '')
                    ) AS scenario_name,
                    aeh.input_payload,
                    aeh.output_result
                FROM agentops_metric_results mr
                LEFT JOIN agentops_scorecards sc ON sc.id = mr.scorecard_id
                LEFT JOIN agentops_evaluation_runs er ON er.id = sc.run_id
                LEFT JOIN agentops_scenario_packages pkg ON pkg.id = er.package_id
                LEFT JOIN LATERAL (
                    SELECT ps.name AS scenario_name
                    FROM agentops_evaluation_run_scenarios ers
                    JOIN agentops_package_scenarios ps ON ps.id = ers.scenario_id
                    WHERE ers.run_id = er.id
                    ORDER BY ers.updated_at DESC NULLS LAST, ers.created_at DESC NULLS LAST
                    LIMIT 1
                ) scenario ON TRUE
                LEFT JOIN agent_execution_history aeh ON aeh.id = sc.run_id
                WHERE mr.metric_code = :metricCode
                  AND (:projectId IS NULL OR COALESCE(mr.project_id, sc.project_id) = :projectId)
                  AND (:modelVersionId IS NULL OR COALESCE(mr.model_version_id, sc.model_version_id) = :modelVersionId)
                  AND (:agentName IS NULL OR LOWER(COALESCE(sc.agent_name, mr.agent_name, '')) LIKE LOWER(CONCAT('%', :agentName, '%')))
                  AND (:agentLevel IS NULL OR LOWER(COALESCE(sc.agent_level, er.agent_level, '')) = LOWER(:agentLevel))
                  AND (:scenarioPackageCode IS NULL OR LOWER(COALESCE(pkg.code, '')) = LOWER(:scenarioPackageCode))
                  AND (:environment IS NULL OR LOWER(COALESCE(
                        er.environment,
                        NULLIF(aeh.input_payload->>'environment', ''),
                        NULLIF(aeh.input_payload->>'env', ''),
                        NULLIF(aeh.output_result->>'environment', ''),
                        NULLIF(aeh.output_result->>'env', ''),
                        ''
                  )) = LOWER(:environment))
                  AND (:periodStart IS NULL OR COALESCE(mr.period_end, mr.calculated_at) >= :periodStart)
                  AND (:periodEnd IS NULL OR COALESCE(mr.period_start, mr.calculated_at) <= :periodEnd)
                  AND mr.raw_value IS NOT NULL
                ORDER BY mr.calculated_at DESC NULLS LAST
                LIMIT :limit
                """;

        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("metricCode", metricCode)
                .bind("limit", Math.max(limit, 1));
        spec = bindNullable(spec, "projectId", projectId, UUID.class);
        spec = bindNullable(spec, "modelVersionId", modelVersionId, UUID.class);
        spec = bindNullable(spec, "agentName", blankToNull(agentName), String.class);
        spec = bindNullable(spec, "agentLevel", blankToNull(agentLevel), String.class);
        spec = bindNullable(spec, "scenarioPackageCode", blankToNull(scenarioPackageCode), String.class);
        spec = bindNullable(spec, "environment", blankToNull(environment), String.class);
        spec = bindNullable(spec, "periodStart", periodStart, OffsetDateTime.class);
        spec = bindNullable(spec, "periodEnd", periodEnd, OffsetDateTime.class);

        return spec.map((row, metadata) -> mapMetricResult(row)).all();
    }

    @Override
    public Flux<SourceSignalRow> findSourceSignals(String metricCode) {
        String sql = """
                SELECT
                    signals.id AS signal_id,
                    signals.code,
                    signals.display_name,
                    signals.signal_type,
                    sources.code AS source_code,
                    sources.name AS source_name,
                    sources.source_type,
                    signals.owner,
                    links.role,
                    links.confidence,
                    signals.quality_status,
                    signals.freshness_seconds,
                    signals.missing_rate,
                    signals.last_seen_at
                FROM agentops_raw_signal_metric_links links
                JOIN agentops_raw_signals signals ON signals.id = links.signal_id
                JOIN agentops_metric_definitions metrics ON metrics.id = links.metric_id
                LEFT JOIN agentops_signal_sources sources ON sources.id = signals.source_id
                WHERE metrics.code = :metricCode
                ORDER BY
                    CASE LOWER(COALESCE(links.role, 'supporting'))
                        WHEN 'primary' THEN 0
                        WHEN 'supporting' THEN 1
                        ELSE 2
                    END,
                    signals.code
                """;
        return databaseClient.sql(sql)
                .bind("metricCode", metricCode)
                .map((row, metadata) -> mapSourceSignal(row))
                .all();
    }

    private MetricResultRow mapMetricResult(Row row) {
        return new MetricResultRow(
                row.get("metric_result_id", UUID.class),
                row.get("scorecard_id", UUID.class),
                row.get("model_version_id", UUID.class),
                row.get("project_id", UUID.class),
                row.get("run_id", UUID.class),
                row.get("agent_name", String.class),
                row.get("agent_level", String.class),
                row.get("metric_code", String.class),
                row.get("metric_name", String.class),
                row.get("group_code", String.class),
                row.get("group_name", String.class),
                row.get("raw_value", BigDecimal.class),
                row.get("normalized_score", BigDecimal.class),
                row.get("weight_percent", BigDecimal.class),
                row.get("contribution", BigDecimal.class),
                row.get("status", String.class),
                Boolean.TRUE.equals(row.get("hard_gate", Boolean.class)),
                row.get("collector_type", String.class),
                row.get("source_confidence", BigDecimal.class),
                row.get("missing_data_reason", String.class),
                row.get("provenance", Json.class),
                row.get("period_start", OffsetDateTime.class),
                row.get("period_end", OffsetDateTime.class),
                row.get("calculated_at", OffsetDateTime.class),
                row.get("run_started_at", OffsetDateTime.class),
                row.get("verdict", String.class),
                row.get("environment", String.class),
                row.get("scenario_package_code", String.class),
                row.get("scenario_package_name", String.class),
                row.get("scenario_name", String.class),
                row.get("input_payload", Json.class),
                row.get("output_result", Json.class)
        );
    }

    private SourceSignalRow mapSourceSignal(Row row) {
        return new SourceSignalRow(
                row.get("signal_id", UUID.class),
                row.get("code", String.class),
                row.get("display_name", String.class),
                row.get("signal_type", String.class),
                row.get("source_code", String.class),
                row.get("source_name", String.class),
                row.get("source_type", String.class),
                row.get("owner", String.class),
                row.get("role", String.class),
                row.get("confidence", BigDecimal.class),
                row.get("quality_status", String.class),
                row.get("freshness_seconds", Long.class),
                row.get("missing_rate", BigDecimal.class),
                row.get("last_seen_at", OffsetDateTime.class)
        );
    }

    private <T> DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            T value,
            Class<T> type
    ) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
