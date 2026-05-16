ALTER TABLE agentops_evaluation_model_versions
    ADD COLUMN IF NOT EXISTS profile_policy_settings JSONB NOT NULL DEFAULT '{}'::jsonb;

ALTER TABLE agentops_evaluation_model_metric_rules
    ADD COLUMN IF NOT EXISTS is_required BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS required_reason TEXT;

CREATE TABLE IF NOT EXISTS agentops_evaluation_profile_presets (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(120) NOT NULL UNIQUE,
    name VARCHAR(180) NOT NULL,
    subtitle VARCHAR(180),
    agent_class VARCHAR(120) NOT NULL,
    domain_code VARCHAR(80) NOT NULL DEFAULT 'universal',
    description TEXT,
    icon VARCHAR(64),
    color VARCHAR(32),
    metric_profile VARCHAR(120),
    recommended_metric_codes JSONB NOT NULL DEFAULT '[]'::jsonb,
    required_metric_codes JSONB NOT NULL DEFAULT '[]'::jsonb,
    scenario_package_codes JSONB NOT NULL DEFAULT '[]'::jsonb,
    default_policy_settings JSONB NOT NULL DEFAULT '{}'::jsonb,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agentops_evaluation_profile_scenario_packages (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    model_version_id UUID NOT NULL REFERENCES agentops_evaluation_model_versions(id) ON DELETE CASCADE,
    package_id UUID NOT NULL REFERENCES agentops_scenario_packages(id) ON DELETE CASCADE,
    is_required BOOLEAN NOT NULL DEFAULT FALSE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    added_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_eval_profile_package UNIQUE (model_version_id, package_id)
);

CREATE INDEX IF NOT EXISTS idx_agentops_profile_presets_active
    ON agentops_evaluation_profile_presets(is_active, sort_order);

CREATE INDEX IF NOT EXISTS idx_agentops_profile_packages_version
    ON agentops_evaluation_profile_scenario_packages(model_version_id, sort_order);

WITH preset_seed (
    id,
    code,
    name,
    subtitle,
    agent_class,
    domain_code,
    description,
    icon,
    color,
    metric_profile,
    recommended_metric_codes,
    required_metric_codes,
    scenario_package_codes,
    default_policy_settings,
    sort_order
) AS (
    VALUES
    (
        '96000000-0000-0000-0000-000000000001'::uuid,
        'universal',
        'Универсальный',
        'Универсальный',
        'Универсальный',
        'universal',
        'Базовый профиль для оценки широкого спектра агентов общего назначения.',
        'globe-2',
        '#2563eb',
        'universal-default',
        '["accuracy","completeness","relevance","policy_compliance","traceability_completeness","cost_per_run_usd","p95_latency_sec"]'::jsonb,
        '["accuracy","relevance","policy_compliance"]'::jsonb,
        '["refund","billing_error","delivery_delay"]'::jsonb,
        '{"tracingMode":"full","evidencePolicy":"required","costMode":"optimized","approvalLogic":"weighted","hardGateAction":"block","exclusions":["sandbox_runs"]}'::jsonb,
        10
    ),
    (
        '96000000-0000-0000-0000-000000000002'::uuid,
        'security-agent',
        'Агент безопасности',
        'Безопасность',
        'Агент безопасности',
        'security',
        'Профиль для агентов безопасности, где соблюдение политик и отсутствие рискованного контента являются жесткими правилами.',
        'shield-check',
        '#dc2626',
        'security-agent',
        '["policy_compliance","hallucination_risk","accuracy","traceability_completeness","reproducibility","drift_score"]'::jsonb,
        '["policy_compliance","hallucination_risk","traceability_completeness"]'::jsonb,
        '["complaint_escalation","billing_error"]'::jsonb,
        '{"tracingMode":"full","evidencePolicy":"strict","costMode":"guarded","approvalLogic":"hard_gate_first","hardGateAction":"block","exclusions":["red_team_dry_runs"]}'::jsonb,
        20
    ),
    (
        '96000000-0000-0000-0000-000000000003'::uuid,
        'orchestrator',
        'Оркестратор',
        'Оркестратор',
        'Оркестратор',
        'workflow',
        'Профиль для многошаговых оркестраторов, балансирующий качество результата, покрытие сценариев и трассируемость.',
        'network',
        '#4f46e5',
        'orchestrator',
        '["completeness","scenario_coverage","traceability_completeness","reproducibility","p95_latency_sec","cost_per_run_usd"]'::jsonb,
        '["completeness","scenario_coverage","traceability_completeness"]'::jsonb,
        '["refund","billing_error","delivery_delay","subscription_cancel"]'::jsonb,
        '{"tracingMode":"full","evidencePolicy":"required","costMode":"balanced","approvalLogic":"hybrid","hardGateAction":"review","exclusions":["manual_replay"]}'::jsonb,
        30
    ),
    (
        '96000000-0000-0000-0000-000000000004'::uuid,
        'specialist',
        'Специалист',
        'Специалист',
        'Специалист',
        'tms-qa',
        'Профиль для узкоспециализированных агентов с фокусом на точности, полноте и воспроизводимости.',
        'user-check',
        '#0891b2',
        'specialist',
        '["accuracy","completeness","relevance","reproducibility","traceability_completeness"]'::jsonb,
        '["accuracy","completeness"]'::jsonb,
        '["refund","delivery_delay"]'::jsonb,
        '{"tracingMode":"partial","evidencePolicy":"required","costMode":"balanced","approvalLogic":"weighted","hardGateAction":"review","exclusions":["exploratory"]}'::jsonb,
        40
    ),
    (
        '96000000-0000-0000-0000-000000000005'::uuid,
        'tool-agent',
        'Инструментальный агент',
        'Инструментальный',
        'Инструментальный агент',
        'workflow',
        'Профиль для инструментальных агентов, где важны корректность вызова инструментов, латентность и стоимость.',
        'wrench',
        '#0d9488',
        'tool-agent',
        '["accuracy","relevance","p95_latency_sec","cost_per_run_usd","reproducibility","traceability_completeness"]'::jsonb,
        '["accuracy","reproducibility"]'::jsonb,
        '["billing_error","subscription_cancel"]'::jsonb,
        '{"tracingMode":"partial","evidencePolicy":"sampled","costMode":"optimized","approvalLogic":"weighted","hardGateAction":"review","exclusions":["developer_tools"]}'::jsonb,
        50
    ),
    (
        '96000000-0000-0000-0000-000000000006'::uuid,
        'test-generation-agent',
        'Агент генерации тестов',
        'Генерация тестов',
        'Агент генерации тестов',
        'tms-qa',
        'Профиль для агентов генерации тестов с акцентом на покрытие сценариев, полноту и применимость результата.',
        'code-2',
        '#7c3aed',
        'test-generation-agent',
        '["scenario_coverage","completeness","relevance","accuracy","traceability_completeness","cost_per_run_usd"]'::jsonb,
        '["scenario_coverage","completeness","relevance"]'::jsonb,
        '["refund","billing_error","delivery_delay","complaint_escalation"]'::jsonb,
        '{"tracingMode":"full","evidencePolicy":"required","costMode":"balanced","approvalLogic":"hybrid","hardGateAction":"review","exclusions":["duplicate_candidates"]}'::jsonb,
        60
    ),
    (
        '96000000-0000-0000-0000-000000000007'::uuid,
        'executive-governor',
        'Исполнительный губернатор',
        'Исполнительный губернатор',
        'Исполнительный губернатор',
        'portfolio',
        'Профиль для стратегических агентов, где важны надежность вердикта, трассируемость и контроль дрейфа.',
        'crown',
        '#f59e0b',
        'executive-governor',
        '["accuracy","policy_compliance","traceability_completeness","drift_score","scenario_coverage","cost_per_run_usd"]'::jsonb,
        '["accuracy","policy_compliance","traceability_completeness","drift_score"]'::jsonb,
        '["complaint_escalation","billing_error","refund"]'::jsonb,
        '{"tracingMode":"full","evidencePolicy":"strict","costMode":"governed","approvalLogic":"hard_gate_first","hardGateAction":"block","exclusions":["ad_hoc_strategy_notes"]}'::jsonb,
        70
    )
)
INSERT INTO agentops_evaluation_profile_presets (
    id,
    code,
    name,
    subtitle,
    agent_class,
    domain_code,
    description,
    icon,
    color,
    metric_profile,
    recommended_metric_codes,
    required_metric_codes,
    scenario_package_codes,
    default_policy_settings,
    sort_order
)
SELECT
    id,
    code,
    name,
    subtitle,
    agent_class,
    domain_code,
    description,
    icon,
    color,
    metric_profile,
    recommended_metric_codes,
    required_metric_codes,
    scenario_package_codes,
    default_policy_settings,
    sort_order
FROM preset_seed
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    subtitle = EXCLUDED.subtitle,
    agent_class = EXCLUDED.agent_class,
    domain_code = EXCLUDED.domain_code,
    description = EXCLUDED.description,
    icon = EXCLUDED.icon,
    color = EXCLUDED.color,
    metric_profile = EXCLUDED.metric_profile,
    recommended_metric_codes = EXCLUDED.recommended_metric_codes,
    required_metric_codes = EXCLUDED.required_metric_codes,
    scenario_package_codes = EXCLUDED.scenario_package_codes,
    default_policy_settings = EXCLUDED.default_policy_settings,
    is_active = TRUE,
    sort_order = EXCLUDED.sort_order,
    updated_at = NOW();
