package com.svedentsov.qa.agentops.application.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Slf4j
@Service
@RequiredArgsConstructor
public class ScenarioLibrarySnapshotService {

    private final DatabaseClient databaseClient;

    public Mono<Integer> refreshDailySnapshots() {
        return databaseClient.sql("""
                        INSERT INTO agentops_scenario_package_daily_snapshots (
                            package_id,
                            snapshot_date,
                            scenario_count,
                            coverage,
                            average_score,
                            runs_count,
                            failed_count,
                            flaky_scenario_count,
                            metadata
                        )
                        SELECT
                            packages.id,
                            CURRENT_DATE,
                            COALESCE(scenario_stats.scenario_count, 0)::integer,
                            CASE
                                WHEN COALESCE(scenario_stats.scenario_count, 0) = 0 THEN 0
                                ELSE ROUND(
                                    COALESCE(period_stats.executed_scenario_count, 0)::numeric
                                    / NULLIF(scenario_stats.scenario_count, 0)::numeric
                                    * 100,
                                    2
                                )
                            END,
                            ROUND(period_stats.average_score_30d, 2),
                            COALESCE(period_stats.runs_30d, 0)::integer,
                            COALESCE(period_stats.failed_30d, 0)::integer,
                            COALESCE(flaky_stats.flaky_scenario_count, 0)::integer,
                            jsonb_build_object(
                                'source', 'scenario-library-snapshot-service',
                                'periodDays', 30,
                                'generatedAt', NOW()
                            )
                        FROM agentops_scenario_packages packages
                        LEFT JOIN LATERAL (
                            SELECT COUNT(*) AS scenario_count
                            FROM agentops_package_scenarios scenarios
                            WHERE scenarios.package_id = packages.id
                              AND scenarios.is_active = TRUE
                        ) scenario_stats ON TRUE
                        LEFT JOIN LATERAL (
                            SELECT
                                COUNT(DISTINCT runs.id) AS runs_30d,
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
                            SELECT COUNT(*) AS flaky_scenario_count
                            FROM (
                                SELECT
                                    run_scenarios.scenario_id,
                                    COUNT(*) AS runs_count,
                                    COUNT(*) FILTER (
                                        WHERE LOWER(COALESCE(run_scenarios.verdict, run_scenarios.status, runs.verdict, runs.status, '')) IN ('fail', 'failed', 'error')
                                    ) AS failed_count
                                FROM agentops_evaluation_runs runs
                                JOIN agentops_evaluation_run_scenarios run_scenarios
                                    ON run_scenarios.run_id = runs.id
                                WHERE runs.package_id = packages.id
                                  AND run_scenarios.scenario_id IS NOT NULL
                                  AND COALESCE(runs.started_at, runs.created_at) >= NOW() - INTERVAL '30 days'
                                GROUP BY run_scenarios.scenario_id
                            ) scenario_runs
                            WHERE scenario_runs.runs_count >= 2
                              AND scenario_runs.failed_count::numeric / NULLIF(scenario_runs.runs_count, 0)::numeric >= 0.3
                        ) flaky_stats ON TRUE
                        WHERE packages.is_active = TRUE
                        ON CONFLICT (package_id, snapshot_date)
                        DO UPDATE SET
                            scenario_count = EXCLUDED.scenario_count,
                            coverage = EXCLUDED.coverage,
                            average_score = EXCLUDED.average_score,
                            runs_count = EXCLUDED.runs_count,
                            failed_count = EXCLUDED.failed_count,
                            flaky_scenario_count = EXCLUDED.flaky_scenario_count,
                            metadata = EXCLUDED.metadata
                        """)
                .fetch()
                .rowsUpdated()
                .map(Long::intValue)
                .doOnError(error -> log.warn("Не удалось обновить дневные снимки библиотеки сценариев: {}", error.getMessage()));
    }
}
