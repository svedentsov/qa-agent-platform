ALTER TABLE IF EXISTS agentops_scenario_package_metadata
    ALTER COLUMN agent_type DROP DEFAULT,
    ALTER COLUMN agent_type DROP NOT NULL;

UPDATE agentops_scenario_package_metadata
SET agent_type = NULL,
    updated_at = NOW()
WHERE LOWER(TRIM(agent_type)) = 'support-agent';
