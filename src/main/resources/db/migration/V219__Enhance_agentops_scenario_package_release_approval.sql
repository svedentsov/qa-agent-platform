ALTER TABLE agentops_scenario_package_comments
    ADD COLUMN IF NOT EXISTS parent_comment_id UUID REFERENCES agentops_scenario_package_comments(id) ON DELETE CASCADE;

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_package_comments_parent
    ON agentops_scenario_package_comments(parent_comment_id, created_at ASC)
    WHERE parent_comment_id IS NOT NULL;

ALTER TABLE agentops_scenario_package_publication_schedules
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(120);

CREATE UNIQUE INDEX IF NOT EXISTS ux_agentops_scenario_package_schedules_idempotency
    ON agentops_scenario_package_publication_schedules(package_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_package_rollback_tests_status
    ON agentops_scenario_package_rollback_tests(package_id, status, created_at DESC);
