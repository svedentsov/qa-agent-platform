WITH signal_seed (
    id, code, display_name, description
) AS (
    VALUES
        (
            '60000000-0000-0000-0000-000000000471'::uuid,
            'recovered_failures',
            'Успешно восстановленные сбои',
            'Количество восстановимых сбоев, после которых выполнение успешно продолжилось.'
        ),
        (
            '60000000-0000-0000-0000-000000000472'::uuid,
            'recoverable_failures',
            'Восстановимые сбои',
            'Общее количество сбоев, для которых предусмотрен retry, fallback или иной способ восстановления.'
        ),
        (
            '60000000-0000-0000-0000-000000000473'::uuid,
            'retry_successes',
            'Успешные запуски после retry',
            'Количество успешных запусков, результат которых был получен только после повторной попытки.'
        ),
        (
            '60000000-0000-0000-0000-000000000474'::uuid,
            'successful_runs',
            'Успешные запуски',
            'Общее количество успешных запусков в оцениваемой выборке.'
        ),
        (
            '60000000-0000-0000-0000-000000000475'::uuid,
            'successful_replays',
            'Успешные replay-запуски',
            'Количество воспроизведённых запусков, завершившихся ожидаемым результатом.'
        ),
        (
            '60000000-0000-0000-0000-000000000476'::uuid,
            'replay_attempts',
            'Попытки replay',
            'Общее количество попыток воспроизведения сохранённого запуска.'
        ),
        (
            '60000000-0000-0000-0000-000000000477'::uuid,
            'runs_with_lineage',
            'Запуски с полным lineage',
            'Количество запусков с зафиксированными моделью, промптом, источниками и результатом.'
        ),
        (
            '60000000-0000-0000-0000-000000000478'::uuid,
            'runs',
            'Запуски в выборке',
            'Общее количество запусков в оцениваемой выборке.'
        ),
        (
            '60000000-0000-0000-0000-000000000479'::uuid,
            'logged_decisions',
            'Решения в журнале',
            'Количество фактических точек принятия решения, сохранённых в журнале аудита.'
        ),
        (
            '60000000-0000-0000-0000-000000000480'::uuid,
            'decisions',
            'Решения в выборке',
            'Общее количество точек принятия решения в оцениваемой выборке.'
        ),
        (
            '60000000-0000-0000-0000-000000000481'::uuid,
            'responses_with_evidence',
            'Ответы с доказательствами',
            'Количество ответов, содержащих проверяемые ссылки на доказательства.'
        ),
        (
            '60000000-0000-0000-0000-000000000482'::uuid,
            'responses',
            'Ответы в выборке',
            'Общее количество ответов в оцениваемой выборке.'
        ),
        (
            '60000000-0000-0000-0000-000000000483'::uuid,
            'correct_sources',
            'Корректно атрибутированные источники',
            'Количество ссылок, которые фактически указывают на подтверждающий источник.'
        ),
        (
            '60000000-0000-0000-0000-000000000484'::uuid,
            'cited_sources',
            'Проверенные ссылки на источники',
            'Общее количество проверенных ссылок на источники.'
        ),
        (
            '60000000-0000-0000-0000-000000000485'::uuid,
            'traced_tool_calls',
            'Вызовы инструментов с trace span',
            'Количество вызовов инструментов, для которых сохранена полная трасса.'
        ),
        (
            '60000000-0000-0000-0000-000000000486'::uuid,
            'runs_with_prompt_version',
            'Запуски с версией промпта',
            'Количество запусков с явно сохранённой версией использованного промпта.'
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
    'runtime_observability',
    sources.id,
    'number',
    'count',
    'per_run',
    FALSE,
    signal_seed.description,
    'agent-observability',
    '["Reliability","Traceability","Reproducibility"]'::jsonb,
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
    'observability-director-runtime'
FROM signal_seed
JOIN agentops_signal_sources sources ON sources.code = 'tool_execution_traces'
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

WITH formula_seed(metric_code, expression) AS (
    VALUES
        ('recovery_success_rate', 'recovered_failures / recoverable_failures'),
        ('retry_dependency', 'retry_successes / successful_runs'),
        ('replay_success_rate', 'successful_replays / replay_attempts'),
        ('run_lineage_completeness', 'runs_with_lineage / runs'),
        ('decision_log_coverage', 'logged_decisions / decisions'),
        ('evidence_link_coverage', 'responses_with_evidence / responses'),
        ('source_attribution_accuracy', 'correct_sources / cited_sources'),
        ('tool_trace_coverage', 'traced_tool_calls / tool_call_count'),
        ('prompt_version_coverage', 'runs_with_prompt_version / runs'),
        ('traceability_completeness', 'requirement_link_count / expected_link_count')
)
UPDATE agentops_metric_definitions metrics
SET formula = formula_seed.expression,
    formula_config = COALESCE(metrics.formula_config, '{}'::jsonb)
            || jsonb_build_object('expression', formula_seed.expression),
    changed_by = 'observability-director-runtime',
    updated_at = NOW()
FROM formula_seed
WHERE metrics.code = formula_seed.metric_code;

WITH link_seed(metric_code, signal_code) AS (
    VALUES
        ('recovery_success_rate', 'recovered_failures'),
        ('recovery_success_rate', 'recoverable_failures'),
        ('retry_dependency', 'retry_successes'),
        ('retry_dependency', 'successful_runs'),
        ('replay_success_rate', 'successful_replays'),
        ('replay_success_rate', 'replay_attempts'),
        ('run_lineage_completeness', 'runs_with_lineage'),
        ('run_lineage_completeness', 'runs'),
        ('decision_log_coverage', 'logged_decisions'),
        ('decision_log_coverage', 'decisions'),
        ('evidence_link_coverage', 'responses_with_evidence'),
        ('evidence_link_coverage', 'responses'),
        ('source_attribution_accuracy', 'correct_sources'),
        ('source_attribution_accuracy', 'cited_sources'),
        ('tool_trace_coverage', 'traced_tool_calls'),
        ('tool_trace_coverage', 'tool_call_count'),
        ('prompt_version_coverage', 'runs_with_prompt_version'),
        ('prompt_version_coverage', 'runs'),
        ('traceability_completeness', 'requirement_link_count'),
        ('traceability_completeness', 'expected_link_count')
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
