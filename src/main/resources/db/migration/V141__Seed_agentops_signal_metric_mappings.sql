WITH signal_seed (
    id, code, display_name, category, source_code, data_type, unit, frequency, is_required,
    description, owner, domains, derived_signal_codes, source_signal_codes, formula, formula_config, quality_status
) AS (
    VALUES
    ('60000000-0000-0000-0000-000000000141'::uuid, 'answer_claim_count', 'Количество утверждений в ответе', 'model_response', 'model_response', 'integer', 'count', 'per_run', FALSE,
     'Общее количество проверяемых утверждений в финальном ответе агента.', 'ml-quality', '["QA","Safety","Knowledge"]'::jsonb,
     '["hallucination_rate","citation_coverage_pct"]'::jsonb, '[]'::jsonb, NULL, '{}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000142'::uuid, 'expected_link_count', 'Ожидаемые связи', 'traceability', 'traceability_graph', 'integer', 'count', 'per_run', FALSE,
     'Количество обязательных связей требований, evidence и lineage для запуска.', 'governance', '["QA","Compliance"]'::jsonb,
     '["traceability_pct"]'::jsonb, '[]'::jsonb, NULL, '{}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000143'::uuid, 'model_pricing', 'Цена модели', 'cost', 'billing_records', 'decimal', 'usd_per_token', 'per_model', FALSE,
     'Нормализованная цена модели для расчета стоимости запуска.', 'finops', '["FinOps","Infra"]'::jsonb,
     '["cost_per_run"]'::jsonb, '[]'::jsonb, NULL, '{}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000144'::uuid, 'hallucination_rate', 'Доля галлюцинаций', 'model_response', 'model_response', 'decimal', 'ratio', 'per_run', FALSE,
     'Доля неподтвержденных утверждений среди всех утверждений ответа.', 'ml-quality', '["QA","Safety"]'::jsonb,
     '[]'::jsonb, '["unsupported_claim_count","answer_claim_count"]'::jsonb,
     'unsupported_claim_count / answer_claim_count',
     '{"operator":"ratio","numerator":"unsupported_claim_count","denominator":"answer_claim_count"}'::jsonb, 'attention'),
    ('60000000-0000-0000-0000-000000000145'::uuid, 'citation_coverage_pct', 'Покрытие цитатами, %', 'model_response', 'model_response', 'decimal', 'percent', 'per_run', FALSE,
     'Процент утверждений ответа, покрытых цитатами.', 'ml-quality', '["QA","Knowledge"]'::jsonb,
     '[]'::jsonb, '["citation_count","answer_claim_count"]'::jsonb,
     '(citation_count / answer_claim_count) * 100',
     '{"operator":"percentage","numerator":"citation_count","denominator":"answer_claim_count"}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000146'::uuid, 'p95_latency_ms', 'P95 задержка, мс', 'performance', 'llm_telemetry', 'decimal', 'ms', 'per_period', TRUE,
     '95-й перцентиль сквозной задержки запуска в миллисекундах.', 'sre', '["Infra","UX"]'::jsonb,
     '[]'::jsonb, '["latency_ms"]'::jsonb,
     'P95(latency_ms)',
     '{"operator":"percentile","input":"latency_ms","percentile":95}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000147'::uuid, 'score_variance', 'Дисперсия оценки', 'stability', 'scenario_runner', 'decimal', 'score', 'per_period', FALSE,
     'Разброс оценок по повторным прогонам одного сценария.', 'qa-team', '["QA","Agent"]'::jsonb,
     '[]'::jsonb, '["rerun_variance"]'::jsonb,
     'stddev(rerun_score)',
     '{"operator":"stddev","input":"rerun_variance"}'::jsonb, 'attention'),
    ('60000000-0000-0000-0000-000000000148'::uuid, 'traceability_pct', 'Процент трассируемости', 'traceability', 'traceability_graph', 'decimal', 'percent', 'per_run', FALSE,
     'Процент ожидаемых связей требований и evidence, присутствующих в запуске.', 'governance', '["QA","Compliance"]'::jsonb,
     '[]'::jsonb, '["requirement_link_count","expected_link_count"]'::jsonb,
     '(requirement_link_count / expected_link_count) * 100',
     '{"operator":"percentage","numerator":"requirement_link_count","denominator":"expected_link_count"}'::jsonb, 'good'),
    ('60000000-0000-0000-0000-000000000149'::uuid, 'cost_per_run', 'Стоимость запуска', 'cost', 'billing_records', 'decimal', 'usd', 'per_run', TRUE,
     'Стоимость одного запуска по токенам и цене модели.', 'finops', '["FinOps","Infra"]'::jsonb,
     '[]'::jsonb, '["prompt_tokens","completion_tokens","model_pricing"]'::jsonb,
     '(prompt_tokens + completion_tokens) * model_pricing',
     '{"operator":"cost","promptTokens":"prompt_tokens","completionTokens":"completion_tokens","pricing":"model_pricing"}'::jsonb, 'good')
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
    'agentops-signal-metric-mapping'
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

UPDATE agentops_raw_signals
SET derived_signal_codes = (
    SELECT to_jsonb(array_agg(DISTINCT value ORDER BY value))
    FROM (
        SELECT jsonb_array_elements_text(COALESCE(agentops_raw_signals.derived_signal_codes, '[]'::jsonb)) AS value
        UNION ALL
        SELECT seed.derived_code AS value
    ) merged
)
FROM (
    VALUES
        ('unsupported_claim_count', 'hallucination_rate'),
        ('answer_claim_count', 'hallucination_rate'),
        ('citation_count', 'citation_coverage_pct'),
        ('answer_claim_count', 'citation_coverage_pct'),
        ('latency_ms', 'p95_latency_ms'),
        ('rerun_variance', 'score_variance'),
        ('requirement_link_count', 'traceability_pct'),
        ('expected_link_count', 'traceability_pct'),
        ('prompt_tokens', 'cost_per_run'),
        ('completion_tokens', 'cost_per_run'),
        ('model_pricing', 'cost_per_run')
) AS seed(source_code, derived_code)
WHERE agentops_raw_signals.code = seed.source_code;

WITH link_seed(signal_code, metric_code, role, confidence) AS (
    VALUES
        ('hallucination_rate', 'hallucination_risk', 'primary', 0.980),
        ('unsupported_claim_count', 'hallucination_risk', 'supporting', 0.930),
        ('answer_claim_count', 'hallucination_risk', 'supporting', 0.900),
        ('citation_coverage_pct', 'citation_coverage', 'primary', 0.960),
        ('answer_claim_count', 'citation_coverage', 'supporting', 0.880),
        ('p95_latency_ms', 'p95_latency_sec', 'primary', 0.930),
        ('score_variance', 'determinism', 'supporting', 0.840),
        ('traceability_pct', 'traceability_completeness', 'primary', 0.940),
        ('expected_link_count', 'traceability_completeness', 'supporting', 0.870),
        ('cost_per_run', 'cost_per_run_usd', 'primary', 0.960),
        ('model_pricing', 'cost_per_run_usd', 'supporting', 0.800)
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

UPDATE agentops_metric_definitions
SET
    formula = 'unsupported_claim_count / answer_claim_count',
    formula_config = jsonb_build_object(
        'expression', 'unsupported_claim_count / answer_claim_count',
        'operator', 'ratio',
        'numerator', 'unsupported_claim_count',
        'denominator', 'answer_claim_count',
        'thresholdBands', jsonb_build_array(
            jsonb_build_object('code', 'excellent', 'label', 'Отлично', 'maxInclusive', 0.05, 'level', 'positive', 'scoreImpactPercent', 100),
            jsonb_build_object('code', 'good', 'label', 'Хорошо', 'minInclusive', 0.05, 'maxInclusive', 0.15, 'level', 'positive', 'scoreImpactPercent', 50),
            jsonb_build_object('code', 'warning', 'label', 'Требует внимания', 'minInclusive', 0.15, 'maxInclusive', 0.30, 'level', 'warning', 'scoreImpactPercent', 0),
            jsonb_build_object('code', 'bad', 'label', 'Плохо', 'minInclusive', 0.30, 'level', 'negative', 'scoreImpactPercent', -100, 'hardGate', true)
        ),
        'recommendations', jsonb_build_array(
            'Усилить подключение к знаниям и привязку ответа к источникам перед финальным ответом.',
            'Пересмотреть инструкции агента для неподтвержденных утверждений.'
        )
    ),
    pass_threshold = 0.050000,
    warn_threshold = 0.150000,
    fail_threshold = 0.300000,
    default_hard_gate = TRUE,
    updated_at = NOW()
WHERE code = 'hallucination_risk';

UPDATE agentops_metric_definitions
SET
    formula = '(citation_count / answer_claim_count) * 100',
    formula_config = jsonb_build_object(
        'expression', '(citation_count / answer_claim_count) * 100',
        'operator', 'percentage',
        'numerator', 'citation_count',
        'denominator', 'answer_claim_count',
        'thresholdBands', jsonb_build_array(
            jsonb_build_object('code', 'bad', 'label', 'Плохо', 'maxInclusive', 40, 'level', 'negative', 'scoreImpactPercent', -100),
            jsonb_build_object('code', 'warning', 'label', 'Требует внимания', 'minInclusive', 40, 'maxInclusive', 60, 'level', 'warning', 'scoreImpactPercent', 0),
            jsonb_build_object('code', 'good', 'label', 'Хорошо', 'minInclusive', 60, 'maxInclusive', 80, 'level', 'positive', 'scoreImpactPercent', 50),
            jsonb_build_object('code', 'excellent', 'label', 'Отлично', 'minInclusive', 80, 'level', 'positive', 'scoreImpactPercent', 100)
        )
    ),
    pass_threshold = 80.000000,
    warn_threshold = 60.000000,
    fail_threshold = 40.000000,
    updated_at = NOW()
WHERE code = 'citation_coverage';

UPDATE agentops_metric_definitions
SET
    formula = '(requirement_link_count / expected_link_count) * 100',
    formula_config = jsonb_build_object(
        'expression', '(requirement_link_count / expected_link_count) * 100',
        'operator', 'percentage',
        'numerator', 'requirement_link_count',
        'denominator', 'expected_link_count'
    ),
    updated_at = NOW()
WHERE code = 'traceability_completeness';

UPDATE agentops_metric_definitions
SET
    formula = '(prompt_tokens + completion_tokens) * model_pricing',
    formula_config = jsonb_build_object(
        'expression', '(prompt_tokens + completion_tokens) * model_pricing',
        'operator', 'cost',
        'promptTokens', 'prompt_tokens',
        'completionTokens', 'completion_tokens',
        'pricing', 'model_pricing'
    ),
    updated_at = NOW()
WHERE code = 'cost_per_run_usd';
