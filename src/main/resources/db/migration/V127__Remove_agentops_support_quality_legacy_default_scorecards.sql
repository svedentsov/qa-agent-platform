CREATE TEMP TABLE tmp_agentops_legacy_support_scorecards ON COMMIT DROP AS
SELECT runs.id AS run_id, runs.scorecard_id
FROM agentops_evaluation_runs runs
WHERE runs.model_version_id = '41000000-0000-0000-0000-000000000002'
  AND runs.agent_name = 'SupportAgent v2.3'
  AND runs.model_name = 'SupportAgent v2.3'
  AND runs.total_score = 99.400
  AND runs.scorecard_id IS NOT NULL
  AND (
      SELECT COUNT(*)
      FROM agentops_metric_results results
      WHERE results.scorecard_id = runs.scorecard_id
        AND results.collector_type = 'provided'
  ) >= 22;

DELETE FROM agentops_evaluation_run_scenarios scenarios
USING tmp_agentops_legacy_support_scorecards legacy
WHERE scenarios.run_id = legacy.run_id;

DELETE FROM agentops_evaluation_runs runs
USING tmp_agentops_legacy_support_scorecards legacy
WHERE runs.id = legacy.run_id;

DELETE FROM agentops_metric_results results
USING tmp_agentops_legacy_support_scorecards legacy
WHERE results.scorecard_id = legacy.scorecard_id;

DELETE FROM agentops_scorecards scorecards
USING tmp_agentops_legacy_support_scorecards legacy
WHERE scorecards.id = legacy.scorecard_id;
