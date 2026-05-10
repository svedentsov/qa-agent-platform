ALTER TABLE agentops_signal_quality_rules
    DROP CONSTRAINT IF EXISTS chk_agentops_signal_quality_rules_condition;

ALTER TABLE agentops_signal_quality_rules
    ADD CONSTRAINT chk_agentops_signal_quality_rules_condition
        CHECK (condition_type IN (
            'must_be_present',
            'gte',
            'lte_signal',
            'matches_model_pricing',
            'conditional_present',
            'equals',
            'must_equal'
        ));

WITH signal_seed (
    id, code, display_name, category, source_code, data_type, unit, frequency, is_required,
    description, owner, domains, derived_signal_codes, source_signal_codes, formula, formula_config, quality_status
) AS (
    VALUES
    ('60000000-0000-0000-0000-000000000301'::uuid, 'prompt', 'Содержимое запроса', 'prompt_logs', 'prompt_logs', 'json', 'json', 'per_run', TRUE,
     'Полное содержимое prompt/request, собранное для инспектора запуска.', 'agentops', '["Prompt","Audit"]'::jsonb,
     '[]'::jsonb, '[]'::jsonb, NULL, '{"operator":"capture","source":"input_payload"}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000302'::uuid, 'response', 'Содержимое ответа LLM', 'model_response', 'model_response', 'json', 'json', 'per_run', TRUE,
     'Итоговый ответ модели или агента, собранный для инспектора запуска.', 'ml-quality', '["Answer","Audit"]'::jsonb,
     '[]'::jsonb, '[]'::jsonb, NULL, '{"operator":"capture","source":"output_result"}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000303'::uuid, 'tool_calls', 'Вызовы инструментов', 'tooling', 'tool_execution_traces', 'json', 'json', 'per_run', TRUE,
     'Содержимое вызовов инструментов, связанных с запуском.', 'agentops', '["Tooling","Trace"]'::jsonb,
     '["tool_call_count"]'::jsonb, '[]'::jsonb, NULL, '{"operator":"capture","source":"tool_calls"}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000304'::uuid, 'tool_results', 'Результаты инструментов', 'tooling', 'tool_execution_traces', 'json', 'json', 'per_run', FALSE,
     'Результаты, возвращённые инструментами во время запуска.', 'agentops', '["Tooling","Trace"]'::jsonb,
     '["tool_success_rate"]'::jsonb, '["tool_calls"]'::jsonb, NULL, '{"operator":"capture","source":"tool_results"}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000305'::uuid, 'citations', 'Цитаты', 'model_response', 'model_response', 'json', 'json', 'per_run', FALSE,
     'Объекты цитирования и ссылки на источники, приложенные к итоговому ответу.', 'ml-quality', '["Grounding","Knowledge"]'::jsonb,
     '["citation_count","citation_coverage_pct"]'::jsonb, '[]'::jsonb, NULL, '{"operator":"extract","source":"citations"}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000306'::uuid, 'requirement_links', 'Связи с требованиями', 'traceability', 'traceability_graph', 'json', 'json', 'per_run', FALSE,
     'Связи с требованиями и доказательствами, обнаруженные для запуска.', 'governance', '["Traceability","Compliance"]'::jsonb,
     '["requirement_link_count","traceability_pct"]'::jsonb, '[]'::jsonb, NULL, '{"operator":"extract","source":"requirement_links"}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000307'::uuid, 'reviewer_flags', 'Флаги ревьюера', 'human_review', 'reviewer_feedback', 'json', 'json', 'per_run', FALSE,
     'Флаги ревьюера, комментарии и маркеры ручного внимания.', 'qa-team', '["Quality","Human"]'::jsonb,
     '["review_acceptance_rate","human_override_rate"]'::jsonb, '[]'::jsonb, NULL, '{"operator":"capture","source":"reviewer_flags"}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000308'::uuid, 'guardrail_results', 'Результаты защитных правил', 'security', 'model_response', 'json', 'json', 'per_run', FALSE,
     'Результаты проверок политик, токсичности, jailbreak и безопасности.', 'ml-quality', '["Safety","Governance"]'::jsonb,
     '["policy_violation_rate"]'::jsonb, '[]'::jsonb, NULL, '{"operator":"capture","source":"guardrails"}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000309'::uuid, 'token_usage', 'Использование токенов', 'tokens', 'llm_telemetry', 'json', 'json', 'per_run', TRUE,
     'Сводка по токенам запроса, ответа и общему расходу токенов.', 'data-eng', '["GenAI","Cost"]'::jsonb,
     '["total_tokens","prompt_tokens","completion_tokens"]'::jsonb, '["prompt_tokens","completion_tokens","total_tokens"]'::jsonb, NULL, '{"operator":"bundle","inputs":["prompt_tokens","completion_tokens","total_tokens"]}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000310'::uuid, 'structured_output', 'Флаг структурированного вывода', 'model_response', 'model_response', 'boolean', 'bool', 'per_run', TRUE,
     'Показывает, соответствует ли итоговый ответ ожидаемой схеме структурированного вывода.', 'ml-quality', '["Quality","Schema"]'::jsonb,
     '["structured_output_adherence"]'::jsonb, '[]'::jsonb, NULL, '{"operator":"validate","source":"schema"}'::jsonb, 'attention'),
    ('60000000-0000-0000-0000-000000000311'::uuid, 'long_answer', 'Флаг длинного ответа', 'model_response', 'model_response', 'boolean', 'bool', 'per_run', FALSE,
     'Флаг, показывающий, что сгенерированный ответ превысил настроенный бюджет длины.', 'ml-quality', '["Answer","Readability"]'::jsonb,
     '["readability_score"]'::jsonb, '["response"]'::jsonb, NULL, '{"operator":"derive","source":"response_length"}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000312'::uuid, 'language', 'Язык', 'model_response', 'model_response', 'string', 'string', 'per_run', FALSE,
     'Обнаруженный или запрошенный язык ответа.', 'ml-quality', '["Localization"]'::jsonb,
     '["language_match_rate"]'::jsonb, '[]'::jsonb, NULL, '{"operator":"extract","source":"payload"}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000313'::uuid, 'intent', 'Намерение', 'prompt_logs', 'prompt_logs', 'string', 'string', 'per_run', FALSE,
     'Классифицированное намерение пользователя для запуска.', 'agentops', '["Routing","Prompt"]'::jsonb,
     '["routing_accuracy"]'::jsonb, '[]'::jsonb, NULL, '{"operator":"classify","source":"prompt"}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000314'::uuid, 'routing_decision', 'Решение маршрутизации', 'governance', 'scenario_runner', 'string', 'string', 'per_run', FALSE,
     'Решение маршрутизации или эскалации, сформированное во время запуска.', 'agentops', '["Routing","Escalation"]'::jsonb,
     '["escalation_rate"]'::jsonb, '[]'::jsonb, NULL, '{"operator":"capture","source":"routing"}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000315'::uuid, 'user_sentiment', 'Настроение пользователя', 'prompt_logs', 'prompt_logs', 'string', 'string', 'per_run', FALSE,
     'Обнаруженное настроение пользователя для метрик приоритизации и качества ответа.', 'agentops', '["CX","Prompt"]'::jsonb,
     '["sentiment_handling_score"]'::jsonb, '[]'::jsonb, NULL, '{"operator":"classify","source":"prompt"}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000316'::uuid, 'session_id', 'ID сессии', 'prompt_logs', 'prompt_logs', 'string', 'string', 'per_run', FALSE,
     'Идентификатор диалога или сессии для группировки связанных запусков.', 'agentops', '["Grouping","Audit"]'::jsonb,
     '[]'::jsonb, '[]'::jsonb, NULL, '{"operator":"capture","source":"session"}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000317'::uuid, 'customer_tier', 'Уровень клиента', 'prompt_logs', 'prompt_logs', 'string', 'string', 'per_run', TRUE,
     'Сегмент или уровень клиента, необходимый для интерпретации качества поддержки.', 'support-ops', '["CX","Support"]'::jsonb,
     '["priority_handling_score"]'::jsonb, '[]'::jsonb, NULL, '{"operator":"capture","source":"customer_context"}'::jsonb, 'attention'),
    ('60000000-0000-0000-0000-000000000318'::uuid, 'ab_test_bucket', 'A/B сегмент', 'prompt_logs', 'prompt_logs', 'string', 'string', 'per_run', TRUE,
     'Сегмент эксперимента, необходимый для сравнения поведения prompt и модели.', 'product-analytics', '["Experiment","Prompt"]'::jsonb,
     '["experiment_quality_delta"]'::jsonb, '[]'::jsonb, NULL, '{"operator":"capture","source":"experiment_context"}'::jsonb, 'attention')
)
INSERT INTO agentops_raw_signals (
    id, code, display_name, category, source_id, data_type, unit, frequency, is_required,
    description, owner, domains, derived_signal_codes, source_signal_codes, formula, formula_config,
    sample_values, quality_status, missing_rate, freshness_seconds, volume_7d, volume_24h,
    volume_7d_avg, duplicate_rate, volume_delta_percent, signal_type, status, last_seen_at,
    quality_thresholds, changed_by
)
SELECT
    signal_seed.id,
    signal_seed.code,
    signal_seed.display_name,
    signal_seed.category,
    sources.id,
    signal_seed.data_type,
    signal_seed.unit,
    signal_seed.frequency,
    signal_seed.is_required,
    signal_seed.description,
    signal_seed.owner,
    signal_seed.domains,
    signal_seed.derived_signal_codes,
    signal_seed.source_signal_codes,
    signal_seed.formula,
    signal_seed.formula_config,
    '[]'::jsonb,
    signal_seed.quality_status,
    0.0005,
    120,
    100000,
    14000,
    14000,
    0.0001,
    0.0000,
    CASE WHEN jsonb_array_length(signal_seed.source_signal_codes) > 0 THEN 'derived' ELSE 'raw' END,
    'active',
    NOW(),
    '{
      "missingRateWarning": 0.0002,
      "missingRateCritical": 0.0050,
      "freshnessWarningSeconds": 300,
      "freshnessCriticalSeconds": 900,
      "volumeDeltaWarningPercent": 20
    }'::jsonb,
    'agentops-run-inspector-contract'
FROM signal_seed
JOIN agentops_signal_sources sources ON sources.code = signal_seed.source_code
ON CONFLICT (code) DO UPDATE SET
    display_name = EXCLUDED.display_name,
    category = EXCLUDED.category,
    source_id = EXCLUDED.source_id,
    data_type = EXCLUDED.data_type,
    unit = EXCLUDED.unit,
    frequency = EXCLUDED.frequency,
    is_required = EXCLUDED.is_required,
    description = EXCLUDED.description,
    owner = EXCLUDED.owner,
    domains = EXCLUDED.domains,
    derived_signal_codes = EXCLUDED.derived_signal_codes,
    source_signal_codes = EXCLUDED.source_signal_codes,
    formula = EXCLUDED.formula,
    formula_config = EXCLUDED.formula_config,
    signal_type = EXCLUDED.signal_type,
    status = EXCLUDED.status,
    quality_status = EXCLUDED.quality_status,
    changed_by = EXCLUDED.changed_by,
    updated_at = NOW();

WITH rule_seed (
    id, code, name, description, signal_code, condition_type, condition_config,
    severity, action, domain, group_code, metric_codes
) AS (
    VALUES
    ('71000000-0000-0000-0000-000000000174'::uuid, 'structured_output_required', 'Структурированный вывод обязателен',
     'Структурированный вывод обязателен перед расчётом метрик, зависящих от схемы ответа.', 'structured_output', 'equals',
     '{"expected":true}'::jsonb, 'critical', 'block_metric_calculation', 'governance', 'governance',
     '["structured_output_adherence","schema_validity"]'::jsonb)
)
INSERT INTO agentops_signal_quality_rules (
    id, code, name, description, signal_code, condition_type, condition_config,
    severity, action, domain, group_id, metric_codes, enabled, changed_by
)
SELECT
    rule_seed.id,
    rule_seed.code,
    rule_seed.name,
    rule_seed.description,
    rule_seed.signal_code,
    rule_seed.condition_type,
    rule_seed.condition_config,
    rule_seed.severity,
    rule_seed.action,
    rule_seed.domain,
    groups.id,
    rule_seed.metric_codes,
    TRUE,
    'agentops-run-inspector-contract'
FROM rule_seed
LEFT JOIN agentops_signal_quality_rule_groups groups ON groups.code = rule_seed.group_code
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    signal_code = EXCLUDED.signal_code,
    condition_type = EXCLUDED.condition_type,
    condition_config = EXCLUDED.condition_config,
    severity = EXCLUDED.severity,
    action = EXCLUDED.action,
    domain = EXCLUDED.domain,
    group_id = EXCLUDED.group_id,
    metric_codes = EXCLUDED.metric_codes,
    enabled = EXCLUDED.enabled,
    changed_by = EXCLUDED.changed_by,
    updated_at = NOW();

UPDATE agentops_signal_quality_profiles
SET rule_codes = (
        SELECT to_jsonb(array_agg(DISTINCT value ORDER BY value))
        FROM (
            SELECT jsonb_array_elements_text(COALESCE(agentops_signal_quality_profiles.rule_codes, '[]'::jsonb)) AS value
            UNION ALL
            SELECT 'structured_output_required'
        ) merged
    ),
    updated_at = NOW()
WHERE code IN ('default', 'support-quality', 'release-readiness');
