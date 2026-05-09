package com.svedentsov.qa.agentops.infrastructure.persistence;

import com.svedentsov.qa.agentops.domain.compliance.repository.SecurityComplianceDashboardReadRepository;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Repository
public class SecurityComplianceDashboardReadRepositoryImpl implements SecurityComplianceDashboardReadRepository {

    private final DatabaseClient databaseClient;

    public SecurityComplianceDashboardReadRepositoryImpl(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    @Override
    public Flux<MetricResultRow> findMetricResults(
            String[] metricCodes,
            UUID projectId,
            UUID modelVersionId,
            String environment,
            String agentLevel,
            String agentName,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    ) {
        String sql = """
                SELECT
                    mr.id AS metric_result_id,
                    mr.scorecard_id,
                    sc.run_id,
                    COALESCE(mr.project_id, sc.project_id) AS project_id,
                    COALESCE(mr.model_version_id, sc.model_version_id) AS model_version_id,
                    COALESCE(sc.agent_name, mr.agent_name) AS agent_name,
                    COALESCE(
                        sc.agent_level,
                        er.agent_level,
                        NULLIF(aeh.input_payload->>'agentLevel', ''),
                        NULLIF(aeh.input_payload->>'agent_level', ''),
                        NULLIF(aeh.output_result->>'agentLevel', ''),
                        NULLIF(aeh.output_result->>'agent_level', '')
                    ) AS agent_level,
                    COALESCE(
                        er.environment,
                        NULLIF(aeh.input_payload->>'environment', ''),
                        NULLIF(aeh.input_payload->>'env', ''),
                        NULLIF(aeh.output_result->>'environment', ''),
                        NULLIF(aeh.output_result->>'env', '')
                    ) AS environment,
                    mr.metric_code,
                    mr.metric_name,
                    mr.group_code,
                    mr.raw_value,
                    mr.normalized_score,
                    mr.status,
                    mr.hard_gate,
                    mr.calculated_at,
                    mr.period_start,
                    mr.period_end,
                    COALESCE(sc.verdict, er.verdict, NULLIF(aeh.output_result->>'verdict', '')) AS verdict
                FROM agentops_metric_results mr
                LEFT JOIN agentops_scorecards sc ON sc.id = mr.scorecard_id
                LEFT JOIN agentops_evaluation_runs er ON er.id = sc.run_id
                LEFT JOIN agent_execution_history aeh ON aeh.id = sc.run_id
                WHERE mr.metric_code = ANY(:metricCodes)
                  AND (:projectId IS NULL OR COALESCE(mr.project_id, sc.project_id) = :projectId)
                  AND (:modelVersionId IS NULL OR COALESCE(mr.model_version_id, sc.model_version_id) = :modelVersionId)
                  AND (:agentName IS NULL OR LOWER(COALESCE(sc.agent_name, mr.agent_name, '')) LIKE LOWER(CONCAT('%', :agentName, '%')))
                  AND (:agentLevel IS NULL OR LOWER(COALESCE(sc.agent_level, er.agent_level, '')) = LOWER(:agentLevel))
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
                ORDER BY mr.calculated_at DESC NULLS LAST
                LIMIT :limit
                """;

        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("metricCodes", metricCodes)
                .bind("limit", Math.max(limit, 1));
        spec = bindCommonFilters(spec, projectId, modelVersionId, environment, agentLevel, agentName, periodStart, periodEnd);
        return spec.map((row, metadata) -> mapMetricResult(row)).all();
    }

    @Override
    public Flux<ScorecardRow> findScorecards(
            UUID projectId,
            UUID modelVersionId,
            String environment,
            String agentLevel,
            String agentName,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    ) {
        String sql = """
                SELECT
                    sc.id AS scorecard_id,
                    sc.run_id,
                    sc.project_id,
                    sc.model_version_id,
                    sc.agent_name,
                    COALESCE(sc.agent_level, er.agent_level) AS agent_level,
                    COALESCE(
                        er.environment,
                        NULLIF(aeh.input_payload->>'environment', ''),
                        NULLIF(aeh.input_payload->>'env', ''),
                        NULLIF(aeh.output_result->>'environment', ''),
                        NULLIF(aeh.output_result->>'env', '')
                    ) AS environment,
                    sc.total_score,
                    COALESCE(sc.verdict, er.verdict, NULLIF(aeh.output_result->>'verdict', '')) AS verdict,
                    sc.calculated_at,
                    sc.period_start,
                    sc.period_end
                FROM agentops_scorecards sc
                LEFT JOIN agentops_evaluation_runs er ON er.id = sc.run_id
                LEFT JOIN agent_execution_history aeh ON aeh.id = sc.run_id
                WHERE (:projectId IS NULL OR sc.project_id = :projectId)
                  AND (:modelVersionId IS NULL OR sc.model_version_id = :modelVersionId)
                  AND (:agentName IS NULL OR LOWER(COALESCE(sc.agent_name, '')) LIKE LOWER(CONCAT('%', :agentName, '%')))
                  AND (:agentLevel IS NULL OR LOWER(COALESCE(sc.agent_level, er.agent_level, '')) = LOWER(:agentLevel))
                  AND (:environment IS NULL OR LOWER(COALESCE(
                        er.environment,
                        NULLIF(aeh.input_payload->>'environment', ''),
                        NULLIF(aeh.input_payload->>'env', ''),
                        NULLIF(aeh.output_result->>'environment', ''),
                        NULLIF(aeh.output_result->>'env', ''),
                        ''
                  )) = LOWER(:environment))
                  AND (:periodStart IS NULL OR COALESCE(sc.period_end, sc.calculated_at) >= :periodStart)
                  AND (:periodEnd IS NULL OR COALESCE(sc.period_start, sc.calculated_at) <= :periodEnd)
                ORDER BY sc.calculated_at DESC NULLS LAST
                LIMIT :limit
                """;

        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("limit", Math.max(limit, 1));
        spec = bindCommonFilters(spec, projectId, modelVersionId, environment, agentLevel, agentName, periodStart, periodEnd);
        return spec.map((row, metadata) -> mapScorecard(row)).all();
    }

    @Override
    public Flux<SignalQualityCheckRow> findSignalQualityChecks(
            UUID projectId,
            UUID modelVersionId,
            String environment,
            String agentLevel,
            String agentName,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    ) {
        String sql = """
                SELECT
                    check_row.id AS check_id,
                    check_row.run_id,
                    check_row.scorecard_id,
                    sc.project_id,
                    sc.model_version_id,
                    sc.agent_name,
                    COALESCE(sc.agent_level, er.agent_level) AS agent_level,
                    COALESCE(
                        er.environment,
                        NULLIF(aeh.input_payload->>'environment', ''),
                        NULLIF(aeh.input_payload->>'env', ''),
                        NULLIF(aeh.output_result->>'environment', ''),
                        NULLIF(aeh.output_result->>'env', '')
                    ) AS environment,
                    check_row.profile_code,
                    check_row.status,
                    check_row.metric_calculation_status,
                    check_row.severity_counts,
                    check_row.started_at,
                    check_row.completed_at
                FROM agentops_signal_quality_checks check_row
                LEFT JOIN agentops_scorecards sc ON sc.id = check_row.scorecard_id OR sc.run_id = check_row.run_id
                LEFT JOIN agentops_evaluation_runs er ON er.id = check_row.run_id
                LEFT JOIN agent_execution_history aeh ON aeh.id = check_row.run_id
                WHERE (:projectId IS NULL OR sc.project_id = :projectId)
                  AND (:modelVersionId IS NULL OR sc.model_version_id = :modelVersionId)
                  AND (:agentName IS NULL OR LOWER(COALESCE(sc.agent_name, '')) LIKE LOWER(CONCAT('%', :agentName, '%')))
                  AND (:agentLevel IS NULL OR LOWER(COALESCE(sc.agent_level, er.agent_level, '')) = LOWER(:agentLevel))
                  AND (:environment IS NULL OR LOWER(COALESCE(
                        er.environment,
                        NULLIF(aeh.input_payload->>'environment', ''),
                        NULLIF(aeh.input_payload->>'env', ''),
                        NULLIF(aeh.output_result->>'environment', ''),
                        NULLIF(aeh.output_result->>'env', ''),
                        ''
                  )) = LOWER(:environment))
                  AND (:periodStart IS NULL OR COALESCE(check_row.completed_at, check_row.started_at) >= :periodStart)
                  AND (:periodEnd IS NULL OR check_row.started_at <= :periodEnd)
                ORDER BY COALESCE(check_row.completed_at, check_row.started_at) DESC NULLS LAST
                LIMIT :limit
                """;

        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("limit", Math.max(limit, 1));
        spec = bindCommonFilters(spec, projectId, modelVersionId, environment, agentLevel, agentName, periodStart, periodEnd);
        return spec.map((row, metadata) -> mapSignalQualityCheck(row)).all();
    }

    @Override
    public Flux<SignalQualityViolationRow> findSignalQualityViolations(
            UUID projectId,
            UUID modelVersionId,
            String environment,
            String agentLevel,
            String agentName,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    ) {
        String sql = """
                SELECT
                    violation.id AS violation_id,
                    violation.check_id,
                    check_row.run_id,
                    check_row.scorecard_id,
                    sc.project_id,
                    sc.model_version_id,
                    sc.agent_name,
                    COALESCE(sc.agent_level, er.agent_level) AS agent_level,
                    COALESCE(
                        er.environment,
                        NULLIF(aeh.input_payload->>'environment', ''),
                        NULLIF(aeh.input_payload->>'env', ''),
                        NULLIF(aeh.output_result->>'environment', ''),
                        NULLIF(aeh.output_result->>'env', '')
                    ) AS environment,
                    violation.rule_code,
                    violation.rule_name,
                    violation.signal_code,
                    violation.severity,
                    violation.action,
                    violation.message,
                    violation.metric_codes,
                    violation.created_at
                FROM agentops_signal_quality_violations violation
                JOIN agentops_signal_quality_checks check_row ON check_row.id = violation.check_id
                LEFT JOIN agentops_scorecards sc ON sc.id = check_row.scorecard_id OR sc.run_id = check_row.run_id
                LEFT JOIN agentops_evaluation_runs er ON er.id = check_row.run_id
                LEFT JOIN agent_execution_history aeh ON aeh.id = check_row.run_id
                WHERE (:projectId IS NULL OR sc.project_id = :projectId)
                  AND (:modelVersionId IS NULL OR sc.model_version_id = :modelVersionId)
                  AND (:agentName IS NULL OR LOWER(COALESCE(sc.agent_name, '')) LIKE LOWER(CONCAT('%', :agentName, '%')))
                  AND (:agentLevel IS NULL OR LOWER(COALESCE(sc.agent_level, er.agent_level, '')) = LOWER(:agentLevel))
                  AND (:environment IS NULL OR LOWER(COALESCE(
                        er.environment,
                        NULLIF(aeh.input_payload->>'environment', ''),
                        NULLIF(aeh.input_payload->>'env', ''),
                        NULLIF(aeh.output_result->>'environment', ''),
                        NULLIF(aeh.output_result->>'env', ''),
                        ''
                  )) = LOWER(:environment))
                  AND (:periodStart IS NULL OR violation.created_at >= :periodStart)
                  AND (:periodEnd IS NULL OR violation.created_at <= :periodEnd)
                ORDER BY violation.created_at DESC
                LIMIT :limit
                """;

        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("limit", Math.max(limit, 1));
        spec = bindCommonFilters(spec, projectId, modelVersionId, environment, agentLevel, agentName, periodStart, periodEnd);
        return spec.map((row, metadata) -> mapSignalQualityViolation(row)).all();
    }

    @Override
    public Flux<RecommendationRow> findRecommendations(UUID projectId, String agentName, int limit) {
        String sql = """
                SELECT
                    recommendation.id,
                    recommendation.project_id,
                    recommendation.agent_name,
                    recommendation.metric_id,
                    metric.code AS metric_code,
                    recommendation.scorecard_id,
                    recommendation.priority,
                    recommendation.title,
                    recommendation.description,
                    recommendation.status,
                    recommendation.created_at,
                    recommendation.updated_at
                FROM agentops_recommendations recommendation
                LEFT JOIN agentops_metric_definitions metric ON metric.id = recommendation.metric_id
                WHERE (:projectId IS NULL OR recommendation.project_id = :projectId)
                  AND (:agentName IS NULL OR LOWER(COALESCE(recommendation.agent_name, '')) LIKE LOWER(CONCAT('%', :agentName, '%')))
                  AND recommendation.status IN ('open', 'in_progress')
                ORDER BY
                    CASE LOWER(recommendation.priority)
                        WHEN 'critical' THEN 0
                        WHEN 'high' THEN 1
                        WHEN 'medium' THEN 2
                        ELSE 3
                    END,
                    recommendation.created_at DESC
                LIMIT :limit
                """;
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("limit", Math.max(limit, 1));
        spec = bindNullable(spec, "projectId", projectId, UUID.class);
        spec = bindNullable(spec, "agentName", blankToNull(agentName), String.class);
        return spec.map((row, metadata) -> mapRecommendation(row)).all();
    }

    @Override
    public Flux<EvidenceRow> findEvidence(
            UUID projectId,
            UUID modelVersionId,
            String environment,
            String agentLevel,
            String agentName,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    ) {
        String sql = """
                SELECT DISTINCT ON (evidence.id)
                    evidence.id,
                    evidence.run_id,
                    sc.id AS scorecard_id,
                    sc.project_id,
                    sc.model_version_id,
                    sc.agent_name,
                    COALESCE(sc.agent_level, er.agent_level) AS agent_level,
                    COALESCE(
                        er.environment,
                        NULLIF(aeh.input_payload->>'environment', ''),
                        NULLIF(aeh.input_payload->>'env', ''),
                        NULLIF(aeh.output_result->>'environment', ''),
                        NULLIF(aeh.output_result->>'env', '')
                    ) AS environment,
                    evidence.artifact_type,
                    evidence.name,
                    evidence.uri,
                    evidence.content_hash,
                    lineage.metric_code,
                    COALESCE(lineage.raw_signal_code, lineage.derived_signal_code) AS signal_code,
                    evidence.metadata,
                    evidence.created_at
                FROM agentops_evidence_artifacts evidence
                LEFT JOIN agentops_scorecards sc ON sc.run_id = evidence.run_id
                LEFT JOIN agentops_evaluation_runs er ON er.id = evidence.run_id
                LEFT JOIN agent_execution_history aeh ON aeh.id = evidence.run_id
                LEFT JOIN agentops_run_lineage_events lineage ON lineage.evidence_artifact_id = evidence.id
                WHERE (:projectId IS NULL OR sc.project_id = :projectId)
                  AND (:modelVersionId IS NULL OR sc.model_version_id = :modelVersionId)
                  AND (:agentName IS NULL OR LOWER(COALESCE(sc.agent_name, '')) LIKE LOWER(CONCAT('%', :agentName, '%')))
                  AND (:agentLevel IS NULL OR LOWER(COALESCE(sc.agent_level, er.agent_level, '')) = LOWER(:agentLevel))
                  AND (:environment IS NULL OR LOWER(COALESCE(
                        er.environment,
                        NULLIF(aeh.input_payload->>'environment', ''),
                        NULLIF(aeh.input_payload->>'env', ''),
                        NULLIF(aeh.output_result->>'environment', ''),
                        NULLIF(aeh.output_result->>'env', ''),
                        ''
                  )) = LOWER(:environment))
                  AND (:periodStart IS NULL OR evidence.created_at >= :periodStart)
                  AND (:periodEnd IS NULL OR evidence.created_at <= :periodEnd)
                ORDER BY evidence.id, evidence.created_at DESC, lineage.created_at DESC NULLS LAST
                LIMIT :limit
                """;

        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("limit", Math.max(limit, 1));
        spec = bindCommonFilters(spec, projectId, modelVersionId, environment, agentLevel, agentName, periodStart, periodEnd);
        return spec.map((row, metadata) -> mapEvidence(row)).all();
    }

    @Override
    public Flux<FrameworkRow> findFrameworks() {
        return databaseClient.sql("""
                        SELECT id, code, name, description, sort_order
                        FROM agentops_compliance_frameworks
                        WHERE active = TRUE
                        ORDER BY sort_order ASC, name ASC
                        """)
                .map((row, metadata) -> new FrameworkRow(
                        row.get("id", UUID.class),
                        row.get("code", String.class),
                        row.get("name", String.class),
                        row.get("description", String.class),
                        valueOrZero(row.get("sort_order", Integer.class))
                ))
                .all();
    }

    @Override
    public Flux<ControlRow> findControls() {
        return databaseClient.sql("""
                        SELECT id, code, framework_code, name, description, domain, severity, control_type, sort_order
                        FROM agentops_compliance_controls
                        WHERE active = TRUE
                        ORDER BY sort_order ASC, code ASC
                        """)
                .map((row, metadata) -> new ControlRow(
                        row.get("id", UUID.class),
                        row.get("code", String.class),
                        row.get("framework_code", String.class),
                        row.get("name", String.class),
                        row.get("description", String.class),
                        row.get("domain", String.class),
                        row.get("severity", String.class),
                        row.get("control_type", String.class),
                        valueOrZero(row.get("sort_order", Integer.class))
                ))
                .all();
    }

    @Override
    public Flux<ControlMappingRow> findControlMappings() {
        return databaseClient.sql("""
                        SELECT id, control_code, metric_code, signal_code, signal_quality_rule_code, weight
                        FROM agentops_compliance_control_mappings
                        ORDER BY control_code ASC, weight DESC
                        """)
                .map((row, metadata) -> new ControlMappingRow(
                        row.get("id", UUID.class),
                        row.get("control_code", String.class),
                        row.get("metric_code", String.class),
                        row.get("signal_code", String.class),
                        row.get("signal_quality_rule_code", String.class),
                        row.get("weight", BigDecimal.class)
                ))
                .all();
    }

    @Override
    public Flux<ApplicabilityRow> findApplicability() {
        return databaseClient.sql("""
                        SELECT id, control_code, agent_type_code, agent_type_name, applicability, sort_order
                        FROM agentops_agent_policy_applicability
                        ORDER BY sort_order ASC, agent_type_name ASC
                        """)
                .map((row, metadata) -> new ApplicabilityRow(
                        row.get("id", UUID.class),
                        row.get("control_code", String.class),
                        row.get("agent_type_code", String.class),
                        row.get("agent_type_name", String.class),
                        row.get("applicability", String.class),
                        valueOrZero(row.get("sort_order", Integer.class))
                ))
                .all();
    }

    private DatabaseClient.GenericExecuteSpec bindCommonFilters(
            DatabaseClient.GenericExecuteSpec spec,
            UUID projectId,
            UUID modelVersionId,
            String environment,
            String agentLevel,
            String agentName,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd
    ) {
        spec = bindNullable(spec, "projectId", projectId, UUID.class);
        spec = bindNullable(spec, "modelVersionId", modelVersionId, UUID.class);
        spec = bindNullable(spec, "environment", blankToNull(environment), String.class);
        spec = bindNullable(spec, "agentLevel", blankToNull(agentLevel), String.class);
        spec = bindNullable(spec, "agentName", blankToNull(agentName), String.class);
        spec = bindNullable(spec, "periodStart", periodStart, OffsetDateTime.class);
        spec = bindNullable(spec, "periodEnd", periodEnd, OffsetDateTime.class);
        return spec;
    }

    private <T> DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            T value,
            Class<T> type
    ) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }

    private MetricResultRow mapMetricResult(Row row) {
        return new MetricResultRow(
                row.get("metric_result_id", UUID.class),
                row.get("scorecard_id", UUID.class),
                row.get("run_id", UUID.class),
                row.get("project_id", UUID.class),
                row.get("model_version_id", UUID.class),
                row.get("agent_name", String.class),
                row.get("agent_level", String.class),
                row.get("environment", String.class),
                row.get("metric_code", String.class),
                row.get("metric_name", String.class),
                row.get("group_code", String.class),
                row.get("raw_value", BigDecimal.class),
                row.get("normalized_score", BigDecimal.class),
                row.get("status", String.class),
                Boolean.TRUE.equals(row.get("hard_gate", Boolean.class)),
                row.get("calculated_at", OffsetDateTime.class),
                row.get("period_start", OffsetDateTime.class),
                row.get("period_end", OffsetDateTime.class),
                row.get("verdict", String.class)
        );
    }

    private ScorecardRow mapScorecard(Row row) {
        return new ScorecardRow(
                row.get("scorecard_id", UUID.class),
                row.get("run_id", UUID.class),
                row.get("project_id", UUID.class),
                row.get("model_version_id", UUID.class),
                row.get("agent_name", String.class),
                row.get("agent_level", String.class),
                row.get("environment", String.class),
                row.get("total_score", BigDecimal.class),
                row.get("verdict", String.class),
                row.get("calculated_at", OffsetDateTime.class),
                row.get("period_start", OffsetDateTime.class),
                row.get("period_end", OffsetDateTime.class)
        );
    }

    private SignalQualityCheckRow mapSignalQualityCheck(Row row) {
        return new SignalQualityCheckRow(
                row.get("check_id", UUID.class),
                row.get("run_id", UUID.class),
                row.get("scorecard_id", UUID.class),
                row.get("project_id", UUID.class),
                row.get("model_version_id", UUID.class),
                row.get("agent_name", String.class),
                row.get("agent_level", String.class),
                row.get("environment", String.class),
                row.get("profile_code", String.class),
                row.get("status", String.class),
                row.get("metric_calculation_status", String.class),
                row.get("severity_counts", Json.class),
                row.get("started_at", OffsetDateTime.class),
                row.get("completed_at", OffsetDateTime.class)
        );
    }

    private SignalQualityViolationRow mapSignalQualityViolation(Row row) {
        return new SignalQualityViolationRow(
                row.get("violation_id", UUID.class),
                row.get("check_id", UUID.class),
                row.get("run_id", UUID.class),
                row.get("scorecard_id", UUID.class),
                row.get("project_id", UUID.class),
                row.get("model_version_id", UUID.class),
                row.get("agent_name", String.class),
                row.get("agent_level", String.class),
                row.get("environment", String.class),
                row.get("rule_code", String.class),
                row.get("rule_name", String.class),
                row.get("signal_code", String.class),
                row.get("severity", String.class),
                row.get("action", String.class),
                row.get("message", String.class),
                row.get("metric_codes", Json.class),
                row.get("created_at", OffsetDateTime.class)
        );
    }

    private RecommendationRow mapRecommendation(Row row) {
        return new RecommendationRow(
                row.get("id", UUID.class),
                row.get("project_id", UUID.class),
                row.get("agent_name", String.class),
                row.get("metric_id", UUID.class),
                row.get("metric_code", String.class),
                row.get("scorecard_id", UUID.class),
                row.get("priority", String.class),
                row.get("title", String.class),
                row.get("description", String.class),
                row.get("status", String.class),
                row.get("created_at", OffsetDateTime.class),
                row.get("updated_at", OffsetDateTime.class)
        );
    }

    private EvidenceRow mapEvidence(Row row) {
        return new EvidenceRow(
                row.get("id", UUID.class),
                row.get("run_id", UUID.class),
                row.get("scorecard_id", UUID.class),
                row.get("project_id", UUID.class),
                row.get("model_version_id", UUID.class),
                row.get("agent_name", String.class),
                row.get("agent_level", String.class),
                row.get("environment", String.class),
                row.get("artifact_type", String.class),
                row.get("name", String.class),
                row.get("uri", String.class),
                row.get("content_hash", String.class),
                row.get("metric_code", String.class),
                row.get("signal_code", String.class),
                row.get("metadata", Json.class),
                row.get("created_at", OffsetDateTime.class)
        );
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static int valueOrZero(Integer value) {
        return value == null ? 0 : value;
    }
}
