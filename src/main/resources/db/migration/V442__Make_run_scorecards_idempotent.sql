CREATE UNIQUE INDEX IF NOT EXISTS ux_agentops_scorecards_model_run
    ON agentops_scorecards(model_version_id, run_id)
    WHERE run_id IS NOT NULL;
