INSERT INTO agentops_signal_sources (
    id, code, name, description, source_type, owner, schema_version
)
VALUES
    ('50000000-0000-0000-0000-000000000011', 'ci_cd_test_results', 'CI/CD тесты', 'Результаты тестовых прогонов и состояние pipeline.', 'cicd', 'qa-platform', 'v1.0.0')
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    source_type = EXCLUDED.source_type,
    owner = EXCLUDED.owner,
    schema_version = EXCLUDED.schema_version,
    updated_at = NOW();

WITH raw_signal_seed (
    id, code, display_name, category, source_code, data_type, unit, frequency, is_required,
    description, owner, domains, source_signal_codes, sample_values,
    quality_status, missing_rate, freshness_seconds, volume_7d, duplicate_rate,
    volume_delta_percent, signal_type, formula, formula_config
) AS (
    VALUES
    ('60000000-0000-0000-0000-000000000028'::uuid, 'prompt_log_count', 'События промптов', 'prompt_logs', 'prompt_logs', 'integer', 'count', 'per_run', TRUE,
     'Количество запусков с сохранённым prompt/response audit payload.', 'agentops', '["Prompt","Audit"]'::jsonb, '[]'::jsonb,
     '[{"runId":"run_sample_prompt_1","value":1}]'::jsonb, 'good', 0.0000, 60, 1000, 0.0000, 0.0000, 'raw', NULL, '{}'::jsonb),
    ('60000000-0000-0000-0000-000000000029'::uuid, 'prompt_response_pair_count', 'Пары промпт-ответ', 'prompt_logs', 'prompt_logs', 'integer', 'count', 'per_run', TRUE,
     'Количество запусков, где есть и входной prompt payload, и сохранённый output result.', 'agentops', '["Prompt","Audit"]'::jsonb, '["prompt_log_count"]'::jsonb,
     '[{"runId":"run_sample_prompt_1","value":1}]'::jsonb, 'good', 0.0000, 60, 1000, 0.0000, 0.0000, 'derived', 'input_payload present AND output_result present', '{"operator":"presence_pair","inputs":["input_payload","output_result"]}'::jsonb),
    ('60000000-0000-0000-0000-000000000030'::uuid, 'prompt_version_present', 'Версия промпта заполнена', 'prompt_logs', 'prompt_logs', 'boolean', 'flag', 'per_run', FALSE,
     'Флаг наличия версии или идентификатора шаблона промпта в audit payload.', 'agentops', '["Prompt","Governance"]'::jsonb, '["prompt_log_count"]'::jsonb,
     '[{"runId":"run_sample_prompt_1","value":1}]'::jsonb, 'good', 0.0000, 60, 1000, 0.0000, 0.0000, 'derived', 'promptVersion present', '{"operator":"presence","input":"promptVersion"}'::jsonb),
    ('60000000-0000-0000-0000-000000000031'::uuid, 'cicd_total_tests', 'Всего тестов CI/CD', 'ci_cd', 'ci_cd_test_results', 'integer', 'count', 'per_pipeline_run', TRUE,
     'Общее количество тестов в pipeline run.', 'qa-platform', '["CI/CD","Quality"]'::jsonb, '[]'::jsonb,
     '[{"runId":"pipeline_sample_1","value":128}]'::jsonb, 'good', 0.0000, 120, 500, 0.0000, 0.0000, 'raw', NULL, '{}'::jsonb),
    ('60000000-0000-0000-0000-000000000032'::uuid, 'cicd_passed_tests', 'Успешные тесты CI/CD', 'ci_cd', 'ci_cd_test_results', 'integer', 'count', 'per_pipeline_run', TRUE,
     'Количество успешно прошедших тестов в pipeline run.', 'qa-platform', '["CI/CD","Quality"]'::jsonb, '["cicd_total_tests"]'::jsonb,
     '[{"runId":"pipeline_sample_1","value":124}]'::jsonb, 'good', 0.0000, 120, 500, 0.0000, 0.0000, 'raw', NULL, '{}'::jsonb),
    ('60000000-0000-0000-0000-000000000033'::uuid, 'cicd_failed_tests', 'Упавшие тесты CI/CD', 'ci_cd', 'ci_cd_test_results', 'integer', 'count', 'per_pipeline_run', TRUE,
     'Количество упавших тестов в pipeline run.', 'qa-platform', '["CI/CD","Reliability"]'::jsonb, '["cicd_total_tests"]'::jsonb,
     '[{"runId":"pipeline_sample_1","value":4}]'::jsonb, 'attention', 0.0010, 120, 500, 0.0000, 5.0000, 'raw', NULL, '{}'::jsonb),
    ('60000000-0000-0000-0000-000000000034'::uuid, 'cicd_success_flag', 'Pipeline успешен', 'ci_cd', 'ci_cd_test_results', 'boolean', 'flag', 'per_pipeline_run', TRUE,
     'Флаг успешного завершения CI/CD pipeline run.', 'qa-platform', '["CI/CD","Release"]'::jsonb, '["cicd_failed_tests"]'::jsonb,
     '[{"runId":"pipeline_sample_1","value":1}]'::jsonb, 'good', 0.0000, 120, 500, 0.0000, 0.0000, 'derived', 'pipelineStatus in PASSED/SUCCESS', '{"operator":"status_flag","input":"pipelineStatus"}'::jsonb),
    ('60000000-0000-0000-0000-000000000035'::uuid, 'cicd_duration_ms', 'Длительность CI/CD', 'ci_cd', 'ci_cd_test_results', 'integer', 'ms', 'per_pipeline_run', FALSE,
     'Длительность pipeline run в миллисекундах.', 'qa-platform', '["CI/CD","Performance"]'::jsonb, '[]'::jsonb,
     '[{"runId":"pipeline_sample_1","value":420000}]'::jsonb, 'good', 0.0000, 120, 500, 0.0000, 0.0000, 'raw', NULL, '{}'::jsonb)
)
INSERT INTO agentops_raw_signals (
    id, code, display_name, category, source_id, data_type, unit, frequency, is_required,
    description, owner, domains, derived_signal_codes, sample_values, quality_status,
    missing_rate, freshness_seconds, volume_7d, duplicate_rate, last_seen_at,
    signal_type, status, formula, formula_config, source_signal_codes,
    quality_thresholds, volume_24h, volume_7d_avg, volume_delta_percent, changed_by
)
SELECT
    raw_signal_seed.id,
    raw_signal_seed.code,
    raw_signal_seed.display_name,
    raw_signal_seed.category,
    agentops_signal_sources.id,
    raw_signal_seed.data_type,
    raw_signal_seed.unit,
    raw_signal_seed.frequency,
    raw_signal_seed.is_required,
    raw_signal_seed.description,
    raw_signal_seed.owner,
    raw_signal_seed.domains,
    '[]'::jsonb,
    raw_signal_seed.sample_values,
    raw_signal_seed.quality_status,
    raw_signal_seed.missing_rate,
    raw_signal_seed.freshness_seconds,
    raw_signal_seed.volume_7d,
    raw_signal_seed.duplicate_rate,
    NOW() - INTERVAL '2 minutes',
    raw_signal_seed.signal_type,
    'active',
    raw_signal_seed.formula,
    raw_signal_seed.formula_config,
    raw_signal_seed.source_signal_codes,
    '{
      "missingRateWarning": 0.0002,
      "missingRateCritical": 0.0050,
      "freshnessWarningSeconds": 300,
      "freshnessCriticalSeconds": 900,
      "volumeDeltaWarningPercent": 20
    }'::jsonb,
    GREATEST(raw_signal_seed.volume_7d / 7, 1),
    GREATEST(raw_signal_seed.volume_7d / 7, 1),
    raw_signal_seed.volume_delta_percent,
    'migration'
FROM raw_signal_seed
JOIN agentops_signal_sources ON agentops_signal_sources.code = raw_signal_seed.source_code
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
    sample_values = EXCLUDED.sample_values,
    quality_status = EXCLUDED.quality_status,
    missing_rate = EXCLUDED.missing_rate,
    freshness_seconds = EXCLUDED.freshness_seconds,
    volume_7d = EXCLUDED.volume_7d,
    duplicate_rate = EXCLUDED.duplicate_rate,
    last_seen_at = EXCLUDED.last_seen_at,
    signal_type = EXCLUDED.signal_type,
    status = EXCLUDED.status,
    formula = EXCLUDED.formula,
    formula_config = EXCLUDED.formula_config,
    source_signal_codes = EXCLUDED.source_signal_codes,
    quality_thresholds = EXCLUDED.quality_thresholds,
    volume_24h = EXCLUDED.volume_24h,
    volume_7d_avg = EXCLUDED.volume_7d_avg,
    volume_delta_percent = EXCLUDED.volume_delta_percent,
    changed_by = EXCLUDED.changed_by,
    updated_at = NOW();
