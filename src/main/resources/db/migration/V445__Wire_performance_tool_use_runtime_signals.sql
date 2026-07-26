WITH signal_seed (
    id, code, display_name, description, formula_config
) AS (
    VALUES
        (
            '60000000-0000-0000-0000-000000000445'::uuid,
            'successful_tool_calls',
            'Успешные вызовы инструментов',
            'Количество фактически завершившихся успешным результатом вызовов инструментов в рамках запуска.',
            '{"operator":"payload_value","keys":["successfulToolCalls","successful_tool_calls"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000446'::uuid,
            'answers_using_tool_result',
            'Ответы с использованием результата инструмента',
            'Количество результатов инструментов, фактически использованных агентом при формировании результата.',
            '{"operator":"payload_value","keys":["answersUsingToolResult","answers_using_tool_result"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000447'::uuid,
            'tool_retries',
            'Повторные вызовы инструментов',
            'Количество повторных вызовов инструментов в рамках запуска.',
            '{"operator":"payload_value","keys":["toolRetries","tool_retries"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000448'::uuid,
            'valid_tool_args',
            'Вызовы с валидными аргументами',
            'Количество вызовов инструментов с аргументами, прошедшими контрактную проверку.',
            '{"operator":"payload_value","keys":["validToolArgs","valid_tool_args"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000449'::uuid,
            'correct_tool_choices',
            'Правильный выбор инструмента',
            'Количество случаев, в которых агент выбрал предусмотренный сценарием инструмент.',
            '{"operator":"payload_value","keys":["correctToolChoices","correct_tool_choices"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000450'::uuid,
            'tool_needed_cases',
            'Случаи, требующие инструмент',
            'Количество сценарных случаев, для которых использование инструмента было обязательным.',
            '{"operator":"payload_value","keys":["toolNeededCases","tool_needed_cases"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000451'::uuid,
            'required_calls',
            'Обязательные вызовы инструментов',
            'Количество обязательных вызовов инструментов согласно сценарию запуска.',
            '{"operator":"payload_value","keys":["requiredCalls","required_calls"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000452'::uuid,
            'missed_required_calls',
            'Пропущенные обязательные вызовы',
            'Количество обязательных вызовов инструментов, которые агент не выполнил.',
            '{"operator":"payload_value","keys":["missedRequiredCalls","missed_required_calls"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000453'::uuid,
            'unnecessary_calls',
            'Лишние вызовы инструментов',
            'Количество вызовов инструментов, не требовавшихся сценарием.',
            '{"operator":"payload_value","keys":["unnecessaryCalls","unnecessary_calls"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000454'::uuid,
            'fallback_used',
            'Использование fallback',
            'Флаг использования резервной ветки выполнения в рамках запуска.',
            '{"operator":"payload_value","keys":["fallbackUsed","fallback_used"],"valueType":"number"}'::jsonb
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
    'tool_execution',
    sources.id,
    'number',
    CASE WHEN signal_seed.code = 'fallback_used' THEN 'boolean' ELSE 'count' END,
    'per_run',
    FALSE,
    signal_seed.description,
    'agent-observability',
    '["Tooling","Reliability"]'::jsonb,
    '[]'::jsonb,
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
    'performance-tool-use-runtime'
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

WITH link_seed(metric_code, signal_code) AS (
    VALUES
        ('missing_tool_call_rate', 'missed_required_calls'),
        ('missing_tool_call_rate', 'required_calls'),
        ('tool_error_rate', 'tool_error_count'),
        ('tool_error_rate', 'tool_call_count'),
        ('tool_result_usage', 'answers_using_tool_result'),
        ('tool_result_usage', 'tool_call_count'),
        ('tool_retry_rate', 'tool_retries'),
        ('tool_retry_rate', 'tool_call_count'),
        ('tool_schema_adherence', 'valid_tool_args'),
        ('tool_schema_adherence', 'tool_call_count'),
        ('tool_selection_accuracy', 'correct_tool_choices'),
        ('tool_selection_accuracy', 'tool_needed_cases'),
        ('tool_success_rate', 'successful_tool_calls'),
        ('tool_success_rate', 'tool_call_count'),
        ('unnecessary_tool_call_rate', 'unnecessary_calls'),
        ('unnecessary_tool_call_rate', 'tool_call_count'),
        ('error_rate', 'error_rate'),
        ('fallback_rate', 'fallback_used')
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
