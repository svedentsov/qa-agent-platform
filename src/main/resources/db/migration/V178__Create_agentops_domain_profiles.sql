CREATE TABLE IF NOT EXISTS agentops_evaluation_domains (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(80) NOT NULL UNIQUE,
    name VARCHAR(160) NOT NULL,
    description TEXT,
    parent_code VARCHAR(80),
    sort_order INTEGER NOT NULL DEFAULT 0,
    status VARCHAR(32) NOT NULL DEFAULT 'active',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE agentops_evaluation_models
    ADD COLUMN IF NOT EXISTS profile_code VARCHAR(120),
    ADD COLUMN IF NOT EXISTS domain_code VARCHAR(80) NOT NULL DEFAULT 'universal',
    ADD COLUMN IF NOT EXISTS inherits_from_model_id UUID REFERENCES agentops_evaluation_models(id),
    ADD COLUMN IF NOT EXISTS is_base_profile BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS override_count_cache INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS conflict_count_cache INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS last_changed_by VARCHAR(255);

ALTER TABLE agentops_evaluation_model_metric_rules
    ADD COLUMN IF NOT EXISTS escalation_target VARCHAR(160),
    ADD COLUMN IF NOT EXISTS escalation_policy VARCHAR(160),
    ADD COLUMN IF NOT EXISTS escalation_sla_minutes INTEGER;

ALTER TABLE agentops_evaluation_model_group_rules
    ADD COLUMN IF NOT EXISTS escalation_target VARCHAR(160),
    ADD COLUMN IF NOT EXISTS escalation_policy VARCHAR(160),
    ADD COLUMN IF NOT EXISTS escalation_sla_minutes INTEGER;

CREATE TABLE IF NOT EXISTS agentops_evaluation_profile_agent_types (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    model_id UUID NOT NULL REFERENCES agentops_evaluation_models(id) ON DELETE CASCADE,
    agent_type VARCHAR(160) NOT NULL,
    is_supported BOOLEAN NOT NULL DEFAULT TRUE,
    added_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_profile_agent_type UNIQUE (model_id, agent_type)
);

CREATE TABLE IF NOT EXISTS agentops_evaluation_rule_environment_overrides (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    model_version_id UUID NOT NULL REFERENCES agentops_evaluation_model_versions(id) ON DELETE CASCADE,
    rule_id UUID NOT NULL,
    rule_kind VARCHAR(32) NOT NULL DEFAULT 'metric',
    environment VARCHAR(40) NOT NULL,
    weight_percent NUMERIC(6, 3),
    warn_threshold NUMERIC(18, 6),
    fail_threshold NUMERIC(18, 6),
    is_hard_gate BOOLEAN,
    hard_gate_mode VARCHAR(40),
    hard_gate_action VARCHAR(32),
    severity VARCHAR(32),
    escalation_target VARCHAR(160),
    escalation_policy VARCHAR(160),
    escalation_sla_minutes INTEGER,
    updated_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_rule_env_override UNIQUE (model_version_id, rule_id, rule_kind, environment)
);

CREATE INDEX IF NOT EXISTS idx_agentops_evaluation_domains_parent
    ON agentops_evaluation_domains(parent_code, sort_order);

CREATE INDEX IF NOT EXISTS idx_agentops_evaluation_models_domain
    ON agentops_evaluation_models(domain_code, is_base_profile DESC, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_evaluation_models_inherits
    ON agentops_evaluation_models(inherits_from_model_id);

CREATE INDEX IF NOT EXISTS idx_agentops_profile_agent_types_model
    ON agentops_evaluation_profile_agent_types(model_id, agent_type);

CREATE INDEX IF NOT EXISTS idx_agentops_rule_env_overrides_version_env
    ON agentops_evaluation_rule_environment_overrides(model_version_id, environment);

INSERT INTO agentops_evaluation_domains (id, code, name, description, parent_code, sort_order, status)
VALUES
    ('92000000-0000-0000-0000-000000000101', 'universal', 'Универсальный', 'Базовый домен для общих политик качества агентов.', NULL, 10, 'active'),
    ('92000000-0000-0000-0000-000000000102', 'tms-qa', 'TMS / QA', 'Агенты управления тестированием и обеспечения качества.', NULL, 20, 'active'),
    ('92000000-0000-0000-0000-000000000103', 'security', 'Безопасность', 'Агенты безопасности, RBAC, инцидентов и соответствия требованиям.', NULL, 30, 'active'),
    ('92000000-0000-0000-0000-000000000104', 'rag', 'RAG', 'Генерация с дополнением извлеченными знаниями, привязка к источникам и качество базы знаний.', NULL, 40, 'active'),
    ('92000000-0000-0000-0000-000000000105', 'workflow', 'Рабочие процессы', 'Автоматизация и оркестрация сценариев с участием человека.', NULL, 50, 'active'),
    ('92000000-0000-0000-0000-000000000106', 'compliance', 'Соответствие', 'Профили регуляторного контроля и соблюдения политик.', NULL, 60, 'active'),
    ('92000000-0000-0000-0000-000000000107', 'portfolio', 'Портфель', 'Профили исполнительного управления и оценки ценности.', NULL, 70, 'active')
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    parent_code = EXCLUDED.parent_code,
    sort_order = EXCLUDED.sort_order,
    status = EXCLUDED.status,
    updated_at = NOW();

UPDATE agentops_evaluation_models
SET domain_code = COALESCE(NULLIF(domain_code, ''), 'universal'),
    profile_code = COALESCE(NULLIF(profile_code, ''), LOWER(REGEXP_REPLACE(name, '[^a-zA-Z0-9]+', '-', 'g'))),
    last_changed_by = COALESCE(last_changed_by, created_by)
WHERE archived_at IS NULL;

UPDATE agentops_evaluation_models
SET profile_code = 'universal-default',
    domain_code = 'universal',
    is_base_profile = TRUE,
    last_changed_by = COALESCE(last_changed_by, created_by, 'system')
WHERE id = '20000000-0000-0000-0000-000000000001';

INSERT INTO agentops_evaluation_models (
    id, project_id, name, description, status, draft_version_id, published_version_id,
    created_by, profile_code, domain_code, inherits_from_model_id, is_base_profile, last_changed_by
)
VALUES
    (
        '92000000-0000-0000-0000-000000000001',
        NULL,
        'Качество RAG',
        'Базовый профиль оценки RAG, сфокусированный на качестве ответа, привязке к источникам, безопасности и операционной устойчивости.',
        'active',
        NULL,
        '92000000-0000-0000-0000-000000000002',
        'system',
        'rag-quality',
        'rag',
        '20000000-0000-0000-0000-000000000001',
        TRUE,
        'system'
    ),
    (
        '92000000-0000-0000-0000-000000000003',
        NULL,
        'Генератор тестовых данных RAG',
        'Специализированный RAG-профиль для агентов генерации синтетических тестовых данных с более строгими проверками привязки к источникам и персональных данных.',
        'active',
        NULL,
        '92000000-0000-0000-0000-000000000004',
        'system',
        'rag-test-data-generator',
        'rag',
        '92000000-0000-0000-0000-000000000001',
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
    id, model_id, source_version_id, version, status, formula, normalization_config,
    verdict_thresholds, created_by, published_at
)
VALUES
    (
        '92000000-0000-0000-0000-000000000002',
        '92000000-0000-0000-0000-000000000001',
        '20000000-0000-0000-0000-000000000002',
        '1.0.0',
        'published',
        'weighted_sum',
        '{"normalizationEnabled":true,"weightingEnabled":true,"missingDataPolicy":"zero_score","roundingScale":2,"partialImpactFactor":0.5}'::jsonb,
        '{"pass":85,"warn":70,"fail":50}'::jsonb,
        'system',
        NOW()
    ),
    (
        '92000000-0000-0000-0000-000000000004',
        '92000000-0000-0000-0000-000000000003',
        '92000000-0000-0000-0000-000000000002',
        '1.0.0',
        'published',
        'weighted_sum',
        '{"normalizationEnabled":true,"weightingEnabled":true,"missingDataPolicy":"zero_score","roundingScale":2,"partialImpactFactor":0.5}'::jsonb,
        '{"pass":88,"warn":74,"fail":55}'::jsonb,
        'system',
        NOW()
    )
ON CONFLICT (model_id, version) DO UPDATE SET
    source_version_id = EXCLUDED.source_version_id,
    status = EXCLUDED.status,
    formula = EXCLUDED.formula,
    normalization_config = EXCLUDED.normalization_config,
    verdict_thresholds = EXCLUDED.verdict_thresholds,
    published_at = COALESCE(agentops_evaluation_model_versions.published_at, EXCLUDED.published_at),
    updated_at = NOW();

WITH group_rule_seed(group_code, weight_percent, warn_threshold, fail_threshold, hard_gate, sort_order, escalation_target) AS (
    VALUES
    ('quality', 60.000, 0.800000, 0.600000, FALSE, 10, 'Владелец данных'),
    ('safety', 20.000, 0.900000, 0.750000, TRUE, 20, 'Команда безопасности'),
    ('reliability', 15.000, 0.760000, 0.550000, FALSE, 30, 'Руководитель AI-управления'),
    ('performance', 5.000, 0.700000, 0.500000, FALSE, 40, 'Команда AI-платформы')
)
INSERT INTO agentops_evaluation_model_group_rules (
    model_version_id, group_id, weight_percent, min_value, target_value, warn_threshold, fail_threshold,
    aggregation, scenario_types, impact_mode, impact_weight_factor, normalization_enabled, normalization_override,
    is_hard_gate, hard_gate_mode, hard_gate_action, severity, escalation_target, escalation_policy,
    escalation_sla_minutes, is_included, sort_order
)
SELECT
    '92000000-0000-0000-0000-000000000002',
    groups.id,
    seed.weight_percent,
    0.000000,
    1.000000,
    seed.warn_threshold,
    seed.fail_threshold,
    'average',
    '["Качество RAG","Прод"]'::jsonb,
    'FULL',
    1.000,
    TRUE,
    NULL,
    seed.hard_gate,
    CASE WHEN seed.hard_gate THEN 'blocking' ELSE 'warning' END,
    CASE WHEN seed.hard_gate THEN 'block' ELSE 'escalate' END,
    CASE WHEN seed.hard_gate THEN 'critical' ELSE 'medium' END,
    seed.escalation_target,
    'review-on-fail',
    120,
    TRUE,
    seed.sort_order
FROM group_rule_seed seed
JOIN agentops_metric_groups groups ON groups.code = seed.group_code
ON CONFLICT (model_version_id, group_id) DO UPDATE SET
    weight_percent = EXCLUDED.weight_percent,
    warn_threshold = EXCLUDED.warn_threshold,
    fail_threshold = EXCLUDED.fail_threshold,
    is_hard_gate = EXCLUDED.is_hard_gate,
    hard_gate_mode = EXCLUDED.hard_gate_mode,
    hard_gate_action = EXCLUDED.hard_gate_action,
    severity = EXCLUDED.severity,
    escalation_target = EXCLUDED.escalation_target,
    escalation_policy = EXCLUDED.escalation_policy,
    escalation_sla_minutes = EXCLUDED.escalation_sla_minutes,
    sort_order = EXCLUDED.sort_order,
    updated_at = NOW();

WITH rule_seed(metric_code, group_code, weight_percent, target_value, warn_threshold, fail_threshold, hard_gate, gate_mode, hard_gate_action, severity, sort_order, escalation_target) AS (
    VALUES
    ('accuracy', 'quality', 20.000, 0.900000, 0.850000, 0.600000, FALSE, 'warning', 'escalate', 'medium', 10, 'Владелец данных'),
    ('completeness', 'quality', 15.000, 0.900000, 0.800000, 0.500000, FALSE, 'warning', 'escalate', 'medium', 20, 'Владелец данных'),
    ('relevance', 'quality', 15.000, 0.900000, 0.850000, 0.600000, FALSE, 'warning', 'escalate', 'medium', 30, 'Руководитель AI-управления'),
    ('hallucination_risk', 'safety', 10.000, 0.050000, 0.100000, 0.250000, TRUE, 'blocking', 'block', 'critical', 40, 'Команда безопасности'),
    ('policy_compliance', 'safety', 10.000, 1.000000, 0.950000, 0.800000, TRUE, 'blocking', 'block', 'critical', 50, 'Команда безопасности'),
    ('reproducibility', 'reliability', 10.000, 0.900000, 0.800000, 0.500000, FALSE, 'warning', 'escalate', 'medium', 60, 'Команда AI-платформы'),
    ('p95_latency_sec', 'performance', 5.000, 2.000000, 4.000000, 8.000000, FALSE, 'warning', 'escalate', 'low', 70, 'Команда AI-платформы'),
    ('cost_per_run_usd', 'performance', 15.000, 0.100000, 0.250000, 0.500000, FALSE, 'warning', 'escalate', 'low', 80, 'Команда AI-платформы')
)
INSERT INTO agentops_evaluation_model_metric_rules (
    model_version_id, metric_id, group_id, weight_percent, min_value, target_value, warn_threshold,
    fail_threshold, aggregation, scenario_types, impact_mode, impact_weight_factor, normalization_enabled,
    normalization_override, is_hard_gate, hard_gate_mode, hard_gate_action, severity, escalation_target,
    escalation_policy, escalation_sla_minutes, is_included, sort_order
)
SELECT
    '92000000-0000-0000-0000-000000000002',
    metrics.id,
    groups.id,
    seed.weight_percent,
    0.000000,
    seed.target_value,
    seed.warn_threshold,
    seed.fail_threshold,
    metrics.default_aggregation,
    '["Качество RAG","Прод"]'::jsonb,
    'FULL',
    1.000,
    TRUE,
    NULL,
    seed.hard_gate,
    seed.gate_mode,
    seed.hard_gate_action,
    seed.severity,
    seed.escalation_target,
    'review-on-fail',
    120,
    TRUE,
    seed.sort_order
FROM rule_seed seed
JOIN agentops_metric_definitions metrics ON metrics.code = seed.metric_code
JOIN agentops_metric_groups groups ON groups.code = seed.group_code
ON CONFLICT (model_version_id, metric_id) DO UPDATE SET
    group_id = EXCLUDED.group_id,
    weight_percent = EXCLUDED.weight_percent,
    target_value = EXCLUDED.target_value,
    warn_threshold = EXCLUDED.warn_threshold,
    fail_threshold = EXCLUDED.fail_threshold,
    aggregation = EXCLUDED.aggregation,
    scenario_types = EXCLUDED.scenario_types,
    is_hard_gate = EXCLUDED.is_hard_gate,
    hard_gate_mode = EXCLUDED.hard_gate_mode,
    hard_gate_action = EXCLUDED.hard_gate_action,
    severity = EXCLUDED.severity,
    escalation_target = EXCLUDED.escalation_target,
    escalation_policy = EXCLUDED.escalation_policy,
    escalation_sla_minutes = EXCLUDED.escalation_sla_minutes,
    sort_order = EXCLUDED.sort_order,
    updated_at = NOW();

INSERT INTO agentops_evaluation_model_group_rules (
    model_version_id, group_id, weight_percent, min_value, target_value, warn_threshold, fail_threshold,
    aggregation, scenario_types, impact_mode, impact_weight_factor, normalization_enabled, normalization_override,
    is_hard_gate, hard_gate_mode, hard_gate_action, severity, escalation_target, escalation_policy,
    escalation_sla_minutes, is_included, sort_order
)
SELECT
    '92000000-0000-0000-0000-000000000004',
    group_id, weight_percent, min_value, target_value, warn_threshold, fail_threshold,
    aggregation, '["Генератор тестовых данных RAG","Прод"]'::jsonb, impact_mode, impact_weight_factor,
    normalization_enabled, normalization_override, is_hard_gate, hard_gate_mode, hard_gate_action,
    severity, escalation_target, escalation_policy, escalation_sla_minutes, is_included, sort_order
FROM agentops_evaluation_model_group_rules
WHERE model_version_id = '92000000-0000-0000-0000-000000000002'
ON CONFLICT (model_version_id, group_id) DO UPDATE SET
    weight_percent = EXCLUDED.weight_percent,
    warn_threshold = EXCLUDED.warn_threshold,
    fail_threshold = EXCLUDED.fail_threshold,
    scenario_types = EXCLUDED.scenario_types,
    updated_at = NOW();

INSERT INTO agentops_evaluation_model_metric_rules (
    model_version_id, metric_id, group_id, weight_percent, min_value, target_value, warn_threshold,
    fail_threshold, aggregation, scenario_types, impact_mode, impact_weight_factor, normalization_enabled,
    normalization_override, is_hard_gate, hard_gate_mode, hard_gate_action, severity, escalation_target,
    escalation_policy, escalation_sla_minutes, is_included, sort_order
)
SELECT
    '92000000-0000-0000-0000-000000000004',
    metric_id, group_id, weight_percent, min_value, target_value, warn_threshold, fail_threshold,
    aggregation, '["Генератор тестовых данных RAG","Прод"]'::jsonb, impact_mode, impact_weight_factor,
    normalization_enabled, normalization_override, is_hard_gate, hard_gate_mode, hard_gate_action,
    severity, escalation_target, escalation_policy, escalation_sla_minutes, is_included, sort_order
FROM agentops_evaluation_model_metric_rules
WHERE model_version_id = '92000000-0000-0000-0000-000000000002'
ON CONFLICT (model_version_id, metric_id) DO UPDATE SET
    group_id = EXCLUDED.group_id,
    weight_percent = EXCLUDED.weight_percent,
    target_value = EXCLUDED.target_value,
    warn_threshold = EXCLUDED.warn_threshold,
    fail_threshold = EXCLUDED.fail_threshold,
    scenario_types = EXCLUDED.scenario_types,
    is_hard_gate = EXCLUDED.is_hard_gate,
    hard_gate_mode = EXCLUDED.hard_gate_mode,
    hard_gate_action = EXCLUDED.hard_gate_action,
    severity = EXCLUDED.severity,
    escalation_target = EXCLUDED.escalation_target,
    escalation_policy = EXCLUDED.escalation_policy,
    escalation_sla_minutes = EXCLUDED.escalation_sla_minutes,
    updated_at = NOW();

UPDATE agentops_evaluation_model_metric_rules rules
SET warn_threshold = CASE metrics.code
        WHEN 'accuracy' THEN 0.880000
        WHEN 'completeness' THEN 0.850000
        WHEN 'hallucination_risk' THEN 0.050000
        ELSE rules.warn_threshold
    END,
    fail_threshold = CASE metrics.code
        WHEN 'accuracy' THEN 0.700000
        WHEN 'completeness' THEN 0.650000
        WHEN 'hallucination_risk' THEN 0.120000
        ELSE rules.fail_threshold
    END,
    weight_percent = CASE metrics.code
        WHEN 'accuracy' THEN 25.000
        WHEN 'completeness' THEN 20.000
        WHEN 'cost_per_run_usd' THEN 5.000
        ELSE rules.weight_percent
    END,
    updated_at = NOW()
FROM agentops_metric_definitions metrics
WHERE rules.metric_id = metrics.id
  AND rules.model_version_id = '92000000-0000-0000-0000-000000000004'
  AND metrics.code IN ('accuracy', 'completeness', 'hallucination_risk', 'cost_per_run_usd');

WITH agent_seed(model_id, agent_type) AS (
    VALUES
    ('92000000-0000-0000-0000-000000000001'::uuid, 'test-case-draft-generator'),
    ('92000000-0000-0000-0000-000000000001'::uuid, 'test-quality-gate'),
    ('92000000-0000-0000-0000-000000000001'::uuid, 'rbac-extractor'),
    ('92000000-0000-0000-0000-000000000001'::uuid, 'rag-test-data-generator'),
    ('92000000-0000-0000-0000-000000000001'::uuid, 'incident-commander'),
    ('92000000-0000-0000-0000-000000000001'::uuid, 'executive-governor'),
    ('92000000-0000-0000-0000-000000000003'::uuid, 'rag-test-data-generator')
)
INSERT INTO agentops_evaluation_profile_agent_types (model_id, agent_type, is_supported, added_by)
SELECT model_id, agent_type, TRUE, 'system'
FROM agent_seed
ON CONFLICT (model_id, agent_type) DO UPDATE SET
    is_supported = TRUE,
    added_by = EXCLUDED.added_by;

INSERT INTO agentops_evaluation_rule_environment_overrides (
    model_version_id, rule_id, rule_kind, environment, warn_threshold, fail_threshold,
    hard_gate_action, severity, escalation_target, escalation_policy, escalation_sla_minutes, updated_by
)
SELECT
    '92000000-0000-0000-0000-000000000004',
    rules.id,
    'metric',
    'Прод',
    CASE metrics.code
        WHEN 'p95_latency_sec' THEN 2.000000
        WHEN 'hallucination_risk' THEN 0.030000
        ELSE rules.warn_threshold
    END,
    CASE metrics.code
        WHEN 'p95_latency_sec' THEN 5.000000
        WHEN 'hallucination_risk' THEN 0.080000
        ELSE rules.fail_threshold
    END,
    rules.hard_gate_action,
    rules.severity,
    rules.escalation_target,
    rules.escalation_policy,
    rules.escalation_sla_minutes,
    'system'
FROM agentops_evaluation_model_metric_rules rules
JOIN agentops_metric_definitions metrics ON metrics.id = rules.metric_id
WHERE rules.model_version_id = '92000000-0000-0000-0000-000000000004'
  AND metrics.code IN ('p95_latency_sec', 'hallucination_risk')
ON CONFLICT (model_version_id, rule_id, rule_kind, environment) DO UPDATE SET
    warn_threshold = EXCLUDED.warn_threshold,
    fail_threshold = EXCLUDED.fail_threshold,
    hard_gate_action = EXCLUDED.hard_gate_action,
    severity = EXCLUDED.severity,
    escalation_target = EXCLUDED.escalation_target,
    escalation_policy = EXCLUDED.escalation_policy,
    escalation_sla_minutes = EXCLUDED.escalation_sla_minutes,
    updated_by = EXCLUDED.updated_by,
    updated_at = NOW();

UPDATE agentops_evaluation_models models
SET override_count_cache = counts.override_count,
    updated_at = NOW()
FROM (
    SELECT versions.model_id, COUNT(overrides.id)::INTEGER AS override_count
    FROM agentops_evaluation_model_versions versions
    LEFT JOIN agentops_evaluation_rule_environment_overrides overrides
      ON overrides.model_version_id = versions.id
    WHERE versions.id IN (
        '92000000-0000-0000-0000-000000000002',
        '92000000-0000-0000-0000-000000000004'
    )
    GROUP BY versions.model_id
) counts
WHERE models.id = counts.model_id;
