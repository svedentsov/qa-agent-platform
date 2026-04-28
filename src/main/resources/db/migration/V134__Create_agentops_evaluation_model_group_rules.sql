CREATE TABLE IF NOT EXISTS agentops_evaluation_model_group_rules (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    model_version_id UUID NOT NULL REFERENCES agentops_evaluation_model_versions(id) ON DELETE CASCADE,
    group_id UUID NOT NULL REFERENCES agentops_metric_groups(id),
    weight_percent NUMERIC(6, 3) NOT NULL DEFAULT 0.000,
    min_value NUMERIC(18, 6),
    target_value NUMERIC(18, 6),
    warn_threshold NUMERIC(18, 6),
    fail_threshold NUMERIC(18, 6),
    aggregation VARCHAR(40) NOT NULL DEFAULT 'average',
    scenario_types JSONB NOT NULL DEFAULT '[]'::jsonb,
    impact_mode VARCHAR(40) NOT NULL DEFAULT 'FULL',
    impact_weight_factor NUMERIC(6, 3) NOT NULL DEFAULT 1.000,
    normalization_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    normalization_override VARCHAR(80),
    is_hard_gate BOOLEAN NOT NULL DEFAULT FALSE,
    is_included BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_group_rules_version_group UNIQUE (model_version_id, group_id)
);

CREATE INDEX IF NOT EXISTS idx_agentops_group_rules_version
    ON agentops_evaluation_model_group_rules(model_version_id, sort_order);

CREATE INDEX IF NOT EXISTS idx_agentops_group_rules_group
    ON agentops_evaluation_model_group_rules(group_id);

CREATE INDEX IF NOT EXISTS idx_agentops_group_rules_impact_mode
    ON agentops_evaluation_model_group_rules(impact_mode);

CREATE INDEX IF NOT EXISTS idx_agentops_group_rules_scenario_types
    ON agentops_evaluation_model_group_rules USING GIN(scenario_types);

WITH group_seed AS (
    SELECT
        model_version_id,
        group_id,
        SUM(CASE WHEN is_included THEN weight_percent ELSE 0 END) AS group_weight,
        MIN(sort_order) AS group_sort_order,
        BOOL_OR(is_hard_gate) AS group_hard_gate,
        BOOL_OR(is_included) AS group_included,
        COALESCE(NULLIF(MAX(aggregation), ''), 'average') AS group_aggregation
    FROM agentops_evaluation_model_metric_rules
    GROUP BY model_version_id, group_id
)
INSERT INTO agentops_evaluation_model_group_rules (
    model_version_id,
    group_id,
    weight_percent,
    min_value,
    target_value,
    warn_threshold,
    fail_threshold,
    aggregation,
    scenario_types,
    impact_mode,
    impact_weight_factor,
    normalization_enabled,
    is_hard_gate,
    is_included,
    sort_order
)
SELECT
    model_version_id,
    group_id,
    group_weight,
    0.000000,
    1.000000,
    0.800000,
    0.600000,
    group_aggregation,
    '[]'::jsonb,
    'FULL',
    1.000,
    TRUE,
    group_hard_gate,
    group_included,
    group_sort_order
FROM group_seed
WHERE group_id IS NOT NULL
ON CONFLICT (model_version_id, group_id) DO UPDATE
SET weight_percent = EXCLUDED.weight_percent,
    is_hard_gate = EXCLUDED.is_hard_gate,
    is_included = EXCLUDED.is_included,
    sort_order = EXCLUDED.sort_order,
    updated_at = NOW();

WITH group_totals AS (
    SELECT
        model_version_id,
        group_id,
        SUM(CASE WHEN is_included THEN weight_percent ELSE 0 END) AS total_group_metric_weight
    FROM agentops_evaluation_model_metric_rules
    GROUP BY model_version_id, group_id
)
UPDATE agentops_evaluation_model_metric_rules metric_rules
SET weight_percent = CASE
        WHEN group_totals.total_group_metric_weight IS NULL
            OR group_totals.total_group_metric_weight = 0
            THEN metric_rules.weight_percent
        ELSE ROUND((metric_rules.weight_percent * 100.000 / group_totals.total_group_metric_weight)::numeric, 3)
    END,
    updated_at = NOW()
FROM group_totals
WHERE metric_rules.model_version_id = group_totals.model_version_id
  AND metric_rules.group_id = group_totals.group_id
  AND metric_rules.is_included = TRUE;
