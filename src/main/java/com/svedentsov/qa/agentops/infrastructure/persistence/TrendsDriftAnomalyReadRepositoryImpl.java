package com.svedentsov.qa.agentops.infrastructure.persistence;

import com.svedentsov.qa.agentops.domain.metrics.repository.TrendsDriftAnomalyReadRepository;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.time.OffsetDateTime;
import java.util.UUID;

@Repository
public class TrendsDriftAnomalyReadRepositoryImpl implements TrendsDriftAnomalyReadRepository {

    private final DatabaseClient databaseClient;

    public TrendsDriftAnomalyReadRepositoryImpl(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    @Override
    public Flux<DriftAnomalyRow> findRelevantAnomalies(
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            String[] metricCodes,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    ) {
        String sql = """
                WITH signal_events AS (
                    SELECT
                        sae.id::text AS anomaly_id,
                        'signal_anomaly' AS source_type,
                        sae.signal_code,
                        sae.metric_code,
                        sae.agent_name,
                        sae.observed_value,
                        sae.baseline_value,
                        sae.z_score,
                        sae.drift_score,
                        sae.severity,
                        sae.status,
                        sae.first_detected_at,
                        sae.last_detected_at,
                        sae.resolved_at,
                        sae.related_run_ids::text AS related_run_ids_json,
                        '[]'::text AS channels_json,
                        sae.detection_model,
                        sae.confidence_delta_pct
                    FROM agentops_signal_anomaly_events sae
                    WHERE (:projectId IS NULL OR sae.project_id = :projectId)
                      AND (:modelVersionId IS NULL OR sae.model_version_id = :modelVersionId)
                      AND (:agentName IS NULL OR LOWER(COALESCE(sae.agent_name, '')) = LOWER(:agentName)
                           OR jsonb_exists(sae.affected_agent_names, :agentName))
                      AND (:periodStart IS NULL OR sae.last_detected_at >= :periodStart)
                      AND (:periodEnd IS NULL OR sae.first_detected_at <= :periodEnd)
                      AND (
                            sae.metric_code = ANY(:metricCodes)
                            OR jsonb_exists_any(sae.affected_metric_codes, :metricCodes)
                            OR sae.signal_code = ANY(:metricCodes)
                      )
                ),
                alert_events AS (
                    SELECT
                        aa.id::text AS anomaly_id,
                        'agent_alert' AS source_type,
                        NULL::varchar AS signal_code,
                        aa.metric_name AS metric_code,
                        aa.agent_name,
                        aa.metric_value::numeric AS observed_value,
                        aa.threshold_value::numeric AS baseline_value,
                        NULL::numeric AS z_score,
                        NULL::numeric AS drift_score,
                        LOWER(aa.severity) AS severity,
                        LOWER(aa.status) AS status,
                        aa.triggered_at AS first_detected_at,
                        COALESCE(aa.updated_at, aa.triggered_at) AS last_detected_at,
                        aa.resolved_at,
                        '[]'::text AS related_run_ids_json,
                        COALESCE((
                            SELECT jsonb_agg(DISTINCT LOWER(an.channel))::text
                            FROM alert_notifications an
                            WHERE an.alert_id = aa.id
                        ), '[]'::text) AS channels_json,
                        NULL::varchar AS detection_model,
                        NULL::numeric AS confidence_delta_pct
                    FROM agent_alerts aa
                    WHERE (:agentName IS NULL OR LOWER(COALESCE(aa.agent_name, '')) = LOWER(:agentName))
                      AND (:periodStart IS NULL OR COALESCE(aa.updated_at, aa.triggered_at) >= :periodStart)
                      AND (:periodEnd IS NULL OR aa.triggered_at <= :periodEnd)
                      AND aa.metric_name = ANY(:metricCodes)
                )
                SELECT *
                FROM (
                    SELECT * FROM signal_events
                    UNION ALL
                    SELECT * FROM alert_events
                ) events
                ORDER BY
                    CASE events.status
                        WHEN 'active' THEN 0
                        WHEN 'watching' THEN 1
                        WHEN 'acknowledged' THEN 2
                        WHEN 'resolved' THEN 3
                        ELSE 4
                    END,
                    CASE events.severity
                        WHEN 'critical' THEN 0
                        WHEN 'high' THEN 1
                        WHEN 'warning' THEN 1
                        WHEN 'medium' THEN 2
                        WHEN 'low' THEN 3
                        ELSE 4
                    END,
                    events.last_detected_at DESC
                LIMIT :limit
                """;

        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("metricCodes", metricCodes == null ? new String[0] : metricCodes)
                .bind("limit", Math.max(limit, 1));
        spec = projectId == null ? spec.bindNull("projectId", UUID.class) : spec.bind("projectId", projectId);
        spec = modelVersionId == null ? spec.bindNull("modelVersionId", UUID.class) : spec.bind("modelVersionId", modelVersionId);
        spec = agentName == null || agentName.isBlank() ? spec.bindNull("agentName", String.class) : spec.bind("agentName", agentName);
        spec = periodStart == null ? spec.bindNull("periodStart", OffsetDateTime.class) : spec.bind("periodStart", periodStart);
        spec = periodEnd == null ? spec.bindNull("periodEnd", OffsetDateTime.class) : spec.bind("periodEnd", periodEnd);

        return spec.map(this::mapRow).all();
    }

    private DriftAnomalyRow mapRow(Row row, RowMetadata metadata) {
        return new DriftAnomalyRow(
                row.get("anomaly_id", String.class),
                row.get("source_type", String.class),
                row.get("signal_code", String.class),
                row.get("metric_code", String.class),
                row.get("agent_name", String.class),
                row.get("observed_value", java.math.BigDecimal.class),
                row.get("baseline_value", java.math.BigDecimal.class),
                row.get("z_score", java.math.BigDecimal.class),
                row.get("drift_score", java.math.BigDecimal.class),
                row.get("severity", String.class),
                row.get("status", String.class),
                row.get("first_detected_at", OffsetDateTime.class),
                row.get("last_detected_at", OffsetDateTime.class),
                row.get("resolved_at", OffsetDateTime.class),
                row.get("related_run_ids_json", String.class),
                row.get("channels_json", String.class),
                row.get("detection_model", String.class),
                row.get("confidence_delta_pct", java.math.BigDecimal.class)
        );
    }
}
