ALTER TABLE knowledge_decomposition_runs
    ADD COLUMN IF NOT EXISTS config_json JSONB NOT NULL DEFAULT '{}'::jsonb;

COMMENT ON COLUMN knowledge_decomposition_runs.config_json IS 'Effective decomposition config selected for the run, including categories, agents and quality gates.';
