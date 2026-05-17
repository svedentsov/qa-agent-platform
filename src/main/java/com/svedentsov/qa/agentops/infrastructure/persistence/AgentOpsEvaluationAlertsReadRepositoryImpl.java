package com.svedentsov.qa.agentops.infrastructure.persistence;

import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsEvaluationAlertsReadRepository;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.time.OffsetDateTime;
import java.util.UUID;

@Repository
public class AgentOpsEvaluationAlertsReadRepositoryImpl implements AgentOpsEvaluationAlertsReadRepository {

    private static final int MAX_LIMIT = 5_000;

    private final DatabaseClient databaseClient;

    public AgentOpsEvaluationAlertsReadRepositoryImpl(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    @Override
    public Flux<AlertDashboardRow> findAlertRows(
            UUID projectId,
            UUID modelVersionId,
            String severity,
            String domain,
            String agentName,
            String environment,
            String scenarioPackageCode,
            String escalationStage,
            String status,
            String responsible,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    ) {
        DatabaseClient.GenericExecuteSpec spec = bindCommonFilters(
                databaseClient.sql(alertRowsSql("""
                          AND (:periodStart IS NULL OR a.triggered_at >= :periodStart)
                          AND (:periodEnd IS NULL OR a.triggered_at <= :periodEnd)
                        ORDER BY a.triggered_at DESC
                        LIMIT :limit
                        """)),
                projectId,
                modelVersionId,
                severity,
                domain,
                agentName,
                environment,
                scenarioPackageCode,
                escalationStage,
                status,
                responsible
        );
        spec = bindNullable(spec, "periodStart", periodStart, OffsetDateTime.class);
        spec = bindNullable(spec, "periodEnd", periodEnd, OffsetDateTime.class);
        spec = spec.bind("limit", normalizeLimit(limit));
        return spec.map((row, metadata) -> mapAlertRow(row)).all();
    }

    @Override
    public Flux<AlertDashboardRow> findRecentAcknowledgements(UUID projectId, UUID modelVersionId, int limit) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(alertRowsSql("""
                  AND a.acknowledged_at IS NOT NULL
                ORDER BY a.acknowledged_at DESC
                LIMIT :limit
                """));
        spec = bindNullable(spec, "projectId", projectId, UUID.class);
        spec = bindNullable(spec, "modelVersionId", modelVersionId, UUID.class);
        spec = bindNullFilterParameters(spec);
        spec = spec.bind("limit", normalizeLimit(limit));
        return spec.map((row, metadata) -> mapAlertRow(row)).all();
    }

    @Override
    public Flux<EscalationStepRow> findEscalationSteps(UUID projectId, UUID modelVersionId) {
        String sql = """
                SELECT
                    chain.id AS chain_id,
                    chain.code AS chain_code,
                    chain.name AS chain_name,
                    step.id AS step_id,
                    COALESCE(step.step_number, 0) AS step_number,
                    step.title,
                    step.target_type,
                    step.target,
                    COALESCE(step.wait_minutes, 0) AS wait_minutes,
                    step.action_type,
                    COALESCE(step.is_terminal, FALSE) AS is_terminal,
                    COALESCE(step.sort_order, 0) AS sort_order
                FROM agentops_escalation_chains chain
                LEFT JOIN agentops_escalation_steps step ON step.chain_id = chain.id
                WHERE chain.is_active = TRUE
                  AND (:projectId IS NULL OR chain.project_id IS NULL OR chain.project_id = :projectId)
                  AND (:modelVersionId IS NULL OR chain.model_version_id IS NULL OR chain.model_version_id = :modelVersionId)
                ORDER BY chain.is_primary DESC, chain.updated_at DESC NULLS LAST, step.sort_order ASC, step.step_number ASC
                LIMIT 12
                """;
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql);
        spec = bindNullable(spec, "projectId", projectId, UUID.class);
        spec = bindNullable(spec, "modelVersionId", modelVersionId, UUID.class);
        return spec.map((row, metadata) -> new EscalationStepRow(
                        row.get("chain_id", UUID.class),
                        row.get("chain_code", String.class),
                        row.get("chain_name", String.class),
                        row.get("step_id", UUID.class),
                        intValue(row.get("step_number", Integer.class)),
                        row.get("title", String.class),
                        row.get("target_type", String.class),
                        row.get("target", String.class),
                        intValue(row.get("wait_minutes", Integer.class)),
                        row.get("action_type", String.class),
                        boolValue(row.get("is_terminal", Boolean.class)),
                        intValue(row.get("sort_order", Integer.class))
                ))
                .all();
    }

    @Override
    public Flux<IncidentRow> findRecentIncidents(UUID projectId, UUID modelVersionId, int limit) {
        String sql = """
                SELECT
                    incident.incident_key,
                    incident.alert_id,
                    LOWER(COALESCE(incident.severity, alert.severity, 'critical')) AS severity,
                    LOWER(COALESCE(incident.status, 'open')) AS status,
                    COALESCE(incident.title, alert.title, alert.metric_name, alert.source_code, 'Инцидент AgentOps') AS title,
                    COALESCE(incident.summary, alert.message, alert.title) AS summary,
                    COALESCE(alert.agent_name, incident.assigned_to) AS agent_name,
                    incident.opened_at
                FROM agentops_incidents incident
                LEFT JOIN agent_alerts alert ON alert.id = incident.alert_id
                WHERE (:projectId IS NULL OR COALESCE(incident.project_id, alert.project_id) = :projectId)
                  AND (:modelVersionId IS NULL OR COALESCE(incident.model_version_id, alert.model_version_id) = :modelVersionId)
                ORDER BY incident.opened_at DESC NULLS LAST, incident.created_at DESC
                LIMIT :limit
                """;
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql);
        spec = bindNullable(spec, "projectId", projectId, UUID.class);
        spec = bindNullable(spec, "modelVersionId", modelVersionId, UUID.class);
        spec = spec.bind("limit", normalizeLimit(limit));
        return spec.map((row, metadata) -> new IncidentRow(
                        row.get("incident_key", String.class),
                        row.get("alert_id", UUID.class),
                        row.get("severity", String.class),
                        row.get("status", String.class),
                        row.get("title", String.class),
                        row.get("summary", String.class),
                        row.get("agent_name", String.class),
                        row.get("opened_at", OffsetDateTime.class)
                ))
                .all();
    }

    private String alertRowsSql(String tail) {
        return """
                SELECT
                    a.id,
                    a.alert_type,
                    LOWER(COALESCE(a.severity, 'warning')) AS severity,
                    COALESCE(a.project_id, sc.project_id, er.project_id) AS project_id,
                    COALESCE(a.model_version_id, sc.model_version_id, er.model_version_id) AS model_version_id,
                    a.scorecard_id,
                    a.run_id,
                    a.source_type,
                    a.source_rule_id,
                    a.source_code,
                    a.agent_id,
                    COALESCE(a.agent_name, sc.agent_name, er.agent_name) AS agent_name,
                    COALESCE(
                        sc.agent_level,
                        er.agent_level,
                        NULLIF(a.details->>'agentLevel', ''),
                        NULLIF(a.details->>'agent_level', '')
                    ) AS agent_level,
                    a.title,
                    a.message,
                    a.details,
                    COALESCE(md.code, NULLIF(a.metric_name, ''), NULLIF(a.source_code, '')) AS metric_code,
                    COALESCE(md.short_name, md.name, NULLIF(a.metric_name, ''), NULLIF(a.source_code, '')) AS metric_name,
                    a.metric_value,
                    a.threshold_value,
                    COALESCE(NULLIF(a.details->>'thresholdLabel', ''), metadata.condition_label) AS threshold_label,
                    LOWER(COALESCE(a.status, 'active')) AS status,
                    a.routing_target,
                    a.owner_team,
                    a.assigned_to,
                    a.escalation_chain_id,
                    chain.name AS escalation_chain_name,
                    COALESCE(a.escalation_step_number, 0) AS escalation_step_number,
                    step.title AS escalation_step_title,
                    a.next_escalation_at,
                    a.last_escalated_at,
                    COALESCE(a.escalation_completed, FALSE) AS escalation_completed,
                    a.snoozed_until,
                    a.dedupe_key,
                    COALESCE(metadata.confirmation_required, FALSE) AS confirmation_required,
                    COALESCE(metadata.escalation_delay_minutes, 0) AS escalation_delay_minutes,
                    metadata.condition_label,
                    COALESCE(
                        er.environment,
                        NULLIF(a.details->>'environment', ''),
                        NULLIF(a.details->>'env', '')
                    ) AS environment,
                    COALESCE(
                        pkg.code,
                        NULLIF(a.details->>'scenarioPackageCode', ''),
                        NULLIF(a.details->>'scenario_package_code', '')
                    ) AS scenario_package_code,
                    COALESCE(
                        pkg.name,
                        NULLIF(a.details->>'scenarioPackageName', ''),
                        NULLIF(a.details->>'scenario_package_name', ''),
                        NULLIF(a.details->>'scenarioName', ''),
                        NULLIF(a.details->>'scenario_name', '')
                    ) AS scenario_package_name,
                    COALESCE(
                        domain_link.domain_code,
                        pkg.domain_code,
                        NULLIF(a.details->>'domainCode', ''),
                        NULLIF(a.details->>'domain_code', ''),
                        NULLIF(a.details->>'domain', ''),
                        mg.code
                    ) AS domain_code,
                    COALESCE(
                        domain_link.domain_name,
                        NULLIF(a.details->>'domainName', ''),
                        NULLIF(a.details->>'domain_name', ''),
                        mg.name,
                        pkg.domain_code,
                        NULLIF(a.details->>'domainCode', ''),
                        NULLIF(a.details->>'domain_code', ''),
                        NULLIF(a.details->>'domain', '')
                    ) AS domain_name,
                    a.triggered_at,
                    a.acknowledged_at,
                    a.acknowledged_by,
                    a.resolved_at,
                    a.resolved_by,
                    a.created_at,
                    a.updated_at,
                    latest_action.created_at AS last_action_at,
                    latest_action.action_type AS last_action_type
                FROM agent_alerts a
                LEFT JOIN agentops_scorecards sc ON sc.id = a.scorecard_id
                LEFT JOIN agentops_evaluation_runs er ON er.id = COALESCE(a.run_id, sc.run_id)
                LEFT JOIN agentops_scenario_packages pkg ON pkg.id = er.package_id
                LEFT JOIN LATERAL (
                    SELECT definitions.*
                    FROM agentops_metric_definitions definitions
                    WHERE LOWER(definitions.code) = LOWER(COALESCE(NULLIF(a.metric_name, ''), NULLIF(a.source_code, '')))
                       OR LOWER(definitions.code) = LOWER(COALESCE(NULLIF(a.source_code, ''), NULLIF(a.metric_name, '')))
                       OR LOWER(definitions.name) = LOWER(COALESCE(NULLIF(a.metric_name, ''), NULLIF(a.source_code, '')))
                    ORDER BY
                        CASE
                            WHEN LOWER(definitions.code) = LOWER(COALESCE(NULLIF(a.metric_name, ''), '')) THEN 0
                            WHEN LOWER(definitions.code) = LOWER(COALESCE(NULLIF(a.source_code, ''), '')) THEN 1
                            ELSE 2
                        END,
                        definitions.updated_at DESC NULLS LAST
                    LIMIT 1
                ) md ON TRUE
                LEFT JOIN agentops_metric_groups mg ON mg.id = md.group_id
                LEFT JOIN LATERAL (
                    SELECT links.domain_code, links.domain_name
                    FROM agentops_metric_domain_links links
                    WHERE links.metric_id = md.id
                    ORDER BY links.domain_code ASC
                    LIMIT 1
                ) domain_link ON TRUE
                LEFT JOIN LATERAL (
                    SELECT rule_metadata.*
                    FROM agentops_alert_rule_metadata rule_metadata
                    WHERE LOWER(rule_metadata.source_type) = LOWER(COALESCE(a.source_type, rule_metadata.source_type))
                      AND (
                            (a.source_rule_id IS NOT NULL AND rule_metadata.source_rule_id = a.source_rule_id)
                         OR (a.source_rule_id IS NULL AND a.source_code IS NOT NULL AND LOWER(rule_metadata.source_code) = LOWER(a.source_code))
                         OR (a.source_rule_id IS NULL AND a.source_code IS NULL AND rule_metadata.source_code IS NULL)
                      )
                    ORDER BY rule_metadata.updated_at DESC NULLS LAST
                    LIMIT 1
                ) metadata ON TRUE
                LEFT JOIN agentops_escalation_chains chain ON chain.id = a.escalation_chain_id
                LEFT JOIN agentops_escalation_steps step
                    ON step.chain_id = a.escalation_chain_id
                   AND step.step_number = CASE WHEN COALESCE(a.escalation_step_number, 0) <= 0 THEN 1 ELSE a.escalation_step_number END
                LEFT JOIN LATERAL (
                    SELECT action.created_at, action.action_type
                    FROM agentops_alert_event_actions action
                    WHERE action.alert_id = a.id
                    ORDER BY action.created_at DESC
                    LIMIT 1
                ) latest_action ON TRUE
                WHERE (:projectId IS NULL OR COALESCE(a.project_id, sc.project_id, er.project_id) = :projectId)
                  AND (:modelVersionId IS NULL OR COALESCE(a.model_version_id, sc.model_version_id, er.model_version_id) = :modelVersionId)
                  AND (:severity IS NULL OR LOWER(COALESCE(a.severity, '')) = LOWER(:severity))
                  AND (:domain IS NULL OR LOWER(COALESCE(domain_link.domain_code, pkg.domain_code, a.details->>'domainCode', a.details->>'domain_code', a.details->>'domain', mg.code)) = LOWER(:domain))
                  AND (:agentName IS NULL OR LOWER(COALESCE(a.agent_name, sc.agent_name, er.agent_name, '')) LIKE LOWER(CONCAT('%', :agentName, '%')))
                  AND (:environment IS NULL OR LOWER(COALESCE(er.environment, a.details->>'environment', a.details->>'env', '')) = LOWER(:environment))
                  AND (:scenarioPackageCode IS NULL OR LOWER(COALESCE(pkg.code, a.details->>'scenarioPackageCode', a.details->>'scenario_package_code', '')) = LOWER(:scenarioPackageCode))
                  AND (:escalationStage IS NULL OR LOWER(CONCAT('l', CASE WHEN COALESCE(a.escalation_step_number, 0) <= 0 THEN 1 ELSE a.escalation_step_number END)) = LOWER(:escalationStage))
                  AND (:status IS NULL OR LOWER(COALESCE(a.status, '')) = LOWER(:status))
                  AND (:responsible IS NULL OR LOWER(COALESCE(a.assigned_to, a.owner_team, a.routing_target, '')) LIKE LOWER(CONCAT('%', :responsible, '%')))
                """
                + tail;
    }

    private DatabaseClient.GenericExecuteSpec bindCommonFilters(
            DatabaseClient.GenericExecuteSpec spec,
            UUID projectId,
            UUID modelVersionId,
            String severity,
            String domain,
            String agentName,
            String environment,
            String scenarioPackageCode,
            String escalationStage,
            String status,
            String responsible
    ) {
        spec = bindNullable(spec, "projectId", projectId, UUID.class);
        spec = bindNullable(spec, "modelVersionId", modelVersionId, UUID.class);
        spec = bindNullable(spec, "severity", blankToNull(severity), String.class);
        spec = bindNullable(spec, "domain", blankToNull(domain), String.class);
        spec = bindNullable(spec, "agentName", blankToNull(agentName), String.class);
        spec = bindNullable(spec, "environment", blankToNull(environment), String.class);
        spec = bindNullable(spec, "scenarioPackageCode", blankToNull(scenarioPackageCode), String.class);
        spec = bindNullable(spec, "escalationStage", blankToNull(escalationStage), String.class);
        spec = bindNullable(spec, "status", blankToNull(status), String.class);
        spec = bindNullable(spec, "responsible", blankToNull(responsible), String.class);
        return spec;
    }

    private DatabaseClient.GenericExecuteSpec bindNullFilterParameters(DatabaseClient.GenericExecuteSpec spec) {
        spec = bindNullable(spec, "severity", null, String.class);
        spec = bindNullable(spec, "domain", null, String.class);
        spec = bindNullable(spec, "agentName", null, String.class);
        spec = bindNullable(spec, "environment", null, String.class);
        spec = bindNullable(spec, "scenarioPackageCode", null, String.class);
        spec = bindNullable(spec, "escalationStage", null, String.class);
        spec = bindNullable(spec, "status", null, String.class);
        spec = bindNullable(spec, "responsible", null, String.class);
        return spec;
    }

    private AlertDashboardRow mapAlertRow(Row row) {
        return new AlertDashboardRow(
                row.get("id", UUID.class),
                row.get("alert_type", String.class),
                row.get("severity", String.class),
                row.get("project_id", UUID.class),
                row.get("model_version_id", UUID.class),
                row.get("scorecard_id", UUID.class),
                row.get("run_id", UUID.class),
                row.get("source_type", String.class),
                row.get("source_rule_id", UUID.class),
                row.get("source_code", String.class),
                row.get("agent_id", String.class),
                row.get("agent_name", String.class),
                row.get("agent_level", String.class),
                row.get("title", String.class),
                row.get("message", String.class),
                row.get("details", Json.class),
                row.get("metric_code", String.class),
                row.get("metric_name", String.class),
                row.get("metric_value", Double.class),
                row.get("threshold_value", Double.class),
                row.get("threshold_label", String.class),
                row.get("status", String.class),
                row.get("routing_target", String.class),
                row.get("owner_team", String.class),
                row.get("assigned_to", String.class),
                row.get("escalation_chain_id", UUID.class),
                row.get("escalation_chain_name", String.class),
                intValue(row.get("escalation_step_number", Integer.class)),
                row.get("escalation_step_title", String.class),
                row.get("next_escalation_at", OffsetDateTime.class),
                row.get("last_escalated_at", OffsetDateTime.class),
                boolValue(row.get("escalation_completed", Boolean.class)),
                row.get("snoozed_until", OffsetDateTime.class),
                row.get("dedupe_key", String.class),
                boolValue(row.get("confirmation_required", Boolean.class)),
                intValue(row.get("escalation_delay_minutes", Integer.class)),
                row.get("condition_label", String.class),
                row.get("environment", String.class),
                row.get("scenario_package_code", String.class),
                row.get("scenario_package_name", String.class),
                row.get("domain_code", String.class),
                row.get("domain_name", String.class),
                row.get("triggered_at", OffsetDateTime.class),
                row.get("acknowledged_at", OffsetDateTime.class),
                row.get("acknowledged_by", String.class),
                row.get("resolved_at", OffsetDateTime.class),
                row.get("resolved_by", String.class),
                row.get("created_at", OffsetDateTime.class),
                row.get("updated_at", OffsetDateTime.class),
                row.get("last_action_at", OffsetDateTime.class),
                row.get("last_action_type", String.class)
        );
    }

    private int normalizeLimit(int limit) {
        return Math.max(1, Math.min(limit, MAX_LIMIT));
    }

    private static int intValue(Integer value) {
        return value == null ? 0 : value;
    }

    private static boolean boolValue(Boolean value) {
        return value != null && value;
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
