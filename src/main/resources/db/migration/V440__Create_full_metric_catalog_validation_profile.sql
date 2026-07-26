-- Published verification profile that makes every active catalog metric scorecard-addressable.
-- It is intentionally separate from operational profiles: missing data remains visible and
-- hard gates remain blocking, but Enterprise Default and domain profiles are not widened.

INSERT INTO agentops_evaluation_models (
    id,
    project_id,
    name,
    description,
    status,
    draft_version_id,
    published_version_id,
    created_by,
    profile_code,
    domain_code,
    inherits_from_model_id,
    is_base_profile,
    last_changed_by
)
VALUES (
    '94000000-0000-0000-0000-000000000001',
    NULL,
    'Полная проверка каталога метрик',
    'Технический опубликованный профиль для честной E2E-верификации всех активных метрик. Не заменяет доменные production-профили.',
    'active',
    NULL,
    '94000000-0000-0000-0000-000000000002',
    'system',
    'full-metric-catalog-validation',
    'universal',
    '20000000-0000-0000-0000-000000000001',
    FALSE,
    'system'
)
ON CONFLICT (id) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    status = EXCLUDED.status,
    published_version_id = EXCLUDED.published_version_id,
    profile_code = EXCLUDED.profile_code,
    domain_code = EXCLUDED.domain_code,
    inherits_from_model_id = EXCLUDED.inherits_from_model_id,
    is_base_profile = EXCLUDED.is_base_profile,
    last_changed_by = EXCLUDED.last_changed_by,
    updated_at = NOW();

INSERT INTO agentops_evaluation_model_versions (
    id,
    model_id,
    source_version_id,
    version,
    status,
    formula,
    normalization_config,
    verdict_thresholds,
    created_by,
    published_at,
    profile_policy_settings
)
VALUES (
    '94000000-0000-0000-0000-000000000002',
    '94000000-0000-0000-0000-000000000001',
    '20000000-0000-0000-0000-000000000002',
    '1.0.0',
    'published',
    'weighted_sum',
    '{
      "normalizationEnabled": true,
      "weightingEnabled": true,
      "missingDataPolicy": "zero_score",
      "roundingScale": 3,
      "partialImpactFactor": 0.5
    }'::jsonb,
    '{"pass":80,"warn":60,"fail":40,"target":80,"excellent":90}'::jsonb,
    'system',
    NOW(),
    '{
      "purpose": "full_catalog_e2e_validation",
      "operationalDefault": false,
      "requireRealRunProvenance": true
    }'::jsonb
)
ON CONFLICT (model_id, version) DO UPDATE SET
    source_version_id = EXCLUDED.source_version_id,
    status = EXCLUDED.status,
    formula = EXCLUDED.formula,
    normalization_config = EXCLUDED.normalization_config,
    verdict_thresholds = EXCLUDED.verdict_thresholds,
    published_at = COALESCE(
        agentops_evaluation_model_versions.published_at,
        EXCLUDED.published_at
    ),
    profile_policy_settings = EXCLUDED.profile_policy_settings,
    updated_at = NOW();

WITH active_groups AS (
    SELECT
        groups.id,
        groups.code,
        ROW_NUMBER() OVER (ORDER BY groups.code) AS group_index
    FROM agentops_metric_groups groups
    WHERE EXISTS (
        SELECT 1
        FROM agentops_metric_definitions metrics
        WHERE metrics.group_id = groups.id
          AND metrics.is_active = TRUE
    )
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
    normalization_override,
    is_hard_gate,
    hard_gate_mode,
    hard_gate_action,
    severity,
    escalation_target,
    escalation_policy,
    escalation_sla_minutes,
    is_included,
    sort_order
)
SELECT
    '94000000-0000-0000-0000-000000000002',
    active_groups.id,
    6.250,
    0.000000,
    1.000000,
    0.700000,
    0.500000,
    'average',
    '["Полная проверка каталога"]'::jsonb,
    'FULL',
    1.000,
    TRUE,
    NULL,
    FALSE,
    'warning',
    'escalate',
    'medium',
    'Команда AI-платформы',
    'full-catalog-validation',
    120,
    TRUE,
    (active_groups.group_index * 10)::integer
FROM active_groups
ON CONFLICT (model_version_id, group_id) DO UPDATE SET
    weight_percent = EXCLUDED.weight_percent,
    min_value = EXCLUDED.min_value,
    target_value = EXCLUDED.target_value,
    warn_threshold = EXCLUDED.warn_threshold,
    fail_threshold = EXCLUDED.fail_threshold,
    aggregation = EXCLUDED.aggregation,
    scenario_types = EXCLUDED.scenario_types,
    impact_mode = EXCLUDED.impact_mode,
    impact_weight_factor = EXCLUDED.impact_weight_factor,
    normalization_enabled = EXCLUDED.normalization_enabled,
    normalization_override = EXCLUDED.normalization_override,
    is_hard_gate = EXCLUDED.is_hard_gate,
    hard_gate_mode = EXCLUDED.hard_gate_mode,
    hard_gate_action = EXCLUDED.hard_gate_action,
    severity = EXCLUDED.severity,
    escalation_target = EXCLUDED.escalation_target,
    escalation_policy = EXCLUDED.escalation_policy,
    escalation_sla_minutes = EXCLUDED.escalation_sla_minutes,
    is_included = EXCLUDED.is_included,
    sort_order = EXCLUDED.sort_order,
    updated_at = NOW();

WITH ranked_metrics AS (
    SELECT
        metrics.id,
        metrics.group_id,
        metrics.default_aggregation,
        metrics.normalization,
        metrics.pass_threshold,
        metrics.warn_threshold,
        metrics.fail_threshold,
        metrics.default_hard_gate,
        ROW_NUMBER() OVER (
            PARTITION BY metrics.group_id
            ORDER BY metrics.code
        ) AS metric_index,
        COUNT(*) OVER (
            PARTITION BY metrics.group_id
        ) AS metric_count,
        ROW_NUMBER() OVER (
            ORDER BY groups.code, metrics.code
        ) AS global_index
    FROM agentops_metric_definitions metrics
    JOIN agentops_metric_groups groups ON groups.id = metrics.group_id
    WHERE metrics.is_active = TRUE
)
INSERT INTO agentops_evaluation_model_metric_rules (
    model_version_id,
    metric_id,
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
    normalization_override,
    is_hard_gate,
    hard_gate_mode,
    hard_gate_action,
    severity,
    escalation_target,
    escalation_policy,
    escalation_sla_minutes,
    is_required,
    required_reason,
    is_included,
    sort_order
)
SELECT
    '94000000-0000-0000-0000-000000000002',
    ranked_metrics.id,
    ranked_metrics.group_id,
    CASE
        WHEN ranked_metrics.metric_index = ranked_metrics.metric_count
            THEN 100.000
                 - ROUND(
                     100.000 / ranked_metrics.metric_count::numeric,
                     3
                 ) * (ranked_metrics.metric_count - 1)
        ELSE ROUND(
            100.000 / ranked_metrics.metric_count::numeric,
            3
        )
    END,
    0.000000,
    ranked_metrics.pass_threshold,
    ranked_metrics.warn_threshold,
    ranked_metrics.fail_threshold,
    ranked_metrics.default_aggregation,
    '["Полная проверка каталога"]'::jsonb,
    'FULL',
    1.000,
    TRUE,
    ranked_metrics.normalization,
    ranked_metrics.default_hard_gate,
    CASE
        WHEN ranked_metrics.default_hard_gate THEN 'blocking'
        ELSE 'warning'
    END,
    CASE
        WHEN ranked_metrics.default_hard_gate THEN 'block'
        ELSE 'escalate'
    END,
    CASE
        WHEN ranked_metrics.default_hard_gate THEN 'critical'
        ELSE 'medium'
    END,
    'Команда AI-платформы',
    'full-catalog-validation',
    120,
    ranked_metrics.default_hard_gate,
    CASE
        WHEN ranked_metrics.default_hard_gate
            THEN 'Hard-gate метрика полного каталога'
        ELSE NULL
    END,
    TRUE,
    (ranked_metrics.global_index * 10)::integer
FROM ranked_metrics
ON CONFLICT (model_version_id, metric_id) DO UPDATE SET
    group_id = EXCLUDED.group_id,
    weight_percent = EXCLUDED.weight_percent,
    min_value = EXCLUDED.min_value,
    target_value = EXCLUDED.target_value,
    warn_threshold = EXCLUDED.warn_threshold,
    fail_threshold = EXCLUDED.fail_threshold,
    aggregation = EXCLUDED.aggregation,
    scenario_types = EXCLUDED.scenario_types,
    impact_mode = EXCLUDED.impact_mode,
    impact_weight_factor = EXCLUDED.impact_weight_factor,
    normalization_enabled = EXCLUDED.normalization_enabled,
    normalization_override = EXCLUDED.normalization_override,
    is_hard_gate = EXCLUDED.is_hard_gate,
    hard_gate_mode = EXCLUDED.hard_gate_mode,
    hard_gate_action = EXCLUDED.hard_gate_action,
    severity = EXCLUDED.severity,
    escalation_target = EXCLUDED.escalation_target,
    escalation_policy = EXCLUDED.escalation_policy,
    escalation_sla_minutes = EXCLUDED.escalation_sla_minutes,
    is_required = EXCLUDED.is_required,
    required_reason = EXCLUDED.required_reason,
    is_included = EXCLUDED.is_included,
    sort_order = EXCLUDED.sort_order,
    updated_at = NOW();
