WITH signal_seed (
    id, code, display_name, description, unit
) AS (
    VALUES
        (
            '60000000-0000-0000-0000-000000000501'::uuid,
            'total_test_cases',
            'Тест-кейсы в проекте',
            'Количество тест-кейсов, фактически загруженных quality gate из выбранного TMS-проекта.',
            'count'
        ),
        (
            '60000000-0000-0000-0000-000000000502'::uuid,
            'passed_tests',
            'Успешные тесты',
            'Количество успешных тестов, явно переданных quality gate для оцениваемого релиза.',
            'count'
        ),
        (
            '60000000-0000-0000-0000-000000000503'::uuid,
            'failed_tests',
            'Неуспешные тесты',
            'Количество неуспешных тестов, явно переданных quality gate для оцениваемого релиза.',
            'count'
        ),
        (
            '60000000-0000-0000-0000-000000000504'::uuid,
            'skipped_tests',
            'Пропущенные тесты',
            'Количество пропущенных тестов, явно переданных quality gate для оцениваемого релиза.',
            'count'
        ),
        (
            '60000000-0000-0000-0000-000000000505'::uuid,
            'pass_rate_percent',
            'Процент успешных тестов',
            'Фактическая доля passed среди passed, failed и skipped, выраженная в процентах.',
            'percent'
        ),
        (
            '60000000-0000-0000-0000-000000000506'::uuid,
            'coverage_score_percent',
            'Оценка покрытия quality gate',
            'Детерминированная оценка полноты набора тестов по объёму, типам и приоритетам.',
            'score'
        ),
        (
            '60000000-0000-0000-0000-000000000507'::uuid,
            'automation_score_percent',
            'Оценка автоматизации quality gate',
            'Детерминированная оценка доли автоматизированных тест-кейсов проекта.',
            'score'
        ),
        (
            '60000000-0000-0000-0000-000000000508'::uuid,
            'overall_quality_score',
            'Итоговая готовность релиза',
            'Взвешенная детерминированная оценка quality gate по pass rate, покрытию, балансу, автоматизации и приоритетам.',
            'score'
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
    'quality_gate_runtime',
    sources.id,
    'number',
    signal_seed.unit,
    'per_run',
    FALSE,
    signal_seed.description,
    'test-quality-gate',
    '["Quality","Coverage","BusinessValue"]'::jsonb,
    '[]'::jsonb,
    '[]'::jsonb,
    NULL,
    jsonb_build_object(
        'operator', 'payload_value',
        'keys', jsonb_build_array(signal_seed.code),
        'valueType', 'number'
    ),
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
    'test-quality-gate-runtime'
FROM signal_seed
JOIN agentops_signal_sources sources ON sources.code = 'ci_cd_test_results'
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
    formula_config = EXCLUDED.formula_config,
    signal_type = EXCLUDED.signal_type,
    status = EXCLUDED.status,
    changed_by = EXCLUDED.changed_by,
    updated_at = NOW();

UPDATE agentops_metric_definitions
SET formula = 'overall_quality_score',
    formula_config = COALESCE(formula_config, '{}'::jsonb)
            || jsonb_build_object(
                'expression', 'overall_quality_score',
                'sourceType', 'quality_gate_runtime',
                'description', 'Deterministic test-quality-gate overall score on the 0-100 scale'
            ),
    source_type = 'quality_gate_runtime',
    changed_by = 'test-quality-gate-runtime',
    updated_at = NOW()
WHERE code = 'release_readiness_score';

WITH link_seed(metric_code, signal_code, role, confidence) AS (
    VALUES
        ('release_readiness_score', 'overall_quality_score', 'primary', 0.999::numeric),
        ('release_readiness_score', 'total_test_cases', 'supporting', 0.990::numeric),
        ('release_readiness_score', 'passed_tests', 'supporting', 0.990::numeric),
        ('release_readiness_score', 'failed_tests', 'supporting', 0.990::numeric),
        ('release_readiness_score', 'skipped_tests', 'supporting', 0.990::numeric),
        ('release_readiness_score', 'pass_rate_percent', 'supporting', 0.990::numeric),
        ('release_readiness_score', 'coverage_score_percent', 'supporting', 0.990::numeric),
        ('release_readiness_score', 'automation_score_percent', 'supporting', 0.990::numeric)
)
INSERT INTO agentops_raw_signal_metric_links (signal_id, metric_id, role, confidence)
SELECT
    signals.id,
    metrics.id,
    link_seed.role,
    link_seed.confidence
FROM link_seed
JOIN agentops_raw_signals signals ON signals.code = link_seed.signal_code
JOIN agentops_metric_definitions metrics ON metrics.code = link_seed.metric_code
ON CONFLICT (signal_id, metric_id, role) DO UPDATE SET
    confidence = EXCLUDED.confidence;
