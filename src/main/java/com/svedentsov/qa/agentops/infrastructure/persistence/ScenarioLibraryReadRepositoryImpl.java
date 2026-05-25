package com.svedentsov.qa.agentops.infrastructure.persistence;

import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.ScenarioLibraryReadRepository;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

@Repository
public class ScenarioLibraryReadRepositoryImpl implements ScenarioLibraryReadRepository {

    private final DatabaseClient databaseClient;

    public ScenarioLibraryReadRepositoryImpl(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    @Override
    public Flux<PackageRow> findPackages(Query query) {
        String sql = """
                SELECT *
                FROM (
                    SELECT
                        packages.id,
                        packages.code,
                        packages.name,
                        packages.description,
                        packages.domain_code,
                        packages.icon,
                        packages.color,
                        COALESCE(metadata.check_type, 'functional') AS check_type,
                        metadata.agent_type AS agent_type,
                        COALESCE(metadata.owner, 'AgentOps') AS owner,
                        COALESCE(metadata.lifecycle_status, 'draft') AS lifecycle_status,
                        COALESCE(metadata.approval_status, 'draft') AS approval_status,
                        COALESCE(metadata.version, 'v1.0.0') AS version,
                        metadata.baseline_run_id,
                        metadata.baseline_scorecard_id,
                        COALESCE(metadata.dataset_refs, '[]'::jsonb) AS dataset_refs,
                        COALESCE(metadata.tags, '[]'::jsonb) AS tags,
                        CASE
                            WHEN metadata.agent_levels IS NOT NULL AND metadata.agent_levels <> '[]'::jsonb THEN metadata.agent_levels
                            ELSE COALESCE(level_stats.agent_levels, '[]'::jsonb)
                        END AS agent_levels,
                        metadata.quality_gate_profile_code,
                        COALESCE(metadata.attention_policy, '{}'::jsonb) AS attention_policy,
                        COALESCE(metadata.review_sla_hours, 72)::integer AS review_sla_hours,
                        COALESCE(metadata.stale_after_days, 14)::integer AS stale_after_days,
                        metadata.approval_reason_code,
                        COALESCE(metadata.quality_gate_proposal, '{}'::jsonb) AS quality_gate_proposal,
                        metadata.approval_requested_by,
                        metadata.approval_requested_at,
                        metadata.approved_by,
                        metadata.approved_at,
                        COALESCE(scenario_stats.scenario_count, 0)::integer AS scenario_count,
                        COALESCE(period_stats.executed_scenario_count, 0)::integer AS executed_scenario_count_30d,
                        COALESCE(period_stats.runs_30d, 0)::integer AS runs_30d,
                        COALESCE(period_stats.passed_30d, 0)::integer AS passed_30d,
                        COALESCE(period_stats.failed_30d, 0)::integer AS failed_30d,
                        period_stats.average_score_30d,
                        COALESCE(previous_stats.previous_executed_scenario_count, 0)::integer AS previous_executed_scenario_count_30d,
                        COALESCE(previous_stats.previous_runs_30d, 0)::integer AS previous_runs_30d,
                        COALESCE(previous_stats.previous_failed_30d, 0)::integer AS previous_failed_30d,
                        previous_stats.previous_average_score_30d,
                        latest_run.run_id AS last_run_id,
                        latest_run.scorecard_id AS last_scorecard_id,
                        latest_run.status AS last_run_status,
                        latest_run.verdict AS last_verdict,
                        latest_run.total_score AS last_score,
                        latest_run.started_at AS last_run_at,
                        latest_run.agent_name AS last_agent_name,
                        latest_run.agent_level AS last_agent_level,
                        latest_run.environment AS last_environment,
                        latest_run.model_name AS last_model_name
                    FROM agentops_scenario_packages packages
                    LEFT JOIN agentops_scenario_package_metadata metadata
                        ON metadata.package_id = packages.id
                    LEFT JOIN LATERAL (
                        SELECT COUNT(*) AS scenario_count
                        FROM agentops_package_scenarios scenarios
                        WHERE scenarios.package_id = packages.id
                          AND scenarios.is_active = TRUE
                    ) scenario_stats ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT COALESCE(jsonb_agg(level_value ORDER BY level_value), '[]'::jsonb) AS agent_levels
                        FROM (
                            SELECT DISTINCT runs.agent_level AS level_value
                            FROM agentops_evaluation_runs runs
                            WHERE runs.package_id = packages.id
                              AND runs.agent_level IS NOT NULL
                              AND BTRIM(runs.agent_level) <> ''
                              AND (:projectId IS NULL OR runs.project_id = :projectId)
                              AND (:modelVersionId IS NULL OR runs.model_version_id = :modelVersionId)
                              AND (:environment IS NULL OR LOWER(runs.environment) = LOWER(:environment))
                        ) levels
                    ) level_stats ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT
                            runs.id AS run_id,
                            COALESCE(runs.scorecard_id, scorecards.id) AS scorecard_id,
                            runs.status,
                            COALESCE(runs.verdict, scorecards.verdict) AS verdict,
                            COALESCE(runs.total_score, scorecards.total_score) AS total_score,
                            COALESCE(runs.started_at, runs.created_at, scorecards.calculated_at) AS started_at,
                            runs.agent_name,
                            runs.agent_level,
                            runs.environment,
                            runs.model_name
                        FROM agentops_evaluation_runs runs
                        LEFT JOIN agentops_scorecards scorecards
                            ON scorecards.id = runs.scorecard_id
                        WHERE runs.package_id = packages.id
                          AND (:projectId IS NULL OR runs.project_id = :projectId)
                          AND (:modelVersionId IS NULL OR runs.model_version_id = :modelVersionId)
                          AND (:environment IS NULL OR LOWER(runs.environment) = LOWER(:environment))
                        ORDER BY COALESCE(runs.started_at, runs.created_at) DESC NULLS LAST
                        LIMIT 1
                    ) latest_run ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT
                            COUNT(DISTINCT runs.id) AS runs_30d,
                            COUNT(DISTINCT run_scenarios.scenario_id) AS executed_scenario_count,
                            COUNT(*) FILTER (
                                WHERE LOWER(COALESCE(run_scenarios.verdict, run_scenarios.status, runs.verdict, runs.status, '')) IN ('pass', 'passed', 'success', 'succeeded', 'approved')
                            ) AS passed_30d,
                            COUNT(*) FILTER (
                                WHERE LOWER(COALESCE(run_scenarios.verdict, run_scenarios.status, runs.verdict, runs.status, '')) IN ('fail', 'failed', 'error')
                            ) AS failed_30d,
                            AVG(COALESCE(runs.total_score, scorecards.total_score)) AS average_score_30d
                        FROM agentops_evaluation_runs runs
                        LEFT JOIN agentops_scorecards scorecards
                            ON scorecards.id = runs.scorecard_id
                        LEFT JOIN agentops_evaluation_run_scenarios run_scenarios
                            ON run_scenarios.run_id = runs.id
                        WHERE runs.package_id = packages.id
                          AND COALESCE(runs.started_at, runs.created_at) >= NOW() - INTERVAL '30 days'
                          AND (:projectId IS NULL OR runs.project_id = :projectId)
                          AND (:modelVersionId IS NULL OR runs.model_version_id = :modelVersionId)
                          AND (:environment IS NULL OR LOWER(runs.environment) = LOWER(:environment))
                    ) period_stats ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT
                            COUNT(DISTINCT runs.id) AS previous_runs_30d,
                            COUNT(DISTINCT run_scenarios.scenario_id) AS previous_executed_scenario_count,
                            COUNT(*) FILTER (
                                WHERE LOWER(COALESCE(run_scenarios.verdict, run_scenarios.status, runs.verdict, runs.status, '')) IN ('fail', 'failed', 'error')
                            ) AS previous_failed_30d,
                            AVG(COALESCE(runs.total_score, scorecards.total_score)) AS previous_average_score_30d
                        FROM agentops_evaluation_runs runs
                        LEFT JOIN agentops_scorecards scorecards
                            ON scorecards.id = runs.scorecard_id
                        LEFT JOIN agentops_evaluation_run_scenarios run_scenarios
                            ON run_scenarios.run_id = runs.id
                        WHERE runs.package_id = packages.id
                          AND COALESCE(runs.started_at, runs.created_at) >= NOW() - INTERVAL '60 days'
                          AND COALESCE(runs.started_at, runs.created_at) < NOW() - INTERVAL '30 days'
                          AND (:projectId IS NULL OR runs.project_id = :projectId)
                          AND (:modelVersionId IS NULL OR runs.model_version_id = :modelVersionId)
                          AND (:environment IS NULL OR LOWER(runs.environment) = LOWER(:environment))
                    ) previous_stats ON TRUE
                    WHERE packages.is_active = TRUE
                      AND (:queryText IS NULL OR LOWER(packages.name) LIKE LOWER(CONCAT('%', :queryText, '%'))
                           OR LOWER(packages.code) LIKE LOWER(CONCAT('%', :queryText, '%'))
                           OR LOWER(COALESCE(packages.description, '')) LIKE LOWER(CONCAT('%', :queryText, '%')))
                      AND (:agentType IS NULL OR LOWER(metadata.agent_type) = LOWER(:agentType))
                      AND (:domain IS NULL OR LOWER(packages.domain_code) = LOWER(:domain))
                      AND (:checkType IS NULL OR LOWER(COALESCE(metadata.check_type, 'functional')) = LOWER(:checkType))
                      AND (:status IS NULL OR LOWER(COALESCE(metadata.lifecycle_status, 'draft')) = LOWER(:status)
                           OR LOWER(COALESCE(metadata.approval_status, 'draft')) = LOWER(:status))
                      AND (:owner IS NULL OR LOWER(COALESCE(metadata.owner, 'AgentOps')) LIKE LOWER(CONCAT('%', :owner, '%')))
                      AND (:agentLevel IS NULL OR EXISTS (
                          SELECT 1
                          FROM agentops_evaluation_runs level_runs
                          WHERE level_runs.package_id = packages.id
                            AND LOWER(COALESCE(level_runs.agent_level, '')) = LOWER(:agentLevel)
                      ) OR EXISTS (
                          SELECT 1
                          FROM jsonb_array_elements_text(COALESCE(metadata.agent_levels, '[]'::jsonb)) AS metadata_levels(level_value)
                          WHERE LOWER(metadata_levels.level_value) = LOWER(:agentLevel)
                      ))
                ) rows
                ORDER BY
                    CASE WHEN :sort = 'name' AND :direction = 'asc' THEN LOWER(rows.name) END ASC NULLS LAST,
                    CASE WHEN :sort = 'name' AND :direction = 'desc' THEN LOWER(rows.name) END DESC NULLS LAST,
                    CASE WHEN :sort = 'scenarioCount' AND :direction = 'asc' THEN rows.scenario_count END ASC NULLS LAST,
                    CASE WHEN :sort = 'scenarioCount' AND :direction = 'desc' THEN rows.scenario_count END DESC NULLS LAST,
                    CASE WHEN :sort = 'coverage' AND :direction = 'asc' THEN
                        CASE WHEN rows.scenario_count > 0
                            THEN (rows.executed_scenario_count_30d::numeric / rows.scenario_count::numeric)
                            ELSE 0
                        END
                    END ASC NULLS LAST,
                    CASE WHEN :sort = 'coverage' AND :direction = 'desc' THEN
                        CASE WHEN rows.scenario_count > 0
                            THEN (rows.executed_scenario_count_30d::numeric / rows.scenario_count::numeric)
                            ELSE 0
                        END
                    END DESC NULLS LAST,
                    CASE WHEN :sort = 'score' AND :direction = 'asc' THEN COALESCE(rows.average_score_30d, rows.last_score) END ASC NULLS LAST,
                    CASE WHEN :sort = 'score' AND :direction = 'desc' THEN COALESCE(rows.average_score_30d, rows.last_score) END DESC NULLS LAST,
                    CASE WHEN :sort = 'latestRunAt' AND :direction = 'asc' THEN rows.last_run_at END ASC NULLS LAST,
                    CASE WHEN :sort = 'latestRunAt' AND :direction = 'desc' THEN rows.last_run_at END DESC NULLS LAST,
                    CASE WHEN :sort = 'status' AND :direction = 'asc' THEN LOWER(COALESCE(rows.approval_status, rows.lifecycle_status)) END ASC NULLS LAST,
                    CASE WHEN :sort = 'status' AND :direction = 'desc' THEN LOWER(COALESCE(rows.approval_status, rows.lifecycle_status)) END DESC NULLS LAST,
                    CASE WHEN rows.last_run_at IS NULL THEN 1 ELSE 0 END,
                    rows.last_run_at DESC NULLS LAST,
                    rows.name ASC
                LIMIT :limit OFFSET :offset
                """;
        DatabaseClient.GenericExecuteSpec spec = bindQuery(databaseClient.sql(sql), query);
        return spec.map((row, metadata) -> mapPackageRow(row)).all();
    }

    @Override
    public Mono<PackageRow> findPackage(UUID packageId) {
        String sql = """
                SELECT *
                FROM (
                    SELECT
                        packages.id,
                        packages.code,
                        packages.name,
                        packages.description,
                        packages.domain_code,
                        packages.icon,
                        packages.color,
                        COALESCE(metadata.check_type, 'functional') AS check_type,
                        metadata.agent_type AS agent_type,
                        COALESCE(metadata.owner, 'AgentOps') AS owner,
                        COALESCE(metadata.lifecycle_status, 'draft') AS lifecycle_status,
                        COALESCE(metadata.approval_status, 'draft') AS approval_status,
                        COALESCE(metadata.version, 'v1.0.0') AS version,
                        metadata.baseline_run_id,
                        metadata.baseline_scorecard_id,
                        COALESCE(metadata.dataset_refs, '[]'::jsonb) AS dataset_refs,
                        COALESCE(metadata.tags, '[]'::jsonb) AS tags,
                        CASE
                            WHEN metadata.agent_levels IS NOT NULL AND metadata.agent_levels <> '[]'::jsonb THEN metadata.agent_levels
                            ELSE COALESCE(level_stats.agent_levels, '[]'::jsonb)
                        END AS agent_levels,
                        metadata.quality_gate_profile_code,
                        COALESCE(metadata.attention_policy, '{}'::jsonb) AS attention_policy,
                        COALESCE(metadata.review_sla_hours, 72)::integer AS review_sla_hours,
                        COALESCE(metadata.stale_after_days, 14)::integer AS stale_after_days,
                        metadata.approval_reason_code,
                        COALESCE(metadata.quality_gate_proposal, '{}'::jsonb) AS quality_gate_proposal,
                        metadata.approval_requested_by,
                        metadata.approval_requested_at,
                        metadata.approved_by,
                        metadata.approved_at,
                        COALESCE(scenario_stats.scenario_count, 0)::integer AS scenario_count,
                        COALESCE(period_stats.executed_scenario_count, 0)::integer AS executed_scenario_count_30d,
                        COALESCE(period_stats.runs_30d, 0)::integer AS runs_30d,
                        COALESCE(period_stats.passed_30d, 0)::integer AS passed_30d,
                        COALESCE(period_stats.failed_30d, 0)::integer AS failed_30d,
                        period_stats.average_score_30d,
                        COALESCE(previous_stats.previous_executed_scenario_count, 0)::integer AS previous_executed_scenario_count_30d,
                        COALESCE(previous_stats.previous_runs_30d, 0)::integer AS previous_runs_30d,
                        COALESCE(previous_stats.previous_failed_30d, 0)::integer AS previous_failed_30d,
                        previous_stats.previous_average_score_30d,
                        latest_run.run_id AS last_run_id,
                        latest_run.scorecard_id AS last_scorecard_id,
                        latest_run.status AS last_run_status,
                        latest_run.verdict AS last_verdict,
                        latest_run.total_score AS last_score,
                        latest_run.started_at AS last_run_at,
                        latest_run.agent_name AS last_agent_name,
                        latest_run.agent_level AS last_agent_level,
                        latest_run.environment AS last_environment,
                        latest_run.model_name AS last_model_name
                    FROM agentops_scenario_packages packages
                    LEFT JOIN agentops_scenario_package_metadata metadata
                        ON metadata.package_id = packages.id
                    LEFT JOIN LATERAL (
                        SELECT COUNT(*) AS scenario_count
                        FROM agentops_package_scenarios scenarios
                        WHERE scenarios.package_id = packages.id
                          AND scenarios.is_active = TRUE
                    ) scenario_stats ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT COALESCE(jsonb_agg(level_value ORDER BY level_value), '[]'::jsonb) AS agent_levels
                        FROM (
                            SELECT DISTINCT runs.agent_level AS level_value
                            FROM agentops_evaluation_runs runs
                            WHERE runs.package_id = packages.id
                              AND runs.agent_level IS NOT NULL
                              AND BTRIM(runs.agent_level) <> ''
                        ) levels
                    ) level_stats ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT
                            runs.id AS run_id,
                            COALESCE(runs.scorecard_id, scorecards.id) AS scorecard_id,
                            runs.status,
                            COALESCE(runs.verdict, scorecards.verdict) AS verdict,
                            COALESCE(runs.total_score, scorecards.total_score) AS total_score,
                            COALESCE(runs.started_at, runs.created_at, scorecards.calculated_at) AS started_at,
                            runs.agent_name,
                            runs.agent_level,
                            runs.environment,
                            runs.model_name
                        FROM agentops_evaluation_runs runs
                        LEFT JOIN agentops_scorecards scorecards
                            ON scorecards.id = runs.scorecard_id
                        WHERE runs.package_id = packages.id
                        ORDER BY COALESCE(runs.started_at, runs.created_at) DESC NULLS LAST
                        LIMIT 1
                    ) latest_run ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT
                            COUNT(DISTINCT runs.id) AS runs_30d,
                            COUNT(DISTINCT run_scenarios.scenario_id) AS executed_scenario_count,
                            COUNT(*) FILTER (
                                WHERE LOWER(COALESCE(run_scenarios.verdict, run_scenarios.status, runs.verdict, runs.status, '')) IN ('pass', 'passed', 'success', 'succeeded', 'approved')
                            ) AS passed_30d,
                            COUNT(*) FILTER (
                                WHERE LOWER(COALESCE(run_scenarios.verdict, run_scenarios.status, runs.verdict, runs.status, '')) IN ('fail', 'failed', 'error')
                            ) AS failed_30d,
                            AVG(COALESCE(runs.total_score, scorecards.total_score)) AS average_score_30d
                        FROM agentops_evaluation_runs runs
                        LEFT JOIN agentops_scorecards scorecards
                            ON scorecards.id = runs.scorecard_id
                        LEFT JOIN agentops_evaluation_run_scenarios run_scenarios
                            ON run_scenarios.run_id = runs.id
                        WHERE runs.package_id = packages.id
                          AND COALESCE(runs.started_at, runs.created_at) >= NOW() - INTERVAL '30 days'
                    ) period_stats ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT
                            COUNT(DISTINCT runs.id) AS previous_runs_30d,
                            COUNT(DISTINCT run_scenarios.scenario_id) AS previous_executed_scenario_count,
                            COUNT(*) FILTER (
                                WHERE LOWER(COALESCE(run_scenarios.verdict, run_scenarios.status, runs.verdict, runs.status, '')) IN ('fail', 'failed', 'error')
                            ) AS previous_failed_30d,
                            AVG(COALESCE(runs.total_score, scorecards.total_score)) AS previous_average_score_30d
                        FROM agentops_evaluation_runs runs
                        LEFT JOIN agentops_scorecards scorecards
                            ON scorecards.id = runs.scorecard_id
                        LEFT JOIN agentops_evaluation_run_scenarios run_scenarios
                            ON run_scenarios.run_id = runs.id
                        WHERE runs.package_id = packages.id
                          AND COALESCE(runs.started_at, runs.created_at) >= NOW() - INTERVAL '60 days'
                          AND COALESCE(runs.started_at, runs.created_at) < NOW() - INTERVAL '30 days'
                    ) previous_stats ON TRUE
                    WHERE packages.id = :packageId
                ) rows
                """;
        return databaseClient.sql(sql)
                .bind("packageId", packageId)
                .map((row, metadata) -> mapPackageRow(row))
                .one();
    }

    @Override
    public Flux<ScenarioRow> findScenarios(UUID packageId) {
        String sql = """
                SELECT
                    scenarios.id,
                    scenarios.code,
                    scenarios.name,
                    scenarios.description,
                    scenarios.locale,
                    scenarios.risk_tags,
                    latest.status AS last_status,
                    latest.score AS last_score,
                    latest.verdict AS last_verdict,
                    latest.risk_level,
                    latest.updated_at AS last_run_at,
                    latest.run_id AS last_run_id,
                    COALESCE(stats.run_count_30d, 0)::integer AS run_count_30d,
                    COALESCE(stats.failed_count_30d, 0)::integer AS failed_count_30d,
                    CASE
                        WHEN COALESCE(stats.run_count_30d, 0) = 0 THEN NULL
                        ELSE (stats.failed_count_30d::numeric / stats.run_count_30d::numeric) * 100
                    END AS failure_rate_30d
                FROM agentops_package_scenarios scenarios
                LEFT JOIN LATERAL (
                    SELECT run_scenarios.run_id,
                           run_scenarios.status,
                           run_scenarios.score,
                           run_scenarios.verdict,
                           run_scenarios.risk_level,
                           run_scenarios.updated_at
                    FROM agentops_evaluation_run_scenarios run_scenarios
                    JOIN agentops_evaluation_runs runs
                        ON runs.id = run_scenarios.run_id
                    WHERE run_scenarios.scenario_id = scenarios.id
                      AND runs.package_id = scenarios.package_id
                    ORDER BY run_scenarios.updated_at DESC NULLS LAST
                    LIMIT 1
                ) latest ON TRUE
                LEFT JOIN LATERAL (
                    SELECT
                        COUNT(*) AS run_count_30d,
                        COUNT(*) FILTER (
                            WHERE LOWER(COALESCE(run_scenarios.verdict, run_scenarios.status, '')) IN ('fail', 'failed', 'error')
                        ) AS failed_count_30d
                    FROM agentops_evaluation_run_scenarios run_scenarios
                    JOIN agentops_evaluation_runs runs
                        ON runs.id = run_scenarios.run_id
                    WHERE run_scenarios.scenario_id = scenarios.id
                      AND runs.package_id = scenarios.package_id
                      AND COALESCE(runs.started_at, runs.created_at, run_scenarios.updated_at) >= NOW() - INTERVAL '30 days'
                ) stats ON TRUE
                WHERE scenarios.package_id = :packageId
                  AND scenarios.is_active = TRUE
                ORDER BY scenarios.sort_order ASC, scenarios.name ASC
                """;
        return databaseClient.sql(sql)
                .bind("packageId", packageId)
                .map((row, metadata) -> new ScenarioRow(
                        row.get("id", UUID.class),
                        row.get("code", String.class),
                        row.get("name", String.class),
                        row.get("description", String.class),
                        row.get("locale", String.class),
                        row.get("risk_tags", Json.class),
                        row.get("last_status", String.class),
                        row.get("last_score", BigDecimal.class),
                        row.get("last_verdict", String.class),
                        row.get("risk_level", String.class),
                        row.get("last_run_at", OffsetDateTime.class),
                        row.get("last_run_id", UUID.class),
                        integer(row, "run_count_30d"),
                        integer(row, "failed_count_30d"),
                        row.get("failure_rate_30d", BigDecimal.class)
                ))
                .all();
    }

    @Override
    public Flux<TrendPoint> findTrend(UUID packageId, int days) {
        String sql = """
                SELECT
                    DATE_TRUNC('day', COALESCE(runs.started_at, runs.created_at))::date AS bucket_date,
                    AVG(COALESCE(runs.total_score, scorecards.total_score)) AS average_score,
                    AVG(CASE
                        WHEN LOWER(COALESCE(runs.verdict, scorecards.verdict, runs.status, '')) IN ('pass', 'passed', 'success', 'succeeded', 'approved') THEN 1.0
                        WHEN LOWER(COALESCE(runs.verdict, scorecards.verdict, runs.status, '')) IN ('fail', 'failed', 'error') THEN 0.0
                        ELSE NULL
                    END) * 100 AS pass_rate,
                    COUNT(*)::integer AS run_count
                FROM agentops_evaluation_runs runs
                LEFT JOIN agentops_scorecards scorecards
                    ON scorecards.id = runs.scorecard_id
                WHERE runs.package_id = :packageId
                  AND COALESCE(runs.started_at, runs.created_at) >= NOW() - (:days * INTERVAL '1 day')
                GROUP BY bucket_date
                ORDER BY bucket_date ASC
                """;
        return databaseClient.sql(sql)
                .bind("packageId", packageId)
                .bind("days", Math.max(days, 1))
                .map((row, metadata) -> new TrendPoint(
                        row.get("bucket_date", LocalDate.class),
                        row.get("average_score", BigDecimal.class),
                        row.get("pass_rate", BigDecimal.class),
                        row.get("run_count", Integer.class) == null ? 0 : row.get("run_count", Integer.class)
                ))
                .all();
    }

    @Override
    public Flux<ScoreBucket> findScoreDistribution(UUID packageId, int days) {
        String sql = """
                WITH scored AS (
                    SELECT COALESCE(runs.total_score, scorecards.total_score) AS score
                    FROM agentops_evaluation_runs runs
                    LEFT JOIN agentops_scorecards scorecards
                        ON scorecards.id = runs.scorecard_id
                    WHERE runs.package_id = :packageId
                      AND COALESCE(runs.started_at, runs.created_at) >= NOW() - (:days * INTERVAL '1 day')
                      AND COALESCE(runs.total_score, scorecards.total_score) IS NOT NULL
                )
                SELECT
                    CASE
                        WHEN score >= 90 THEN 'excellent'
                        WHEN score >= 75 THEN 'good'
                        WHEN score >= 50 THEN 'warning'
                        ELSE 'fail'
                    END AS bucket_code,
                    CASE
                        WHEN score >= 90 THEN 'Отлично (>=90)'
                        WHEN score >= 75 THEN 'Хорошо (75-89)'
                        WHEN score >= 50 THEN 'Удовлетворительно (50-74)'
                        ELSE 'Плохо (<50)'
                    END AS bucket_label,
                    CASE
                        WHEN score >= 90 THEN '#2563eb'
                        WHEN score >= 75 THEN '#16a34a'
                        WHEN score >= 50 THEN '#f59e0b'
                        ELSE '#ef4444'
                    END AS bucket_color,
                    COUNT(*)::integer AS bucket_count
                FROM scored
                GROUP BY bucket_code, bucket_label, bucket_color
                ORDER BY MIN(score) DESC
                """;
        return databaseClient.sql(sql)
                .bind("packageId", packageId)
                .bind("days", Math.max(days, 1))
                .map((row, metadata) -> new ScoreBucket(
                        row.get("bucket_code", String.class),
                        row.get("bucket_label", String.class),
                        row.get("bucket_color", String.class),
                        row.get("bucket_count", Integer.class) == null ? 0 : row.get("bucket_count", Integer.class)
                ))
                .all();
    }

    @Override
    public Flux<RecentFailure> findRecentFailures(UUID packageId, int limit) {
        String sql = """
                SELECT
                    run_scenarios.id AS run_scenario_id,
                    run_scenarios.run_id,
                    scenarios.code AS scenario_code,
                    scenarios.name AS scenario_name,
                    run_scenarios.score,
                    run_scenarios.verdict,
                    run_scenarios.risk_level,
                    COALESCE(
                        NULLIF(run_scenarios.metadata->>'errorMessage', ''),
                        NULLIF(run_scenarios.metadata->>'summary', ''),
                        NULLIF(run_scenarios.metadata->>'reason', ''),
                        'Сценарий требует внимания'
                    ) AS message,
                    COALESCE(run_scenarios.updated_at, runs.completed_at, runs.started_at, runs.created_at) AS occurred_at
                FROM agentops_evaluation_run_scenarios run_scenarios
                JOIN agentops_evaluation_runs runs
                    ON runs.id = run_scenarios.run_id
                JOIN agentops_package_scenarios scenarios
                    ON scenarios.id = run_scenarios.scenario_id
                WHERE runs.package_id = :packageId
                  AND (
                    LOWER(COALESCE(run_scenarios.status, '')) = 'failed'
                    OR LOWER(COALESCE(run_scenarios.verdict, '')) IN ('fail', 'failed', 'warn')
                    OR run_scenarios.score < 70
                  )
                ORDER BY occurred_at DESC NULLS LAST
                LIMIT :limit
                """;
        return databaseClient.sql(sql)
                .bind("packageId", packageId)
                .bind("limit", Math.max(limit, 1))
                .map((row, metadata) -> new RecentFailure(
                        row.get("run_scenario_id", UUID.class),
                        row.get("run_id", UUID.class),
                        row.get("scenario_code", String.class),
                        row.get("scenario_name", String.class),
                        row.get("score", BigDecimal.class),
                        row.get("verdict", String.class),
                        row.get("risk_level", String.class),
                        row.get("message", String.class),
                        row.get("occurred_at", OffsetDateTime.class)
                ))
                .all();
    }

    @Override
    public Mono<BaselineSnapshot> findBaseline(UUID packageId, UUID baselineRunId, UUID baselineScorecardId) {
        String sql = """
                SELECT
                    runs.id AS run_id,
                    COALESCE(scorecards.id, runs.scorecard_id) AS scorecard_id,
                    COALESCE(metadata.version, 'baseline') AS version,
                    COALESCE(runs.total_score, scorecards.total_score) AS score,
                    COALESCE(runs.verdict, scorecards.verdict) AS verdict,
                    COALESCE(runs.completed_at, runs.started_at, scorecards.calculated_at, runs.created_at) AS created_at
                FROM agentops_evaluation_runs runs
                LEFT JOIN agentops_scorecards scorecards
                    ON scorecards.id = runs.scorecard_id
                    OR scorecards.id = :baselineScorecardId
                LEFT JOIN agentops_scenario_package_metadata metadata
                    ON metadata.package_id = runs.package_id
                WHERE runs.package_id = :packageId
                  AND (
                    (:baselineRunId IS NOT NULL AND runs.id = :baselineRunId)
                    OR (:baselineScorecardId IS NOT NULL AND scorecards.id = :baselineScorecardId)
                  )
                ORDER BY created_at DESC NULLS LAST
                LIMIT 1
                """;
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("packageId", packageId);
        spec = bindNullable(spec, "baselineRunId", baselineRunId, UUID.class);
        spec = bindNullable(spec, "baselineScorecardId", baselineScorecardId, UUID.class);
        return spec.map((row, metadata) -> new BaselineSnapshot(
                        row.get("run_id", UUID.class),
                        row.get("scorecard_id", UUID.class),
                        row.get("version", String.class),
                        row.get("score", BigDecimal.class),
                        row.get("verdict", String.class),
                        row.get("created_at", OffsetDateTime.class)
                ))
                .one();
    }

    @Override
    public Flux<ComparablePackageRow> findComparablePackages(UUID packageId, int limit) {
        String sql = """
                WITH selected_package AS (
                    SELECT domain_code
                    FROM agentops_scenario_packages
                    WHERE id = :packageId
                )
                SELECT
                    packages.id,
                    packages.name,
                    packages.domain_code,
                    COALESCE(metadata.check_type, 'functional') AS check_type,
                    COALESCE(metadata.approval_status, 'draft') AS approval_status,
                    metadata.quality_gate_profile_code,
                    COALESCE(metadata.attention_policy, '{}'::jsonb) AS attention_policy,
                    COALESCE(scenario_stats.scenario_count, 0)::integer AS scenario_count,
                    COALESCE(period_stats.executed_scenario_count, 0)::integer AS executed_scenario_count_30d,
                    COALESCE(period_stats.failed_30d, 0)::integer AS failed_30d,
                    period_stats.average_score_30d,
                    latest_run.status AS last_run_status,
                    latest_run.verdict AS last_verdict,
                    latest_run.started_at AS last_run_at
                FROM agentops_scenario_packages packages
                JOIN selected_package selected
                    ON selected.domain_code = packages.domain_code
                LEFT JOIN agentops_scenario_package_metadata metadata
                    ON metadata.package_id = packages.id
                LEFT JOIN LATERAL (
                    SELECT COUNT(*) AS scenario_count
                    FROM agentops_package_scenarios scenarios
                    WHERE scenarios.package_id = packages.id
                      AND scenarios.is_active = TRUE
                ) scenario_stats ON TRUE
                LEFT JOIN LATERAL (
                    SELECT
                        COUNT(DISTINCT run_scenarios.scenario_id) AS executed_scenario_count,
                        COUNT(*) FILTER (
                            WHERE LOWER(COALESCE(run_scenarios.verdict, run_scenarios.status, runs.verdict, runs.status, '')) IN ('fail', 'failed', 'error')
                        ) AS failed_30d,
                        AVG(COALESCE(runs.total_score, scorecards.total_score)) AS average_score_30d
                    FROM agentops_evaluation_runs runs
                    LEFT JOIN agentops_scorecards scorecards
                        ON scorecards.id = runs.scorecard_id
                    LEFT JOIN agentops_evaluation_run_scenarios run_scenarios
                        ON run_scenarios.run_id = runs.id
                    WHERE runs.package_id = packages.id
                      AND COALESCE(runs.started_at, runs.created_at) >= NOW() - INTERVAL '30 days'
                ) period_stats ON TRUE
                LEFT JOIN LATERAL (
                    SELECT
                        runs.status,
                        COALESCE(runs.verdict, scorecards.verdict) AS verdict,
                        COALESCE(runs.started_at, runs.created_at, scorecards.calculated_at) AS started_at
                    FROM agentops_evaluation_runs runs
                    LEFT JOIN agentops_scorecards scorecards
                        ON scorecards.id = runs.scorecard_id
                    WHERE runs.package_id = packages.id
                    ORDER BY COALESCE(runs.started_at, runs.created_at) DESC NULLS LAST
                    LIMIT 1
                ) latest_run ON TRUE
                WHERE packages.is_active = TRUE
                  AND packages.id <> :packageId
                ORDER BY
                    COALESCE(period_stats.average_score_30d, 0) DESC,
                    packages.name ASC
                LIMIT :limit
                """;
        return databaseClient.sql(sql)
                .bind("packageId", packageId)
                .bind("limit", Math.max(1, Math.min(limit, 8)))
                .map((row, metadata) -> new ComparablePackageRow(
                        row.get("id", UUID.class),
                        row.get("name", String.class),
                        row.get("domain_code", String.class),
                        row.get("check_type", String.class),
                        row.get("approval_status", String.class),
                        row.get("quality_gate_profile_code", String.class),
                        row.get("attention_policy", Json.class),
                        integer(row, "scenario_count"),
                        integer(row, "executed_scenario_count_30d"),
                        integer(row, "failed_30d"),
                        row.get("average_score_30d", BigDecimal.class),
                        row.get("last_run_status", String.class),
                        row.get("last_verdict", String.class),
                        row.get("last_run_at", OffsetDateTime.class)
                ))
                .all();
    }

    private DatabaseClient.GenericExecuteSpec bindQuery(DatabaseClient.GenericExecuteSpec spec, Query query) {
        Query safe = query == null
                ? new Query(null, null, null, null, null, null, null, null, null, null, "latestRunAt", "desc", 50, 0)
                : query;
        spec = bindNullable(spec, "projectId", safe.projectId(), UUID.class);
        spec = bindNullable(spec, "modelVersionId", safe.modelVersionId(), UUID.class);
        spec = bindNullable(spec, "environment", blankToNull(safe.environment()), String.class);
        spec = bindNullable(spec, "queryText", blankToNull(safe.queryText()), String.class);
        spec = bindNullable(spec, "agentLevel", blankToNull(safe.agentLevel()), String.class);
        spec = bindNullable(spec, "agentType", blankToNull(safe.agentType()), String.class);
        spec = bindNullable(spec, "domain", blankToNull(safe.domain()), String.class);
        spec = bindNullable(spec, "checkType", blankToNull(safe.checkType()), String.class);
        spec = bindNullable(spec, "status", blankToNull(safe.status()), String.class);
        spec = bindNullable(spec, "owner", blankToNull(safe.owner()), String.class);
        spec = spec.bind("sort", normalizeSort(safe.sort()));
        spec = spec.bind("direction", normalizeDirection(safe.direction()));
        return spec
                .bind("limit", Math.max(1, Math.min(safe.limit(), 200)))
                .bind("offset", Math.max(0, safe.offset()));
    }

    private PackageRow mapPackageRow(Row row) {
        return new PackageRow(
                row.get("id", UUID.class),
                row.get("code", String.class),
                row.get("name", String.class),
                row.get("description", String.class),
                row.get("domain_code", String.class),
                row.get("icon", String.class),
                row.get("color", String.class),
                row.get("check_type", String.class),
                row.get("agent_type", String.class),
                row.get("owner", String.class),
                row.get("lifecycle_status", String.class),
                row.get("approval_status", String.class),
                row.get("version", String.class),
                row.get("baseline_run_id", UUID.class),
                row.get("baseline_scorecard_id", UUID.class),
                row.get("dataset_refs", Json.class),
                row.get("tags", Json.class),
                row.get("agent_levels", Json.class),
                row.get("quality_gate_profile_code", String.class),
                row.get("attention_policy", Json.class),
                integer(row, "review_sla_hours"),
                integer(row, "stale_after_days"),
                row.get("approval_reason_code", String.class),
                row.get("quality_gate_proposal", Json.class),
                row.get("approval_requested_by", String.class),
                row.get("approval_requested_at", OffsetDateTime.class),
                row.get("approved_by", String.class),
                row.get("approved_at", OffsetDateTime.class),
                integer(row, "scenario_count"),
                integer(row, "executed_scenario_count_30d"),
                integer(row, "runs_30d"),
                integer(row, "passed_30d"),
                integer(row, "failed_30d"),
                row.get("average_score_30d", BigDecimal.class),
                integer(row, "previous_executed_scenario_count_30d"),
                integer(row, "previous_runs_30d"),
                integer(row, "previous_failed_30d"),
                row.get("previous_average_score_30d", BigDecimal.class),
                row.get("last_run_id", UUID.class),
                row.get("last_scorecard_id", UUID.class),
                row.get("last_run_status", String.class),
                row.get("last_verdict", String.class),
                row.get("last_score", BigDecimal.class),
                row.get("last_run_at", OffsetDateTime.class),
                row.get("last_agent_name", String.class),
                row.get("last_agent_level", String.class),
                row.get("last_environment", String.class),
                row.get("last_model_name", String.class)
        );
    }

    private int integer(Row row, String column) {
        Integer value = row.get(column, Integer.class);
        return value == null ? 0 : value;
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

    private String normalizeSort(String value) {
        if (value == null || value.isBlank()) {
            return "latestRunAt";
        }
        return switch (value.trim()) {
            case "name", "scenarioCount", "coverage", "score", "latestRunAt", "status" -> value.trim();
            default -> "latestRunAt";
        };
    }

    private String normalizeDirection(String value) {
        return "asc".equalsIgnoreCase(value) ? "asc" : "desc";
    }
}
