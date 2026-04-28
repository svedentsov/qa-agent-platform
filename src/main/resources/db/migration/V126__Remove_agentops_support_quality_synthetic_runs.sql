CREATE TEMP TABLE tmp_agentops_synthetic_support_scorecards ON COMMIT DROP AS
SELECT DISTINCT runs.id AS run_id, runs.scorecard_id
FROM agentops_evaluation_runs runs
WHERE runs.model_version_id = '41000000-0000-0000-0000-000000000002'
  AND runs.agent_name = 'SupportAgent v2.3'
  AND runs.model_name = 'SupportAgent v2.3'
  AND runs.created_by = 'agentops-ui'
  AND runs.total_score = 99.400
  AND runs.scorecard_id IS NOT NULL;

DELETE FROM agentops_evaluation_run_scenarios scenarios
USING tmp_agentops_synthetic_support_scorecards synthetic
WHERE scenarios.run_id = synthetic.run_id;

DELETE FROM agentops_evaluation_runs runs
USING tmp_agentops_synthetic_support_scorecards synthetic
WHERE runs.id = synthetic.run_id;

DELETE FROM agentops_metric_results results
USING tmp_agentops_synthetic_support_scorecards synthetic
WHERE results.scorecard_id = synthetic.scorecard_id;

DELETE FROM agentops_scorecards scorecards
USING tmp_agentops_synthetic_support_scorecards synthetic
WHERE scorecards.id = synthetic.scorecard_id;
