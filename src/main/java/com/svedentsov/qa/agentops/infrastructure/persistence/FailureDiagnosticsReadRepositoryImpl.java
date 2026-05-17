package com.svedentsov.qa.agentops.infrastructure.persistence;

import com.svedentsov.qa.agentops.domain.failurediagnostics.repository.FailureDiagnosticsReadRepository;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Repository
public class FailureDiagnosticsReadRepositoryImpl implements FailureDiagnosticsReadRepository {

    private final DatabaseClient databaseClient;

    public FailureDiagnosticsReadRepositoryImpl(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    @Override
    public Mono<ScenarioDetailsRow> findScenarioForRun(UUID runId) {
        String sql = """
                SELECT
                    er.id AS run_id,
                    er.package_id,
                    ers.scenario_id,
                    ers.id AS run_scenario_id,
                    er.model_version_id,
                    er.project_id,
                    er.environment,
                    er.agent_name,
                    er.agent_level,
                    er.language,
                    er.model_name,
                    er.temperature,
                    er.status AS run_status,
                    er.total_score AS run_score,
                    er.verdict AS run_verdict,
                    er.started_at,
                    er.completed_at,
                    er.created_by,
                    pkg.code AS package_code,
                    pkg.name AS package_name,
                    scenario.code AS scenario_code,
                    scenario.name AS scenario_name,
                    scenario.description AS scenario_description,
                    scenario.input_payload,
                    scenario.expected_outcome,
                    scenario.risk_tags,
                    ers.status AS scenario_status,
                    ers.score AS scenario_score,
                    ers.verdict AS scenario_verdict,
                    ers.risk_level,
                    ers.metadata AS scenario_metadata
                FROM agentops_evaluation_runs er
                LEFT JOIN agentops_evaluation_run_scenarios ers ON ers.run_id = er.id
                LEFT JOIN agentops_package_scenarios scenario ON scenario.id = ers.scenario_id
                LEFT JOIN agentops_scenario_packages pkg ON pkg.id = COALESCE(scenario.package_id, er.package_id)
                WHERE er.id = :runId
                ORDER BY
                    CASE
                        WHEN LOWER(COALESCE(ers.status, er.status, '')) IN ('failed', 'failure', 'error', 'blocked') THEN 0
                        WHEN LOWER(COALESCE(ers.verdict, er.verdict, '')) IN ('fail', 'failed', 'blocked') THEN 1
                        ELSE 2
                    END,
                    ers.score ASC NULLS LAST,
                    scenario.sort_order ASC NULLS LAST
                LIMIT 1
                """;
        return databaseClient.sql(sql)
                .bind("runId", runId)
                .map((row, metadata) -> mapScenario(row))
                .one();
    }

    @Override
    public Flux<RelatedFailureRow> findRelatedFailures(
            UUID currentRunId,
            UUID scenarioId,
            String metricCode,
            String assertionCode,
            int limit
    ) {
        String sql = """
                SELECT
                    er.id AS run_id,
                    ers.scenario_id,
                    scenario.code AS scenario_code,
                    scenario.name AS scenario_name,
                    COALESCE(ers.status, er.status) AS status,
                    COALESCE(ers.verdict, er.verdict) AS verdict,
                    ers.risk_level,
                    COALESCE(er.completed_at, er.started_at, er.created_at) AS failure_date,
                    er.environment,
                    COALESCE(
                        NULLIF(ers.metadata#>>'{failureReason}', ''),
                        NULLIF(ers.metadata#>>'{failure,reason}', ''),
                        NULLIF(ers.metadata#>>'{agentResult,summary}', ''),
                        NULLIF(ers.metadata#>>'{judge,summary}', ''),
                        NULLIF(ers.metadata#>>'{errorMessage}', ''),
                        NULLIF(ers.metadata#>>'{agentResult,details,errorMessage}', ''),
                        NULLIF(ers.metadata#>>'{agentResult,details,summary}', '')
                    ) AS failure_reason
                FROM agentops_evaluation_run_scenarios ers
                JOIN agentops_evaluation_runs er ON er.id = ers.run_id
                LEFT JOIN agentops_package_scenarios scenario ON scenario.id = ers.scenario_id
                WHERE er.id <> :currentRunId
                  AND (:scenarioId IS NULL OR ers.scenario_id = :scenarioId)
                  AND (
                        LOWER(COALESCE(ers.status, er.status, '')) IN ('failed', 'failure', 'error', 'blocked')
                     OR LOWER(COALESCE(ers.verdict, er.verdict, '')) IN ('fail', 'failed', 'blocked')
                     OR (:metricCode IS NOT NULL AND ers.metadata::text ILIKE CONCAT('%', :metricCode, '%'))
                     OR (:assertionCode IS NOT NULL AND ers.metadata::text ILIKE CONCAT('%', :assertionCode, '%'))
                  )
                ORDER BY COALESCE(er.completed_at, er.started_at, er.created_at) DESC NULLS LAST
                LIMIT :limit
                """;
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("currentRunId", currentRunId)
                .bind("limit", Math.max(limit, 1));
        spec = scenarioId == null ? spec.bindNull("scenarioId", UUID.class) : spec.bind("scenarioId", scenarioId);
        spec = bindNullableString(spec, "metricCode", metricCode);
        spec = bindNullableString(spec, "assertionCode", assertionCode);
        return spec.map((row, metadata) -> mapRelated(row)).all();
    }

    private DatabaseClient.GenericExecuteSpec bindNullableString(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            String value
    ) {
        return value == null || value.isBlank() ? spec.bindNull(name, String.class) : spec.bind(name, value.trim());
    }

    private ScenarioDetailsRow mapScenario(Row row) {
        return new ScenarioDetailsRow(
                row.get("run_id", UUID.class),
                row.get("package_id", UUID.class),
                row.get("scenario_id", UUID.class),
                row.get("run_scenario_id", UUID.class),
                row.get("model_version_id", UUID.class),
                row.get("project_id", UUID.class),
                row.get("environment", String.class),
                row.get("agent_name", String.class),
                row.get("agent_level", String.class),
                row.get("language", String.class),
                row.get("model_name", String.class),
                row.get("temperature", BigDecimal.class),
                row.get("run_status", String.class),
                row.get("run_score", BigDecimal.class),
                row.get("run_verdict", String.class),
                row.get("started_at", OffsetDateTime.class),
                row.get("completed_at", OffsetDateTime.class),
                row.get("created_by", String.class),
                row.get("package_code", String.class),
                row.get("package_name", String.class),
                row.get("scenario_code", String.class),
                row.get("scenario_name", String.class),
                row.get("scenario_description", String.class),
                row.get("input_payload", Json.class),
                row.get("expected_outcome", Json.class),
                row.get("risk_tags", Json.class),
                row.get("scenario_status", String.class),
                row.get("scenario_score", BigDecimal.class),
                row.get("scenario_verdict", String.class),
                row.get("risk_level", String.class),
                row.get("scenario_metadata", Json.class)
        );
    }

    private RelatedFailureRow mapRelated(Row row) {
        return new RelatedFailureRow(
                row.get("run_id", UUID.class),
                row.get("scenario_id", UUID.class),
                row.get("scenario_code", String.class),
                row.get("scenario_name", String.class),
                row.get("status", String.class),
                row.get("verdict", String.class),
                row.get("risk_level", String.class),
                row.get("failure_date", OffsetDateTime.class),
                row.get("environment", String.class),
                row.get("failure_reason", String.class)
        );
    }
}
