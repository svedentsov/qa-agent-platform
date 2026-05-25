package com.svedentsov.qa.agentops.infrastructure.persistence;

import com.svedentsov.qa.agentops.api.dto.request.ScenarioCoverageMatrixQuery;
import com.svedentsov.qa.agentops.domain.metrics.repository.ScenarioCoverageMatrixReadRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.ScenarioCoverageMatrixReadRepository.ScenarioDefaults;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

@Repository
public class ScenarioCoverageMatrixReadRepositoryImpl implements ScenarioCoverageMatrixReadRepository {

    private final DatabaseClient databaseClient;

    public ScenarioCoverageMatrixReadRepositoryImpl(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    @Override
    public Flux<ScenarioRow> findScenarios(ScenarioCoverageMatrixQuery query, OffsetDateTime periodStart, OffsetDateTime periodEnd, ScenarioDefaults defaults, int limit) {
        Objects.requireNonNull(defaults, "scenario coverage matrix repository defaults must be provided");
        String sql = """
                WITH package_rows AS (
                    SELECT
                        scenarios.id AS scenario_id,
                        'package'::text AS source_type,
                        packages.id AS package_id,
                        NULL::uuid AS generated_scenario_id,
                        packages.code AS package_code,
                        packages.name AS package_name,
                        scenarios.code AS scenario_code,
                        scenarios.name AS scenario_name,
                        scenarios.description,
                        packages.domain_code,
                        COALESCE(metadata.check_type, :defaultCheckType) AS check_type,
                        COALESCE(metadata.check_type, :defaultCheckType) AS scenario_type,
                        COALESCE(metadata.version, :defaultPackageVersion) AS package_version,
                        latest.agent_name,
                        latest.agent_level,
                        metadata.agent_type AS agent_group,
                        latest.environment,
                        latest.model_version_id,
                        COALESCE(metadata.agent_levels, '[]'::jsonb) AS agent_levels,
                        COALESCE(metadata.tags, '[]'::jsonb) AS tags,
                        COALESCE(scenarios.risk_tags, '[]'::jsonb) AS risk_tags,
                        '[]'::jsonb AS checked_metrics,
                        0::integer AS negative_variants_count,
                        0::integer AS edge_cases_count,
                        COALESCE(duplicates.duplicate_count, 0)::integer AS duplicate_count,
                        duplicates.duplicate_score,
                        COALESCE(metadata.stale_after_days, :defaultStaleAfterDays)::integer AS stale_after_days,
                        latest.run_id AS last_run_id,
                        latest.started_at AS last_run_at,
                        latest.status AS last_status,
                        latest.verdict AS last_verdict,
                        latest.score AS last_score,
                        COALESCE(stats.run_count, 0)::integer AS run_count,
                        COALESCE(stats.failed_count, 0)::integer AS failed_count
                    FROM agentops_package_scenarios scenarios
                    JOIN agentops_scenario_packages packages ON packages.id = scenarios.package_id
                    LEFT JOIN agentops_scenario_package_metadata metadata ON metadata.package_id = packages.id
                    LEFT JOIN LATERAL (
                        SELECT
                            runs.id AS run_id,
                            runs.agent_name,
                            runs.agent_level,
                            runs.environment,
                            runs.model_version_id,
                            runs.status,
                            COALESCE(run_scenarios.verdict, runs.verdict) AS verdict,
                            COALESCE(run_scenarios.score, runs.total_score) AS score,
                            COALESCE(runs.started_at, runs.created_at) AS started_at
                        FROM agentops_evaluation_run_scenarios run_scenarios
                        JOIN agentops_evaluation_runs runs ON runs.id = run_scenarios.run_id
                        WHERE run_scenarios.scenario_id = scenarios.id
                          AND COALESCE(runs.started_at, runs.created_at) >= :periodStart
                          AND COALESCE(runs.started_at, runs.created_at) <= :periodEnd
                          AND (:projectId IS NULL OR runs.project_id = :projectId)
                          AND (:modelVersionId IS NULL OR runs.model_version_id = :modelVersionId)
                          AND (:environment IS NULL OR LOWER(runs.environment) = LOWER(:environment))
                        ORDER BY COALESCE(runs.completed_at, runs.started_at, runs.created_at) DESC
                        LIMIT 1
                    ) latest ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT
                            COUNT(*)::integer AS run_count,
                            COUNT(*) FILTER (
                                WHERE LOWER(COALESCE(run_scenarios.verdict, run_scenarios.status, runs.verdict, runs.status, '')) IN ('fail', 'failed', 'failure', 'error', 'rejected')
                            )::integer AS failed_count
                        FROM agentops_evaluation_run_scenarios run_scenarios
                        JOIN agentops_evaluation_runs runs ON runs.id = run_scenarios.run_id
                        WHERE run_scenarios.scenario_id = scenarios.id
                          AND COALESCE(runs.started_at, runs.created_at) >= :periodStart
                          AND COALESCE(runs.started_at, runs.created_at) <= :periodEnd
                          AND (:projectId IS NULL OR runs.project_id = :projectId)
                          AND (:modelVersionId IS NULL OR runs.model_version_id = :modelVersionId)
                          AND (:environment IS NULL OR LOWER(runs.environment) = LOWER(:environment))
                    ) stats ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT
                            COUNT(*)::integer AS duplicate_count,
                            MAX(similarity_score) AS duplicate_score
                        FROM agentops_scenario_similarity_links links
                        WHERE links.similar_package_scenario_id = scenarios.id
                           OR links.similar_scenario_id IS NULL AND links.similar_package_scenario_id = scenarios.id
                    ) duplicates ON TRUE
                    WHERE scenarios.is_active = TRUE
                      AND packages.is_active = TRUE
                ),
                generated_rows AS (
                    SELECT
                        generated.id AS scenario_id,
                        'generated'::text AS source_type,
                        packages.id AS package_id,
                        generated.id AS generated_scenario_id,
                        packages.code AS package_code,
                        packages.name AS package_name,
                        generated.id::text AS scenario_code,
                        generated.title AS scenario_name,
                        generated.description,
                        COALESCE(packages.domain_code, generation_run.domain_code, :defaultGeneratedDomain) AS domain_code,
                        COALESCE(NULLIF(generated.scenario_type, ''), metadata.check_type, :defaultCheckType) AS check_type,
                        COALESCE(NULLIF(generated.scenario_type, ''), metadata.check_type, :defaultCheckType) AS scenario_type,
                        COALESCE(metadata.version, :defaultGeneratedVersion) AS package_version,
                        COALESCE(generated.agent_name, latest.agent_name) AS agent_name,
                        COALESCE(generated.agent_level, latest.agent_level) AS agent_level,
                        NULL::text AS agent_group,
                        latest.environment,
                        latest.model_version_id,
                        COALESCE(metadata.agent_levels, '[]'::jsonb) AS agent_levels,
                        COALESCE(generated.tags, '[]'::jsonb) AS tags,
                        COALESCE(generated.risk_tags, '[]'::jsonb) AS risk_tags,
                        COALESCE(generated.checked_metrics, '[]'::jsonb) AS checked_metrics,
                        COALESCE(generated.negative_variants_count, 0)::integer AS negative_variants_count,
                        COALESCE(generated.edge_cases_count, 0)::integer AS edge_cases_count,
                        COALESCE(generated.duplicate_count, 0)::integer AS duplicate_count,
                        generated.duplicate_score,
                        COALESCE(metadata.stale_after_days, :defaultStaleAfterDays)::integer AS stale_after_days,
                        latest.run_id AS last_run_id,
                        latest.started_at AS last_run_at,
                        latest.status AS last_status,
                        latest.verdict AS last_verdict,
                        latest.score AS last_score,
                        COALESCE(stats.run_count, 0)::integer AS run_count,
                        COALESCE(stats.failed_count, 0)::integer AS failed_count
                    FROM agentops_generated_scenarios generated
                    LEFT JOIN agentops_scenario_generation_runs generation_run ON generation_run.id = generated.generation_run_id
                    LEFT JOIN agentops_package_scenarios package_scenario ON package_scenario.id = generated.package_scenario_id
                    LEFT JOIN agentops_scenario_packages packages ON packages.id = package_scenario.package_id
                    LEFT JOIN agentops_scenario_package_metadata metadata ON metadata.package_id = packages.id
                    LEFT JOIN LATERAL (
                        SELECT
                            runs.id AS run_id,
                            runs.agent_name,
                            runs.agent_level,
                            runs.environment,
                            runs.model_version_id,
                            runs.status,
                            COALESCE(run_scenarios.verdict, runs.verdict) AS verdict,
                            COALESCE(run_scenarios.score, runs.total_score) AS score,
                            COALESCE(runs.started_at, runs.created_at) AS started_at
                        FROM agentops_evaluation_run_scenarios run_scenarios
                        JOIN agentops_evaluation_runs runs ON runs.id = run_scenarios.run_id
                        WHERE generated.package_scenario_id IS NOT NULL
                          AND run_scenarios.scenario_id = generated.package_scenario_id
                          AND COALESCE(runs.started_at, runs.created_at) >= :periodStart
                          AND COALESCE(runs.started_at, runs.created_at) <= :periodEnd
                          AND (:projectId IS NULL OR runs.project_id = :projectId)
                          AND (:modelVersionId IS NULL OR runs.model_version_id = :modelVersionId)
                          AND (:environment IS NULL OR LOWER(runs.environment) = LOWER(:environment))
                        ORDER BY COALESCE(runs.completed_at, runs.started_at, runs.created_at) DESC
                        LIMIT 1
                    ) latest ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT
                            COUNT(*)::integer AS run_count,
                            COUNT(*) FILTER (
                                WHERE LOWER(COALESCE(run_scenarios.verdict, run_scenarios.status, runs.verdict, runs.status, '')) IN ('fail', 'failed', 'failure', 'error', 'rejected')
                            )::integer AS failed_count
                        FROM agentops_evaluation_run_scenarios run_scenarios
                        JOIN agentops_evaluation_runs runs ON runs.id = run_scenarios.run_id
                        WHERE generated.package_scenario_id IS NOT NULL
                          AND run_scenarios.scenario_id = generated.package_scenario_id
                          AND COALESCE(runs.started_at, runs.created_at) >= :periodStart
                          AND COALESCE(runs.started_at, runs.created_at) <= :periodEnd
                          AND (:projectId IS NULL OR runs.project_id = :projectId)
                          AND (:modelVersionId IS NULL OR runs.model_version_id = :modelVersionId)
                          AND (:environment IS NULL OR LOWER(runs.environment) = LOWER(:environment))
                    ) stats ON TRUE
                    WHERE COALESCE(generated.lifecycle_status, 'generated') <> 'archived'
                      AND (:projectId IS NULL OR generated.project_id = :projectId OR generated.project_id IS NULL)
                )
                SELECT *
                FROM (
                    SELECT * FROM package_rows
                    UNION ALL
                    SELECT * FROM generated_rows
                ) scenarios
                WHERE (:domain IS NULL OR LOWER(COALESCE(domain_code, '')) = LOWER(:domain))
                  AND (:checkType IS NULL OR LOWER(COALESCE(check_type, '')) = LOWER(:checkType))
                  AND (:version IS NULL OR LOWER(COALESCE(package_version, '')) = LOWER(:version))
                ORDER BY COALESCE(last_run_at, '1970-01-01'::timestamptz) DESC, scenario_name ASC
                LIMIT :limit
                """;

        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("periodStart", periodStart)
                .bind("periodEnd", periodEnd)
                .bind("defaultStaleAfterDays", defaults.staleAfterDays())
                .bind("defaultCheckType", defaults.checkType())
                .bind("defaultPackageVersion", defaults.packageVersion())
                .bind("defaultGeneratedVersion", defaults.generatedVersion())
                .bind("defaultGeneratedDomain", defaults.generatedDomain())
                .bind("limit", Math.max(1, limit));
        spec = bindNullable(spec, "projectId", query == null ? null : query.projectId(), UUID.class);
        spec = bindNullable(spec, "modelVersionId", query == null ? null : query.modelVersionId(), UUID.class);
        spec = bindNullableText(spec, "environment", query == null ? null : query.environment());
        spec = bindNullableText(spec, "domain", query == null ? null : query.domain());
        spec = bindNullableText(spec, "checkType", query == null ? null : query.checkType());
        spec = bindNullableText(spec, "version", query == null ? null : query.version());
        return spec.map(this::mapScenarioRow).all();
    }

    @Override
    public Flux<RunActivityRow> findRunActivity(ScenarioCoverageMatrixQuery query, OffsetDateTime periodStart, OffsetDateTime periodEnd, int limit) {
        String sql = """
                SELECT
                    runs.id AS run_id,
                    runs.agent_name,
                    runs.agent_level,
                    runs.environment,
                    runs.status,
                    runs.verdict,
                    COALESCE(runs.started_at, runs.created_at) AS started_at
                FROM agentops_evaluation_runs runs
                WHERE COALESCE(runs.started_at, runs.created_at) >= :periodStart
                  AND COALESCE(runs.started_at, runs.created_at) <= :periodEnd
                  AND (:projectId IS NULL OR runs.project_id = :projectId)
                  AND (:modelVersionId IS NULL OR runs.model_version_id = :modelVersionId)
                  AND (:environment IS NULL OR LOWER(runs.environment) = LOWER(:environment))
                ORDER BY COALESCE(runs.started_at, runs.created_at) DESC
                LIMIT :limit
                """;
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("periodStart", periodStart)
                .bind("periodEnd", periodEnd)
                .bind("limit", Math.max(1, limit));
        spec = bindNullable(spec, "projectId", query == null ? null : query.projectId(), UUID.class);
        spec = bindNullable(spec, "modelVersionId", query == null ? null : query.modelVersionId(), UUID.class);
        spec = bindNullableText(spec, "environment", query == null ? null : query.environment());
        return spec.map(this::mapRunActivityRow).all();
    }

    @Override
    public Flux<SnapshotRow> findDailySnapshots(ScenarioCoverageMatrixQuery query, LocalDate startDate, LocalDate endDate, int limit) {
        String sql = """
                SELECT
                    snapshots.snapshot_date,
                    COALESCE(SUM(snapshots.scenario_count), 0)::integer AS scenario_count,
                    ROUND(AVG(COALESCE(snapshots.coverage, 0)), 2) AS coverage,
                    COALESCE(SUM(snapshots.runs_count), 0)::integer AS runs_count,
                    COALESCE(SUM(snapshots.failed_count), 0)::integer AS failed_count
                FROM agentops_scenario_package_daily_snapshots snapshots
                JOIN agentops_scenario_packages packages ON packages.id = snapshots.package_id
                LEFT JOIN agentops_scenario_package_metadata metadata ON metadata.package_id = packages.id
                WHERE snapshots.snapshot_date >= :startDate
                  AND snapshots.snapshot_date <= :endDate
                  AND packages.is_active = TRUE
                  AND (:domain IS NULL OR LOWER(COALESCE(packages.domain_code, '')) = LOWER(:domain))
                  AND (:checkType IS NULL OR LOWER(COALESCE(metadata.check_type, '')) = LOWER(:checkType))
                  AND (:version IS NULL OR LOWER(COALESCE(metadata.version, '')) = LOWER(:version))
                GROUP BY snapshots.snapshot_date
                ORDER BY snapshots.snapshot_date ASC
                LIMIT :limit
                """;
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("startDate", startDate)
                .bind("endDate", endDate)
                .bind("limit", Math.max(1, limit));
        spec = bindNullableText(spec, "domain", query == null ? null : query.domain());
        spec = bindNullableText(spec, "checkType", query == null ? null : query.checkType());
        spec = bindNullableText(spec, "version", query == null ? null : query.version());
        return spec.map(this::mapSnapshotRow).all();
    }

    @Override
    public Flux<DetailedSnapshotRow> findDetailedDailySnapshots(ScenarioCoverageMatrixQuery query, LocalDate startDate, LocalDate endDate, int limit) {
        String sql = """
                SELECT
                    snapshots.snapshot_date,
                    snapshots.agent_name,
                    snapshots.agent_level,
                    snapshots.dimension_key,
                    COALESCE(SUM(snapshots.scenario_count), 0)::integer AS scenario_count,
                    ROUND(AVG(COALESCE(snapshots.coverage, 0)), 2) AS coverage,
                    COALESCE(SUM(snapshots.runs_count), 0)::integer AS runs_count,
                    COALESCE(SUM(snapshots.failed_count), 0)::integer AS failed_count
                FROM agentops_scenario_coverage_daily_snapshots snapshots
                WHERE snapshots.snapshot_date >= :startDate
                  AND snapshots.snapshot_date <= :endDate
                  AND (:projectId IS NULL OR snapshots.project_id = :projectId)
                  AND (:modelVersionId IS NULL OR snapshots.model_version_id = :modelVersionId)
                  AND (:environment IS NULL OR LOWER(COALESCE(snapshots.environment, '')) = LOWER(:environment))
                  AND (:version IS NULL OR LOWER(COALESCE(snapshots.version, '')) = LOWER(:version))
                  AND (:agentLevel IS NULL OR LOWER(COALESCE(snapshots.agent_level, '')) = LOWER(:agentLevel))
                  AND (:agentName IS NULL OR LOWER(COALESCE(snapshots.agent_name, '')) LIKE LOWER(CONCAT('%', :agentName, '%')))
                GROUP BY snapshots.snapshot_date, snapshots.agent_name, snapshots.agent_level, snapshots.dimension_key
                ORDER BY snapshots.snapshot_date ASC, snapshots.agent_level ASC, snapshots.agent_name ASC, snapshots.dimension_key ASC
                LIMIT :limit
                """;
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("startDate", startDate)
                .bind("endDate", endDate)
                .bind("limit", Math.max(1, limit));
        spec = bindNullable(spec, "projectId", query == null ? null : query.projectId(), UUID.class);
        spec = bindNullable(spec, "modelVersionId", query == null ? null : query.modelVersionId(), UUID.class);
        spec = bindNullableText(spec, "environment", query == null ? null : query.environment());
        spec = bindNullableText(spec, "version", query == null ? null : query.version());
        spec = bindNullableText(spec, "agentLevel", query == null ? null : query.agentLevel());
        spec = bindNullableText(spec, "agentName", query == null ? null : query.agentName());
        return spec.map(this::mapDetailedSnapshotRow).all();
    }

    private ScenarioRow mapScenarioRow(Row row, RowMetadata metadata) {
        return new ScenarioRow(
                row.get("scenario_id", UUID.class),
                row.get("source_type", String.class),
                row.get("package_id", UUID.class),
                row.get("generated_scenario_id", UUID.class),
                row.get("package_code", String.class),
                row.get("package_name", String.class),
                row.get("scenario_code", String.class),
                row.get("scenario_name", String.class),
                row.get("description", String.class),
                row.get("domain_code", String.class),
                row.get("check_type", String.class),
                row.get("scenario_type", String.class),
                row.get("package_version", String.class),
                row.get("agent_name", String.class),
                row.get("agent_level", String.class),
                row.get("agent_group", String.class),
                row.get("environment", String.class),
                row.get("model_version_id", UUID.class),
                row.get("agent_levels", Json.class),
                row.get("tags", Json.class),
                row.get("risk_tags", Json.class),
                row.get("checked_metrics", Json.class),
                integer(row, "negative_variants_count"),
                integer(row, "edge_cases_count"),
                integer(row, "duplicate_count"),
                row.get("duplicate_score", BigDecimal.class),
                integer(row, "stale_after_days"),
                row.get("last_run_id", UUID.class),
                row.get("last_run_at", OffsetDateTime.class),
                row.get("last_status", String.class),
                row.get("last_verdict", String.class),
                row.get("last_score", BigDecimal.class),
                integer(row, "run_count"),
                integer(row, "failed_count")
        );
    }

    private RunActivityRow mapRunActivityRow(Row row, RowMetadata metadata) {
        return new RunActivityRow(
                row.get("run_id", UUID.class),
                row.get("agent_name", String.class),
                row.get("agent_level", String.class),
                row.get("environment", String.class),
                row.get("status", String.class),
                row.get("verdict", String.class),
                row.get("started_at", OffsetDateTime.class)
        );
    }

    private SnapshotRow mapSnapshotRow(Row row, RowMetadata metadata) {
        return new SnapshotRow(
                row.get("snapshot_date", LocalDate.class),
                integer(row, "scenario_count"),
                row.get("coverage", BigDecimal.class),
                integer(row, "runs_count"),
                integer(row, "failed_count")
        );
    }

    private DetailedSnapshotRow mapDetailedSnapshotRow(Row row, RowMetadata metadata) {
        return new DetailedSnapshotRow(
                row.get("snapshot_date", LocalDate.class),
                row.get("agent_name", String.class),
                row.get("agent_level", String.class),
                row.get("dimension_key", String.class),
                integer(row, "scenario_count"),
                row.get("coverage", BigDecimal.class),
                integer(row, "runs_count"),
                integer(row, "failed_count")
        );
    }

    private int integer(Row row, String column) {
        Integer value = row.get(column, Integer.class);
        return value == null ? 0 : value;
    }

    private DatabaseClient.GenericExecuteSpec bindNullableText(DatabaseClient.GenericExecuteSpec spec, String name, String value) {
        if (value == null || value.isBlank()) {
            return spec.bindNull(name, String.class);
        }
        return spec.bind(name, value.trim());
    }

    private <T> DatabaseClient.GenericExecuteSpec bindNullable(DatabaseClient.GenericExecuteSpec spec, String name, T value, Class<T> type) {
        if (value == null) {
            return spec.bindNull(name, type);
        }
        return spec.bind(name, value);
    }
}
