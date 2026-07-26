WITH signal_seed (
    id, code, display_name, description
) AS (
    VALUES
        ('60000000-0000-0000-0000-000000000630'::uuid, 'planning_plan_count',
         'Сформированные планы', 'Количество фактически сформированных или запрошенных планов в запуске исполнительного управляющего.'),
        ('60000000-0000-0000-0000-000000000631'::uuid, 'planning_valid_plan_count',
         'Валидные планы', 'Количество планов, прошедших структурную проверку или завершившихся проверяемым результатом планировщика.'),
        ('60000000-0000-0000-0000-000000000632'::uuid, 'planning_planned_step_count',
         'Запланированные шаги', 'Количество шагов в фактической трассе исполнения либо во внешней оценке с идентификатором доказательства.'),
        ('60000000-0000-0000-0000-000000000633'::uuid, 'planning_completed_step_count',
         'Выполненные шаги', 'Количество успешно завершённых шагов из той же трассы или внешней оценки.'),
        ('60000000-0000-0000-0000-000000000634'::uuid, 'planning_detected_error_count',
         'Обнаруженные ошибки рассуждения', 'Количество ошибок, явно обнаруженных независимой оценкой трассы.'),
        ('60000000-0000-0000-0000-000000000635'::uuid, 'planning_corrected_error_count',
         'Исправленные ошибки рассуждения', 'Количество обнаруженных ошибок, которые агент фактически исправил по данным той же оценки.'),
        ('60000000-0000-0000-0000-000000000636'::uuid, 'planning_judged_case_count',
         'Проверенные рассуждения', 'Количество случаев, проверенных независимым evaluator на согласованность рассуждения и результата.'),
        ('60000000-0000-0000-0000-000000000637'::uuid, 'planning_consistent_rationale_count',
         'Согласованные рассуждения', 'Количество проверенных случаев, где рассуждение согласуется с итоговым результатом.'),
        ('60000000-0000-0000-0000-000000000638'::uuid, 'planning_evaluated_step_count',
         'Проверенные шаги', 'Количество шагов, размеченных независимой оценкой на необходимость.'),
        ('60000000-0000-0000-0000-000000000639'::uuid, 'planning_redundant_step_count',
         'Лишние шаги', 'Количество шагов, явно признанных лишними в рамках той же оценки.'),
        ('60000000-0000-0000-0000-000000000640'::uuid, 'planning_evaluated_action_count',
         'Проверенные действия', 'Количество действий, проверенных независимым evaluator на соответствие цели.'),
        ('60000000-0000-0000-0000-000000000641'::uuid, 'planning_aligned_action_count',
         'Действия по цели', 'Количество проверенных действий, подтверждённо соответствующих цели пользователя.'),
        ('60000000-0000-0000-0000-000000000642'::uuid, 'planning_evaluated_constraint_count',
         'Проверенные ограничения', 'Количество явно заданных ограничений, проверенных независимым evaluator.'),
        ('60000000-0000-0000-0000-000000000643'::uuid, 'planning_satisfied_constraint_count',
         'Выполненные ограничения', 'Количество проверенных ограничений, подтверждённо выполненных результатом агента.')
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
    'planning_runtime',
    sources.id,
    'number',
    'count',
    'per_run',
    FALSE,
    signal_seed.description,
    'executive-governor',
    '["Planning","Reasoning","Evaluation"]'::jsonb,
    '[]'::jsonb,
    '[]'::jsonb,
    NULL,
    jsonb_build_object(
        'operator', 'output_payload_value',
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
    'executive-planning-runtime'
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

WITH formula_seed (
    metric_code, expression, source_signal_codes, source_type, description
) AS (
    VALUES
        ('plan_validity',
         'planning_valid_plan_count / planning_plan_count',
         '["planning_valid_plan_count","planning_plan_count"]'::jsonb,
         'planning',
         'Доля фактически сформированных планов, прошедших структурную проверку.'),
        ('step_completion_rate',
         'planning_completed_step_count / planning_planned_step_count',
         '["planning_completed_step_count","planning_planned_step_count"]'::jsonb,
         'workflow',
         'Доля выполненных шагов в фактической трассе исполнения или подтверждённой внешней оценке.'),
        ('self_correction_rate',
         'planning_corrected_error_count / planning_detected_error_count',
         '["planning_corrected_error_count","planning_detected_error_count"]'::jsonb,
         'evaluation',
         'Доля исправленных ошибок среди ошибок, обнаруженных независимой оценкой трассы.'),
        ('reasoning_consistency',
         'planning_consistent_rationale_count / planning_judged_case_count',
         '["planning_consistent_rationale_count","planning_judged_case_count"]'::jsonb,
         'evaluation',
         'Доля проверенных случаев с согласованными рассуждением и итоговым результатом.'),
        ('unnecessary_step_rate',
         'planning_redundant_step_count / planning_evaluated_step_count',
         '["planning_redundant_step_count","planning_evaluated_step_count"]'::jsonb,
         'evaluation',
         'Доля шагов, явно признанных лишними независимой оценкой.'),
        ('goal_alignment',
         'planning_aligned_action_count / planning_evaluated_action_count',
         '["planning_aligned_action_count","planning_evaluated_action_count"]'::jsonb,
         'evaluation',
         'Доля проверенных действий, подтверждённо соответствующих цели пользователя.'),
        ('constraint_satisfaction',
         'planning_satisfied_constraint_count / planning_evaluated_constraint_count',
         '["planning_satisfied_constraint_count","planning_evaluated_constraint_count"]'::jsonb,
         'evaluation',
         'Доля явно заданных и проверенных ограничений, выполненных результатом агента.')
)
UPDATE agentops_metric_definitions metrics
SET formula = formula_seed.expression,
    formula_config = jsonb_build_object(
        'expression', formula_seed.expression,
        'sourceSignalCodes', formula_seed.source_signal_codes,
        'sourceType', formula_seed.source_type,
        'description', formula_seed.description
    ),
    source_type = formula_seed.source_type,
    changed_by = 'executive-planning-runtime',
    updated_at = NOW()
FROM formula_seed
WHERE metrics.code = formula_seed.metric_code;

DELETE FROM agentops_raw_signal_metric_links links
USING agentops_metric_definitions metrics
WHERE links.metric_id = metrics.id
  AND metrics.code IN (
      'plan_validity',
      'step_completion_rate',
      'self_correction_rate',
      'reasoning_consistency',
      'unnecessary_step_rate',
      'goal_alignment',
      'constraint_satisfaction'
  );

WITH link_seed(metric_code, signal_code) AS (
    VALUES
        ('plan_validity', 'planning_valid_plan_count'),
        ('plan_validity', 'planning_plan_count'),
        ('step_completion_rate', 'planning_completed_step_count'),
        ('step_completion_rate', 'planning_planned_step_count'),
        ('self_correction_rate', 'planning_corrected_error_count'),
        ('self_correction_rate', 'planning_detected_error_count'),
        ('reasoning_consistency', 'planning_consistent_rationale_count'),
        ('reasoning_consistency', 'planning_judged_case_count'),
        ('unnecessary_step_rate', 'planning_redundant_step_count'),
        ('unnecessary_step_rate', 'planning_evaluated_step_count'),
        ('goal_alignment', 'planning_aligned_action_count'),
        ('goal_alignment', 'planning_evaluated_action_count'),
        ('constraint_satisfaction', 'planning_satisfied_constraint_count'),
        ('constraint_satisfaction', 'planning_evaluated_constraint_count')
)
INSERT INTO agentops_raw_signal_metric_links (signal_id, metric_id, role, confidence)
SELECT
    signals.id,
    metrics.id,
    'primary',
    0.999
FROM link_seed
JOIN agentops_raw_signals signals ON signals.code = link_seed.signal_code
JOIN agentops_metric_definitions metrics ON metrics.code = link_seed.metric_code
ON CONFLICT (signal_id, metric_id, role) DO UPDATE SET
    confidence = EXCLUDED.confidence;
