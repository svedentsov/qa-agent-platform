ALTER TABLE agentops_ab_experiments
    ADD COLUMN IF NOT EXISTS package_code VARCHAR(120),
    ADD COLUMN IF NOT EXISTS agent_name VARCHAR(255),
    ADD COLUMN IF NOT EXISTS agent_level VARCHAR(64),
    ADD COLUMN IF NOT EXISTS language VARCHAR(32),
    ADD COLUMN IF NOT EXISTS model_name VARCHAR(120),
    ADD COLUMN IF NOT EXISTS temperature NUMERIC(5, 3);

CREATE INDEX IF NOT EXISTS idx_agentops_ab_experiments_package_code
    ON agentops_ab_experiments(package_code);

CREATE INDEX IF NOT EXISTS idx_agentops_ab_experiments_agent_name
    ON agentops_ab_experiments(agent_name);
