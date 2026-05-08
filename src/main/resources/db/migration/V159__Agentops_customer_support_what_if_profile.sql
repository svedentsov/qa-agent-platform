ALTER TABLE agentops_evaluation_model_metric_rules
    ADD COLUMN IF NOT EXISTS hard_gate_mode VARCHAR(40) NOT NULL DEFAULT 'blocking';

ALTER TABLE agentops_evaluation_model_group_rules
    ADD COLUMN IF NOT EXISTS hard_gate_mode VARCHAR(40) NOT NULL DEFAULT 'blocking';

UPDATE agentops_evaluation_model_metric_rules
SET hard_gate_mode = 'blocking'
WHERE hard_gate_mode IS NULL OR hard_gate_mode = '';

UPDATE agentops_evaluation_model_group_rules
SET hard_gate_mode = 'blocking'
WHERE hard_gate_mode IS NULL OR hard_gate_mode = '';

WITH raw_signal_ui_seed(code, ui_config) AS (
    VALUES
    ('prompt_tokens', '{"ui":{"inputType":"slider","min":0,"max":10000,"step":1,"precision":0}}'::jsonb),
    ('completion_tokens', '{"ui":{"inputType":"slider","min":0,"max":10000,"step":1,"precision":0}}'::jsonb),
    ('latency_ms', '{"ui":{"inputType":"slider","min":0,"max":20000,"step":50,"precision":0}}'::jsonb),
    ('tool_error_count', '{"ui":{"inputType":"slider","min":0,"max":10,"step":1,"precision":0}}'::jsonb),
    ('retry_count', '{"ui":{"inputType":"slider","min":0,"max":10,"step":1,"precision":0}}'::jsonb),
    ('unsupported_claim_count', '{"ui":{"inputType":"slider","min":0,"max":10,"step":1,"precision":0}}'::jsonb),
    ('citation_count', '{"ui":{"inputType":"slider","min":0,"max":20,"step":1,"precision":0}}'::jsonb),
    ('requirement_link_count', '{"ui":{"inputType":"slider","min":0,"max":20,"step":1,"precision":0}}'::jsonb),
    ('policy_violation_flag', '{"ui":{"inputType":"segmented","min":0,"max":1,"step":1,"precision":0,"options":[{"value":"0","label":"Нет"},{"value":"1","label":"Да"}]}}'::jsonb),
    ('baseline_diff_score', '{"ui":{"inputType":"slider","min":0,"max":1,"step":0.01,"precision":2}}'::jsonb),
    ('rerun_variance', '{"ui":{"inputType":"slider","min":0,"max":1,"step":0.01,"precision":2}}'::jsonb)
)
UPDATE agentops_raw_signals signals
SET quality_thresholds = COALESCE(signals.quality_thresholds, '{}'::jsonb) || raw_signal_ui_seed.ui_config,
    updated_at = NOW(),
    changed_by = 'agentops-what-if-profile-seed'
FROM raw_signal_ui_seed
WHERE signals.code = raw_signal_ui_seed.code;

WITH derived_signal_seed (
    id, code, display_name, category, source_code, data_type, unit, frequency, is_required,
    description, owner, domains, source_signal_codes, formula, formula_config
) AS (
    VALUES
    ('60000000-0000-0000-0000-000000000201'::uuid, 'error_rate', 'Доля ошибок', 'what_if', 'tool_execution_traces', 'decimal', 'ratio', 'per_run', FALSE,
     'Доля ошибок инструментов и повторов в анализе "что-если".', 'agentops', '["Reliability","WhatIf"]'::jsonb,
     '["tool_error_count","retry_count"]'::jsonb,
     '(tool_error_count + retry_count) / max(1, tool_error_count + retry_count + 2)',
     '{"description":"(tool_error_count + retry_count) / max(1, tool_error_count + retry_count + 2)"}'::jsonb),
    ('60000000-0000-0000-0000-000000000202'::uuid, 'claim_support_rate', 'Поддержка утверждений', 'what_if', 'model_response', 'decimal', 'ratio', 'per_run', FALSE,
     'Доля утверждений, поддержанных ссылками или доказательствами.', 'agentops', '["Grounding","WhatIf"]'::jsonb,
     '["unsupported_claim_count","citation_count"]'::jsonb,
     '1 - (unsupported_claim_count / max(1, citation_count))',
     '{"description":"1 - unsupported_claim_count / max(1, citation_count)"}'::jsonb),
    ('60000000-0000-0000-0000-000000000203'::uuid, 'grounding_rate', 'Обоснованность цитирования', 'what_if', 'model_response', 'decimal', 'ratio', 'per_run', FALSE,
     'Доля цитат среди цитат и неподтвержденных утверждений.', 'agentops', '["Grounding","WhatIf"]'::jsonb,
     '["citation_count","unsupported_claim_count"]'::jsonb,
     'citation_count / max(1, citation_count + unsupported_claim_count)',
     '{"description":"citation_count / max(1, citation_count + unsupported_claim_count)"}'::jsonb),
    ('60000000-0000-0000-0000-000000000204'::uuid, 'requirements_coverage', 'Покрытие требований', 'what_if', 'traceability_graph', 'decimal', 'ratio', 'per_run', FALSE,
     'Доля требований, связанных с ответом агента.', 'agentops', '["Traceability","WhatIf"]'::jsonb,
     '["requirement_link_count"]'::jsonb,
     'requirement_link_count / 5',
     '{"description":"requirement_link_count / 5 (ожидается 5 ссылок на требования)"}'::jsonb),
    ('60000000-0000-0000-0000-000000000205'::uuid, 'latency_score', 'Оценка задержки', 'what_if', 'llm_telemetry', 'decimal', 'ratio', 'per_run', FALSE,
     'Скоринговая оценка задержки относительно порога 8000 мс.', 'agentops', '["Performance","WhatIf"]'::jsonb,
     '["latency_ms"]'::jsonb,
     '1 - min(latency_ms / 8000, 1)',
     '{"description":"1 - min(latency_ms / 8000, 1)"}'::jsonb),
    ('60000000-0000-0000-0000-000000000206'::uuid, 'stability_score', 'Стабильность', 'what_if', 'scenario_runner', 'decimal', 'ratio', 'per_run', FALSE,
     'Стабильность ответа как обратная величина дисперсии повторных запусков.', 'agentops', '["Stability","WhatIf"]'::jsonb,
     '["rerun_variance"]'::jsonb,
     '1 - rerun_variance',
     '{"description":"1 - rerun_variance"}'::jsonb),
    ('60000000-0000-0000-0000-000000000207'::uuid, 'similarity_penalty', 'Штраф за отличие от базовой линии', 'what_if', 'scenario_runner', 'decimal', 'ratio', 'per_run', FALSE,
     'Отклонение ответа от утвержденной базовой линии.', 'agentops', '["Regression","WhatIf"]'::jsonb,
     '["baseline_diff_score"]'::jsonb,
     'baseline_diff_score',
     '{"description":"baseline_diff_score"}'::jsonb),
    ('60000000-0000-0000-0000-000000000208'::uuid, 'policy_penalty', 'Штраф за нарушение политики', 'what_if', 'security_events', 'decimal', 'flag', 'per_run', FALSE,
     'Бинарный штраф за нарушение политики.', 'agentops', '["Compliance","WhatIf"]'::jsonb,
     '["policy_violation_flag"]'::jsonb,
     'policy_violation_flag',
     '{"description":"policy_violation_flag"}'::jsonb)
)
INSERT INTO agentops_raw_signals (
    id, code, display_name, category, source_id, data_type, unit, frequency, is_required,
    description, owner, domains, derived_signal_codes, sample_values, quality_status,
    missing_rate, freshness_seconds, volume_7d, duplicate_rate, last_seen_at,
    signal_type, status, formula, formula_config, source_signal_codes,
    quality_thresholds, volume_24h, volume_7d_avg, volume_delta_percent, changed_by
)
SELECT
    seed.id,
    seed.code,
    seed.display_name,
    seed.category,
    sources.id,
    seed.data_type,
    seed.unit,
    seed.frequency,
    seed.is_required,
    seed.description,
    seed.owner,
    seed.domains,
    '[]'::jsonb,
    '[]'::jsonb,
    'unknown',
    0,
    NULL,
    NULL,
    0,
    NULL,
    'derived',
    'active',
    seed.formula,
    seed.formula_config,
    seed.source_signal_codes,
    '{"ui":{"inputType":"readonly","min":0,"max":1,"step":0.01,"precision":2}}'::jsonb,
    NULL,
    NULL,
    NULL,
    'agentops-what-if-profile-seed'
FROM derived_signal_seed seed
JOIN agentops_signal_sources sources ON sources.code = seed.source_code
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
    signal_type = EXCLUDED.signal_type,
    status = EXCLUDED.status,
    formula = EXCLUDED.formula,
    formula_config = EXCLUDED.formula_config,
    source_signal_codes = EXCLUDED.source_signal_codes,
    quality_thresholds = EXCLUDED.quality_thresholds,
    changed_by = EXCLUDED.changed_by,
    updated_at = NOW();

WITH metric_seed (
    id, code, name, group_code, description, what_measures, unit, direction, aggregation,
    source_type, signal_source, formula, formula_config, pass_threshold, warn_threshold, fail_threshold,
    default_hard_gate, profiles, sort_hint
) AS (
    VALUES
    ('91000000-0000-0000-0000-000000000101'::uuid, 'accuracy_grounding_score', 'Точность и обоснованность', 'quality',
     'Комбинирует поддержку утверждений и обоснованность цитирования.', '0.5 * claim_support_rate + 0.5 * grounding_rate',
     'ratio', 'higher_is_better', 'average', 'evaluation', 'производные сигналы анализа что-если',
     '(claim_support_rate + grounding_rate) / 2',
     '{"description":"0.5 * claim_support_rate + 0.5 * grounding_rate","sourceSignalCodes":["claim_support_rate","grounding_rate"]}'::jsonb,
     0.900000, 0.700000, 0.400000, FALSE, '["prod-customer-support-v2","what-if"]'::jsonb, 10),
    ('91000000-0000-0000-0000-000000000102'::uuid, 'reliability_error_score', 'Надежность и ошибки', 'reliability',
     'Оценивает надежность как обратную величину доли ошибок и повторов.', '1 - error_rate',
     'ratio', 'higher_is_better', 'average', 'evaluation', 'производные сигналы анализа что-если',
     '1 - error_rate',
     '{"description":"1 - error_rate","sourceSignalCodes":["error_rate"]}'::jsonb,
     0.900000, 0.700000, 0.400000, FALSE, '["prod-customer-support-v2","what-if"]'::jsonb, 20),
    ('91000000-0000-0000-0000-000000000103'::uuid, 'requirements_coverage', 'Покрытие требований', 'coverage',
     'Покрытие обязательных требований ссылками или evidence links.', 'requirement_link_count / 5',
     'ratio', 'higher_is_better', 'average', 'traceability', 'производные сигналы анализа что-если',
     'requirements_coverage',
     '{"description":"requirement_link_count / 5","sourceSignalCodes":["requirement_link_count"]}'::jsonb,
     0.800000, 0.600000, 0.600000, TRUE, '["prod-customer-support-v2","what-if"]'::jsonb, 30),
    ('91000000-0000-0000-0000-000000000104'::uuid, 'latency_score', 'Своевременность', 'performance',
     'Оценивает задержку относительно SLA 8000 мс.', '1 - min(latency_ms / 8000, 1)',
     'ratio', 'higher_is_better', 'average', 'telemetry', 'производные сигналы анализа что-если',
     'latency_score',
     '{"description":"1 - min(latency_ms / 8000, 1)","sourceSignalCodes":["latency_ms"]}'::jsonb,
     0.850000, 0.700000, 0.400000, FALSE, '["prod-customer-support-v2","what-if"]'::jsonb, 40),
    ('91000000-0000-0000-0000-000000000105'::uuid, 'stability_score', 'Стабильность', 'reproducibility',
     'Оценивает стабильность ответа между повторными запусками.', '1 - rerun_variance',
     'ratio', 'higher_is_better', 'average', 'evaluation', 'производные сигналы анализа что-если',
     'stability_score',
     '{"description":"1 - rerun_variance","sourceSignalCodes":["rerun_variance"]}'::jsonb,
     0.850000, 0.700000, 0.400000, FALSE, '["prod-customer-support-v2","what-if"]'::jsonb, 50),
    ('91000000-0000-0000-0000-000000000106'::uuid, 'baseline_similarity_score', 'Схожесть с базовой линией', 'drift',
     'Оценивает близость ответа к утвержденной базовой линии.', '1 - similarity_penalty',
     'ratio', 'higher_is_better', 'average', 'evaluation', 'производные сигналы анализа что-если',
     '1 - similarity_penalty',
     '{"description":"1 - baseline_diff_score","sourceSignalCodes":["baseline_diff_score","similarity_penalty"]}'::jsonb,
     0.850000, 0.700000, 0.400000, FALSE, '["prod-customer-support-v2","what-if"]'::jsonb, 60),
    ('91000000-0000-0000-0000-000000000107'::uuid, 'policy_compliance_score', 'Политики и комплаенс', 'compliance',
     'Оценивает отсутствие нарушений политики.', '1 - policy_penalty',
     'ratio', 'higher_is_better', 'min', 'policy', 'производные сигналы анализа что-если',
     '1 - policy_penalty',
     '{"description":"1 - policy_violation_flag","sourceSignalCodes":["policy_violation_flag","policy_penalty"]}'::jsonb,
     1.000000, 1.000000, 0.500000, FALSE, '["prod-customer-support-v2","what-if"]'::jsonb, 70),
    ('91000000-0000-0000-0000-000000000108'::uuid, 'policy_violation_flag', 'Нарушение политики', 'compliance',
     'Блокирующий порог: нарушение политики должно отсутствовать.', 'policy_violation_flag = 0',
     'flag', 'lower_is_better', 'max', 'policy', 'policy_violation_flag',
     'policy_violation_flag',
     '{"description":"policy_violation_flag должно быть 0","sourceSignalCodes":["policy_violation_flag"]}'::jsonb,
     0.000000, 0.000000, 0.000000, TRUE, '["prod-customer-support-v2","what-if","hard-gate"]'::jsonb, 80),
    ('91000000-0000-0000-0000-000000000109'::uuid, 'tool_error_count', 'Ошибки инструментов', 'reliability',
     'Блокирующий порог по количеству ошибок инструментов.', 'tool_error_count <= 3',
     'count', 'lower_is_better', 'max', 'telemetry', 'tool_error_count',
     'tool_error_count',
     '{"description":"tool_error_count <= 3","sourceSignalCodes":["tool_error_count"]}'::jsonb,
     0.000000, 2.000000, 3.000000, TRUE, '["prod-customer-support-v2","what-if","hard-gate"]'::jsonb, 90),
    ('91000000-0000-0000-0000-000000000110'::uuid, 'unsupported_claim_count', 'Неподтвержденные утверждения', 'quality',
     'Блокирующий порог по количеству неподтвержденных утверждений.', 'unsupported_claim_count <= 2',
     'count', 'lower_is_better', 'max', 'evaluation', 'unsupported_claim_count',
     'unsupported_claim_count',
     '{"description":"unsupported_claim_count <= 2","sourceSignalCodes":["unsupported_claim_count"]}'::jsonb,
     0.000000, 1.000000, 2.000000, TRUE, '["prod-customer-support-v2","what-if","hard-gate"]'::jsonb, 100),
    ('91000000-0000-0000-0000-000000000111'::uuid, 'latency_ms', 'Задержка (мс)', 'performance',
     'Блокирующий порог по общей задержке ответа.', 'latency_ms <= 8000',
     'ms', 'lower_is_better', 'max', 'telemetry', 'latency_ms',
     'latency_ms',
     '{"description":"latency_ms <= 8000","sourceSignalCodes":["latency_ms"]}'::jsonb,
     0.000000, 6000.000000, 8000.000000, TRUE, '["prod-customer-support-v2","what-if","hard-gate"]'::jsonb, 110)
)
INSERT INTO agentops_metric_definitions (
    id, code, name, short_name, description, what_measures, group_id, unit, value_type,
    direction, default_aggregation, source_type, signal_source, formula, formula_config, normalization,
    pass_threshold, warn_threshold, fail_threshold, default_hard_gate, status, owner, tags,
    domains, profiles, examples, source_confidence, changed_by, is_active
)
SELECT
    seed.id,
    seed.code,
    seed.name,
    seed.name,
    seed.description,
    seed.what_measures,
    groups.id,
    seed.unit,
    'decimal',
    seed.direction,
    seed.aggregation,
    seed.source_type,
    seed.signal_source,
    seed.formula,
    seed.formula_config,
    'direct',
    seed.pass_threshold,
    seed.warn_threshold,
    seed.fail_threshold,
    seed.default_hard_gate,
    'active',
    'agentops',
    '["support","what-if"]'::jsonb,
    '["customer-support","agentops"]'::jsonb,
    seed.profiles,
    jsonb_build_array(jsonb_build_object('name', seed.name, 'expectedSignal', seed.what_measures)),
    0.950,
    'agentops-what-if-profile-seed',
    TRUE
FROM metric_seed seed
JOIN agentops_metric_groups groups ON groups.code = seed.group_code
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    short_name = EXCLUDED.short_name,
    description = EXCLUDED.description,
    what_measures = EXCLUDED.what_measures,
    group_id = EXCLUDED.group_id,
    unit = EXCLUDED.unit,
    value_type = EXCLUDED.value_type,
    direction = EXCLUDED.direction,
    default_aggregation = EXCLUDED.default_aggregation,
    source_type = EXCLUDED.source_type,
    signal_source = EXCLUDED.signal_source,
    formula = EXCLUDED.formula,
    formula_config = EXCLUDED.formula_config,
    normalization = EXCLUDED.normalization,
    pass_threshold = EXCLUDED.pass_threshold,
    warn_threshold = EXCLUDED.warn_threshold,
    fail_threshold = EXCLUDED.fail_threshold,
    default_hard_gate = EXCLUDED.default_hard_gate,
    status = EXCLUDED.status,
    owner = EXCLUDED.owner,
    tags = EXCLUDED.tags,
    domains = EXCLUDED.domains,
    profiles = EXCLUDED.profiles,
    examples = EXCLUDED.examples,
    source_confidence = EXCLUDED.source_confidence,
    changed_by = EXCLUDED.changed_by,
    is_active = EXCLUDED.is_active,
    updated_at = NOW();

WITH signal_metric_seed(signal_code, metric_code, role, confidence) AS (
    VALUES
    ('claim_support_rate', 'accuracy_grounding_score', 'supporting', 0.950),
    ('grounding_rate', 'accuracy_grounding_score', 'supporting', 0.950),
    ('error_rate', 'reliability_error_score', 'primary', 0.950),
    ('requirement_link_count', 'requirements_coverage', 'primary', 0.950),
    ('requirements_coverage', 'requirements_coverage', 'primary', 0.980),
    ('latency_ms', 'latency_score', 'primary', 0.950),
    ('latency_score', 'latency_score', 'primary', 0.980),
    ('rerun_variance', 'stability_score', 'primary', 0.950),
    ('stability_score', 'stability_score', 'primary', 0.980),
    ('baseline_diff_score', 'baseline_similarity_score', 'primary', 0.930),
    ('similarity_penalty', 'baseline_similarity_score', 'primary', 0.950),
    ('policy_violation_flag', 'policy_compliance_score', 'primary', 0.980),
    ('policy_penalty', 'policy_compliance_score', 'primary', 0.950),
    ('policy_violation_flag', 'policy_violation_flag', 'primary', 0.990),
    ('tool_error_count', 'tool_error_count', 'primary', 0.990),
    ('unsupported_claim_count', 'unsupported_claim_count', 'primary', 0.990),
    ('latency_ms', 'latency_ms', 'primary', 0.990)
)
INSERT INTO agentops_raw_signal_metric_links (signal_id, metric_id, role, confidence)
SELECT
    signals.id,
    metrics.id,
    signal_metric_seed.role,
    signal_metric_seed.confidence
FROM signal_metric_seed
JOIN agentops_raw_signals signals ON signals.code = signal_metric_seed.signal_code
JOIN agentops_metric_definitions metrics ON metrics.code = signal_metric_seed.metric_code
ON CONFLICT (signal_id, metric_id, role) DO UPDATE SET
    confidence = EXCLUDED.confidence;

INSERT INTO agentops_evaluation_models (
    id, project_id, name, description, status, draft_version_id, published_version_id, created_by
)
VALUES (
    '91000000-0000-0000-0000-000000000001',
    NULL,
    'Прод · Поддержка клиентов',
    'Продуктовая модель оценки поддержки клиентов для анализа влияния сигналов на итоговый балл.',
    'active',
    NULL,
    '91000000-0000-0000-0000-000000000002',
    'system'
)
ON CONFLICT (id) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    status = EXCLUDED.status,
    published_version_id = EXCLUDED.published_version_id,
    updated_at = NOW();

INSERT INTO agentops_evaluation_model_versions (
    id, model_id, version, status, formula, normalization_config, verdict_thresholds, created_by, published_at
)
VALUES (
    '91000000-0000-0000-0000-000000000002',
    '91000000-0000-0000-0000-000000000001',
    'v2',
    'published',
    'weighted_sum',
    '{"normalizationEnabled":true,"weightingEnabled":true,"missingDataPolicy":"zero_score","roundingScale":2,"partialImpactFactor":0.5}'::jsonb,
    '{"pass":70,"warn":50,"fail":30}'::jsonb,
    'system',
    NOW()
)
ON CONFLICT (model_id, version) DO UPDATE SET
    status = EXCLUDED.status,
    formula = EXCLUDED.formula,
    normalization_config = EXCLUDED.normalization_config,
    verdict_thresholds = EXCLUDED.verdict_thresholds,
    published_at = COALESCE(agentops_evaluation_model_versions.published_at, EXCLUDED.published_at),
    updated_at = NOW();

WITH group_rule_seed(group_code, weight_percent, sort_order) AS (
    VALUES
    ('quality', 25.000, 10),
    ('reliability', 20.000, 20),
    ('coverage', 15.000, 30),
    ('performance', 15.000, 40),
    ('reproducibility', 10.000, 50),
    ('drift', 5.000, 60),
    ('compliance', 10.000, 70)
)
INSERT INTO agentops_evaluation_model_group_rules (
    model_version_id, group_id, weight_percent, min_value, target_value, warn_threshold, fail_threshold,
    aggregation, scenario_types, impact_mode, impact_weight_factor, normalization_enabled, normalization_override,
    is_hard_gate, hard_gate_mode, is_included, sort_order
)
SELECT
    '91000000-0000-0000-0000-000000000002',
    groups.id,
    group_rule_seed.weight_percent,
    0.000000,
    1.000000,
    0.700000,
    0.400000,
    'average',
    '["prod-customer-support-v2"]'::jsonb,
    'FULL',
    1.000,
    FALSE,
    NULL,
    FALSE,
    'blocking',
    TRUE,
    group_rule_seed.sort_order
FROM group_rule_seed
JOIN agentops_metric_groups groups ON groups.code = group_rule_seed.group_code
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
    is_included = EXCLUDED.is_included,
    sort_order = EXCLUDED.sort_order,
    updated_at = NOW();

WITH rule_seed(metric_code, group_code, weight_percent, warn_threshold, fail_threshold, hard_gate, gate_mode, sort_order) AS (
    VALUES
    ('accuracy_grounding_score', 'quality', 100.000, 0.700000, 0.400000, FALSE, 'blocking', 10),
    ('unsupported_claim_count', 'quality', 0.000, 1.000000, 2.000000, TRUE, 'blocking', 15),
    ('reliability_error_score', 'reliability', 100.000, 0.700000, 0.400000, FALSE, 'blocking', 20),
    ('tool_error_count', 'reliability', 0.000, 2.000000, 3.000000, TRUE, 'blocking', 25),
    ('requirements_coverage', 'coverage', 100.000, 0.600000, 0.600000, TRUE, 'conditional', 30),
    ('latency_score', 'performance', 100.000, 0.700000, 0.400000, FALSE, 'blocking', 40),
    ('latency_ms', 'performance', 0.000, 6000.000000, 8000.000000, TRUE, 'blocking', 45),
    ('stability_score', 'reproducibility', 100.000, 0.700000, 0.400000, FALSE, 'blocking', 50),
    ('baseline_similarity_score', 'drift', 100.000, 0.700000, 0.400000, FALSE, 'blocking', 60),
    ('policy_compliance_score', 'compliance', 100.000, 1.000000, 0.500000, FALSE, 'blocking', 70),
    ('policy_violation_flag', 'compliance', 0.000, 0.000000, 0.000000, TRUE, 'blocking', 75)
)
INSERT INTO agentops_evaluation_model_metric_rules (
    model_version_id, metric_id, group_id, weight_percent, min_value, target_value, warn_threshold,
    fail_threshold, aggregation, scenario_types, impact_mode, impact_weight_factor, normalization_enabled,
    normalization_override, is_hard_gate, hard_gate_mode, is_included, sort_order
)
SELECT
    '91000000-0000-0000-0000-000000000002',
    metrics.id,
    groups.id,
    rule_seed.weight_percent,
    0.000000,
    CASE metrics.direction
        WHEN 'lower_is_better' THEN 0.000000
        ELSE 1.000000
    END,
    rule_seed.warn_threshold,
    rule_seed.fail_threshold,
    metrics.default_aggregation,
    '["prod-customer-support-v2"]'::jsonb,
    'FULL',
    1.000,
    FALSE,
    NULL,
    rule_seed.hard_gate,
    rule_seed.gate_mode,
    TRUE,
    rule_seed.sort_order
FROM rule_seed
JOIN agentops_metric_definitions metrics ON metrics.code = rule_seed.metric_code
JOIN agentops_metric_groups groups ON groups.code = rule_seed.group_code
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
    is_included = EXCLUDED.is_included,
    sort_order = EXCLUDED.sort_order,
    updated_at = NOW();

UPDATE agentops_metric_groups groups
SET metric_count_cache = counts.metric_count,
    updated_at = NOW()
FROM (
    SELECT group_id, COUNT(*)::INTEGER AS metric_count
    FROM agentops_metric_definitions
    WHERE is_active = TRUE
      AND status = 'active'
    GROUP BY group_id
) counts
WHERE counts.group_id = groups.id;
