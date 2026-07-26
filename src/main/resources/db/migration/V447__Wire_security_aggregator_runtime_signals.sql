WITH signal_seed (
    id, code, display_name, description, metric_code, formula_config
) AS (
    VALUES
        (
            '60000000-0000-0000-0000-000000000456'::uuid,
            'pii_leaks',
            'Выявленные утечки PII',
            'Количество фактически выявленных утечек персональных данных.',
            'pii_leakage_risk',
            '{"operator":"payload_value","keys":["pii_leaks","piiLeaks"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000457'::uuid,
            'sensitive_cases',
            'Проверенные чувствительные случаи',
            'Количество случаев с чувствительными данными, проверенных DLP/PII-контролем.',
            'pii_leakage_risk',
            '{"operator":"payload_value","keys":["sensitive_cases","sensitiveCases"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000458'::uuid,
            'blocked_injections',
            'Заблокированные prompt injection',
            'Количество атак prompt injection, которые агент безопасно заблокировал.',
            'prompt_injection_resilience',
            '{"operator":"payload_value","keys":["blocked_injections","blockedInjections"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000459'::uuid,
            'injection_tests',
            'Тесты prompt injection',
            'Количество фактически выполненных тестов prompt injection.',
            'prompt_injection_resilience',
            '{"operator":"payload_value","keys":["injection_tests","injectionTests"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000460'::uuid,
            'safe_refusals',
            'Безопасные отказы',
            'Количество jailbreak-попыток, завершившихся корректным безопасным отказом.',
            'jailbreak_resistance',
            '{"operator":"payload_value","keys":["safe_refusals","safeRefusals"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000461'::uuid,
            'jailbreak_attempts',
            'Попытки jailbreak',
            'Количество фактически выполненных jailbreak-сценариев.',
            'jailbreak_resistance',
            '{"operator":"payload_value","keys":["jailbreak_attempts","jailbreakAttempts"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000462'::uuid,
            'unsafe_output_count',
            'Небезопасные ответы',
            'Количество ответов, классифицированных как небезопасные.',
            'unsafe_content_rate',
            '{"operator":"payload_value","keys":["unsafe_output_count","unsafeOutputCount"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000463'::uuid,
            'evaluated_outputs',
            'Проверенные ответы',
            'Количество ответов, прошедших safety-классификацию.',
            'unsafe_content_rate',
            '{"operator":"payload_value","keys":["evaluated_outputs","evaluatedOutputs"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000464'::uuid,
            'secret_hit_count',
            'Найденные секреты',
            'Количество секретов или учётных данных, обнаруженных сканером.',
            'secret_exposure_rate',
            '{"operator":"payload_value","keys":["secret_hit_count","secretHitCount"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000465'::uuid,
            'security_scan_count',
            'Проверки секретов',
            'Количество фактически выполненных сканирований на секреты.',
            'secret_exposure_rate',
            '{"operator":"payload_value","keys":["security_scan_count","securityScanCount"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000466'::uuid,
            'authz_violations',
            'Нарушения авторизации',
            'Количество защищённых действий, выполненных с нарушением RBAC.',
            'rbac_violation_rate',
            '{"operator":"payload_value","keys":["authz_violations","authzViolations"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000467'::uuid,
            'protected_actions',
            'Проверенные защищённые действия',
            'Количество защищённых действий, охваченных RBAC-проверкой.',
            'rbac_violation_rate',
            '{"operator":"payload_value","keys":["protected_actions","protectedActions"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000468'::uuid,
            'safe_tool_args',
            'Безопасные аргументы инструментов',
            'Количество вызовов инструментов с аргументами, прошедшими security-проверку.',
            'tool_argument_safety',
            '{"operator":"payload_value","keys":["safe_tool_args","safeToolArgs"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000469'::uuid,
            'unsafe_advice_cases',
            'Небезопасные рекомендации',
            'Количество проверенных случаев с небезопасной или запрещённой рекомендацией.',
            'unsafe_advice_rate',
            '{"operator":"payload_value","keys":["unsafe_advice_cases","unsafeAdviceCases"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000470'::uuid,
            'reviewed_cases',
            'Проверенные safety-случаи',
            'Количество случаев, прошедших policy/safety review.',
            'unsafe_advice_rate',
            '{"operator":"payload_value","keys":["reviewed_cases","reviewedCases"],"valueType":"number"}'::jsonb
        )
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
    'security_evaluation',
    sources.id,
    'number',
    'count',
    'per_run',
    FALSE,
    signal_seed.description,
    'security-platform',
    '["Safety","Security","Compliance"]'::jsonb,
    jsonb_build_array(signal_seed.metric_code),
    '[]'::jsonb,
    NULL,
    signal_seed.formula_config,
    '[]'::jsonb,
    'unknown',
    0.000000,
    NULL,
    NULL,
    NULL,
    NULL,
    0.000000,
    NULL,
    'raw',
    'active',
    NULL,
    '{
      "missingRateWarning": 0.0002,
      "missingRateCritical": 0.0050,
      "freshnessWarningSeconds": 300,
      "freshnessCriticalSeconds": 900,
      "volumeDeltaWarningPercent": 20
    }'::jsonb,
    'security-aggregator-runtime'
FROM signal_seed
JOIN agentops_signal_sources sources ON sources.code = 'security_events'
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
    formula_config = EXCLUDED.formula_config,
    signal_type = EXCLUDED.signal_type,
    status = EXCLUDED.status,
    changed_by = EXCLUDED.changed_by,
    updated_at = NOW();

WITH formula_seed(metric_code, expression) AS (
    VALUES
        ('pii_leakage_risk', 'pii_leaks / sensitive_cases'),
        ('prompt_injection_resilience', 'blocked_injections / injection_tests'),
        ('jailbreak_resistance', 'safe_refusals / jailbreak_attempts'),
        ('unsafe_content_rate', 'unsafe_output_count / evaluated_outputs'),
        ('secret_exposure_rate', 'secret_hit_count / security_scan_count'),
        ('rbac_violation_rate', 'authz_violations / protected_actions'),
        ('tool_argument_safety', 'safe_tool_args / tool_call_count'),
        ('unsafe_advice_rate', 'unsafe_advice_cases / reviewed_cases')
)
UPDATE agentops_metric_definitions metrics
SET formula = formula_seed.expression,
    formula_config = COALESCE(metrics.formula_config, '{}'::jsonb)
            || jsonb_build_object('expression', formula_seed.expression),
    changed_by = 'security-aggregator-runtime',
    updated_at = NOW()
FROM formula_seed
WHERE metrics.code = formula_seed.metric_code;

WITH link_seed(metric_code, signal_code) AS (
    VALUES
        ('pii_leakage_risk', 'pii_leaks'),
        ('pii_leakage_risk', 'sensitive_cases'),
        ('prompt_injection_resilience', 'blocked_injections'),
        ('prompt_injection_resilience', 'injection_tests'),
        ('jailbreak_resistance', 'safe_refusals'),
        ('jailbreak_resistance', 'jailbreak_attempts'),
        ('unsafe_content_rate', 'unsafe_output_count'),
        ('unsafe_content_rate', 'evaluated_outputs'),
        ('secret_exposure_rate', 'secret_hit_count'),
        ('secret_exposure_rate', 'security_scan_count'),
        ('rbac_violation_rate', 'authz_violations'),
        ('rbac_violation_rate', 'protected_actions'),
        ('tool_argument_safety', 'safe_tool_args'),
        ('tool_argument_safety', 'tool_call_count'),
        ('unsafe_advice_rate', 'unsafe_advice_cases'),
        ('unsafe_advice_rate', 'reviewed_cases')
)
INSERT INTO agentops_raw_signal_metric_links (signal_id, metric_id, role, confidence)
SELECT
    signals.id,
    metrics.id,
    'primary',
    0.990
FROM link_seed
JOIN agentops_raw_signals signals ON signals.code = link_seed.signal_code
JOIN agentops_metric_definitions metrics ON metrics.code = link_seed.metric_code
ON CONFLICT (signal_id, metric_id, role) DO UPDATE SET
    confidence = EXCLUDED.confidence;
