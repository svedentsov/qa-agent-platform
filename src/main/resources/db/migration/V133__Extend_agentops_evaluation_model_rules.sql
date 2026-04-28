ALTER TABLE agentops_evaluation_model_metric_rules
    ADD COLUMN IF NOT EXISTS scenario_types JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN IF NOT EXISTS impact_mode VARCHAR(40) NOT NULL DEFAULT 'FULL',
    ADD COLUMN IF NOT EXISTS impact_weight_factor NUMERIC(6, 3) NOT NULL DEFAULT 1.000,
    ADD COLUMN IF NOT EXISTS normalization_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS normalization_override VARCHAR(80);

UPDATE agentops_evaluation_model_metric_rules
SET scenario_types = COALESCE(scenario_types, '[]'::jsonb),
    impact_mode = COALESCE(NULLIF(impact_mode, ''), 'FULL'),
    impact_weight_factor = COALESCE(impact_weight_factor, 1.000),
    normalization_enabled = COALESCE(normalization_enabled, TRUE);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_rules_impact_mode
    ON agentops_evaluation_model_metric_rules(impact_mode);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_rules_scenario_types
    ON agentops_evaluation_model_metric_rules USING GIN(scenario_types);
