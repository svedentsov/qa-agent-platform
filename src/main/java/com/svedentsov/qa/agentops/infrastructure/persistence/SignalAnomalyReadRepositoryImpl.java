package com.svedentsov.qa.agentops.infrastructure.persistence;

import com.svedentsov.qa.agentops.domain.metrics.repository.SignalAnomalyReadRepository;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Repository
public class SignalAnomalyReadRepositoryImpl implements SignalAnomalyReadRepository {

    private final DatabaseClient databaseClient;

    public SignalAnomalyReadRepositoryImpl(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    @Override
    public Flux<SignalValueRow> findSignalValues(
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            String agentLevel,
            String environment,
            String signalCode,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    ) {
        String sql = """
                SELECT
                    rsv.id AS signal_value_id,
                    rsv.run_id,
                    rsv.scorecard_id,
                    COALESCE(sc.project_id, er.project_id) AS project_id,
                    COALESCE(sc.model_version_id, er.model_version_id) AS model_version_id,
                    COALESCE(sc.agent_name, er.agent_name, aeh.agent_name) AS agent_name,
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
                    COALESCE(
                        er.environment,
                        NULLIF(aeh.input_payload->>'environment', ''),
                        NULLIF(aeh.input_payload->>'env', ''),
                        NULLIF(aeh.output_result->>'environment', ''),
                        NULLIF(aeh.output_result->>'env', ''),
                        NULLIF(aeh.output_result#>>'{data,environment}', ''),
                        NULLIF(aeh.output_result#>>'{data,env}', '')
                    ) AS environment,
                    rsv.signal_code,
                    COALESCE(rs.display_name, rsv.signal_code) AS signal_display_name,
                    COALESCE(rsv.signal_type, rs.signal_type) AS signal_type,
                    rsv.numeric_value,
                    COALESCE(rsv.unit, rs.unit) AS unit,
                    rsv.source,
                    COALESCE(rsv.quality_status, rs.quality_status, 'unknown') AS quality_status,
                    rsv.used_metric_codes,
                    COALESCE(metric_links.metric_codes, '[]'::jsonb) AS catalog_metric_codes,
                    rsv.observed_at,
                    COALESCE(er.started_at, aeh.started_at, rsv.observed_at, sc.calculated_at) AS run_started_at,
                    COALESCE(er.total_score, sc.total_score) AS run_score,
                    COALESCE(er.verdict, sc.verdict, NULLIF(aeh.output_result->>'verdict', '')) AS verdict
                FROM agentops_run_signal_values rsv
                LEFT JOIN agentops_scorecards sc ON sc.id = rsv.scorecard_id
                LEFT JOIN agentops_evaluation_runs er ON er.id = COALESCE(sc.run_id, rsv.run_id)
                LEFT JOIN agent_execution_history aeh ON aeh.id = COALESCE(sc.run_id, rsv.run_id)
                LEFT JOIN agentops_raw_signals rs ON LOWER(rs.code) = LOWER(rsv.signal_code)
                LEFT JOIN LATERAL (
                    SELECT jsonb_agg(DISTINCT metrics.code) AS metric_codes
                    FROM agentops_raw_signal_metric_links links
                    JOIN agentops_metric_definitions metrics ON metrics.id = links.metric_id
                    WHERE links.signal_id = rs.id
                ) metric_links ON TRUE
                WHERE rsv.numeric_value IS NOT NULL
                  AND (:projectId IS NULL OR COALESCE(sc.project_id, er.project_id) = :projectId)
                  AND (:modelVersionId IS NULL OR COALESCE(sc.model_version_id, er.model_version_id) = :modelVersionId)
                  AND (:agentName IS NULL OR LOWER(COALESCE(sc.agent_name, er.agent_name, aeh.agent_name, '')) LIKE LOWER(CONCAT('%', :agentName, '%')))
                  AND (:agentLevel IS NULL OR LOWER(COALESCE(sc.agent_level, er.agent_level, '')) = LOWER(:agentLevel))
                  AND (:environment IS NULL OR LOWER(COALESCE(
                        er.environment,
                        NULLIF(aeh.input_payload->>'environment', ''),
                        NULLIF(aeh.input_payload->>'env', ''),
                        NULLIF(aeh.output_result->>'environment', ''),
                        NULLIF(aeh.output_result->>'env', ''),
                        ''
                  )) = LOWER(:environment))
                  AND (:signalCode IS NULL OR LOWER(rsv.signal_code) = LOWER(:signalCode))
                  AND (:periodStart IS NULL OR COALESCE(rsv.observed_at, er.started_at, aeh.started_at, sc.calculated_at) >= :periodStart)
                  AND (:periodEnd IS NULL OR COALESCE(rsv.observed_at, er.started_at, aeh.started_at, sc.calculated_at) <= :periodEnd)
                ORDER BY COALESCE(rsv.observed_at, er.started_at, aeh.started_at, sc.calculated_at) ASC
                LIMIT :limit
                """;

        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("limit", Math.max(limit, 1));
        spec = bindNullable(spec, "projectId", projectId, UUID.class);
        spec = bindNullable(spec, "modelVersionId", modelVersionId, UUID.class);
        spec = bindNullable(spec, "agentName", blankToNull(agentName), String.class);
        spec = bindNullable(spec, "agentLevel", blankToNull(agentLevel), String.class);
        spec = bindNullable(spec, "environment", blankToNull(environment), String.class);
        spec = bindNullable(spec, "signalCode", blankToNull(signalCode), String.class);
        spec = bindNullable(spec, "periodStart", periodStart, OffsetDateTime.class);
        spec = bindNullable(spec, "periodEnd", periodEnd, OffsetDateTime.class);
        return spec.map((row, metadata) -> mapSignalValue(row)).all();
    }

    private SignalValueRow mapSignalValue(Row row) {
        return new SignalValueRow(
                row.get("signal_value_id", UUID.class),
                row.get("run_id", UUID.class),
                row.get("scorecard_id", UUID.class),
                row.get("project_id", UUID.class),
                row.get("model_version_id", UUID.class),
                row.get("agent_name", String.class),
                row.get("agent_level", String.class),
                row.get("environment", String.class),
                row.get("signal_code", String.class),
                row.get("signal_display_name", String.class),
                row.get("signal_type", String.class),
                row.get("numeric_value", BigDecimal.class),
                row.get("unit", String.class),
                row.get("source", String.class),
                row.get("quality_status", String.class),
                row.get("used_metric_codes", Json.class),
                row.get("catalog_metric_codes", Json.class),
                row.get("observed_at", OffsetDateTime.class),
                row.get("run_started_at", OffsetDateTime.class),
                row.get("run_score", BigDecimal.class),
                row.get("verdict", String.class)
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
