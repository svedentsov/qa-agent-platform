ALTER TABLE IF EXISTS agentops_scenario_package_metadata
    ADD COLUMN IF NOT EXISTS agent_levels JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN IF NOT EXISTS quality_gate_profile_code VARCHAR(120),
    ADD COLUMN IF NOT EXISTS attention_policy JSONB NOT NULL DEFAULT '{}'::jsonb;

WITH levels AS (
    SELECT package_id, jsonb_agg(agent_level ORDER BY agent_level) AS agent_levels
    FROM (
        SELECT DISTINCT package_id, agent_level
        FROM agentops_evaluation_runs
        WHERE agent_level IS NOT NULL
          AND BTRIM(agent_level) <> ''
    ) distinct_levels
    GROUP BY package_id
)
UPDATE agentops_scenario_package_metadata metadata
SET agent_levels = levels.agent_levels,
    updated_at = NOW()
FROM levels
WHERE metadata.package_id = levels.package_id
  AND metadata.agent_levels = '[]'::jsonb;

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_package_metadata_agent_levels
    ON agentops_scenario_package_metadata USING GIN (agent_levels);
