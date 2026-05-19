ALTER TABLE agentops_evaluation_runs
    ADD COLUMN IF NOT EXISTS scenario_builder_draft_id UUID REFERENCES agentops_scenario_drafts(id) ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS idx_agentops_evaluation_runs_scenario_builder_draft_id
    ON agentops_evaluation_runs(scenario_builder_draft_id);
