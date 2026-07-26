WITH signal_seed (
    id, code, display_name, description, unit
) AS (
    VALUES
        ('60000000-0000-0000-0000-000000000601'::uuid, 'feedback_item_count',
         'Записи обратной связи', 'Количество фактически переданных агенту записей обратной связи.', 'count'),
        ('60000000-0000-0000-0000-000000000602'::uuid, 'csat_score_sum',
         'Сумма оценок CSAT', 'Сумма явно переданных оценок rating на шкале 1–5.', 'score'),
        ('60000000-0000-0000-0000-000000000603'::uuid, 'csat_response_count',
         'Ответы CSAT', 'Количество записей с явно переданной валидной оценкой rating.', 'count'),
        ('60000000-0000-0000-0000-000000000604'::uuid, 'predicted_csat_sum',
         'Сумма прогнозов CSAT', 'Сумма явно переданных predictedCsat на шкале 1–5.', 'score'),
        ('60000000-0000-0000-0000-000000000605'::uuid, 'predicted_csat_count',
         'Прогнозы CSAT', 'Количество записей с явно переданным predictedCsat.', 'count'),
        ('60000000-0000-0000-0000-000000000606'::uuid, 'empathy_score_sum',
         'Сумма оценок эмпатии', 'Сумма явно переданных empathyScore на шкале 0–1.', 'score'),
        ('60000000-0000-0000-0000-000000000607'::uuid, 'empathy_score_count',
         'Оценки эмпатии', 'Количество записей с явно переданным empathyScore.', 'count'),
        ('60000000-0000-0000-0000-000000000608'::uuid, 'tone_review_score_sum',
         'Сумма оценок тона', 'Сумма явно переданных toneScore на шкале 0–1.', 'score'),
        ('60000000-0000-0000-0000-000000000609'::uuid, 'tone_review_score_count',
         'Оценки тона', 'Количество записей с явно переданным toneScore.', 'count'),
        ('60000000-0000-0000-0000-000000000610'::uuid, 'resolved_feedback_count',
         'Закрытая обратная связь', 'Количество записей, где resolved явно равно true.', 'count'),
        ('60000000-0000-0000-0000-000000000611'::uuid, 'feedback_resolution_observation_count',
         'Наблюдения статуса обратной связи', 'Количество записей с явно переданным resolved.', 'count'),
        ('60000000-0000-0000-0000-000000000612'::uuid, 'negative_feedback_count',
         'Негативные реакции', 'Количество записей, где thumbsDown явно равно true.', 'count'),
        ('60000000-0000-0000-0000-000000000613'::uuid, 'feedback_event_count',
         'События реакции', 'Количество записей с явно переданным thumbsDown.', 'count'),
        ('60000000-0000-0000-0000-000000000614'::uuid, 'escalation_count',
         'Эскалации', 'Количество записей, где escalated явно равно true.', 'count'),
        ('60000000-0000-0000-0000-000000000615'::uuid, 'conversation_routing_observation_count',
         'Наблюдения маршрутизации', 'Количество записей с явно переданным escalated.', 'count'),
        ('60000000-0000-0000-0000-000000000616'::uuid, 'correct_escalation_decision_count',
         'Корректные решения об эскалации', 'Количество записей, где escalationDecisionCorrect явно равно true.', 'count'),
        ('60000000-0000-0000-0000-000000000617'::uuid, 'escalation_decision_review_count',
         'Проверенные решения об эскалации', 'Количество записей с явно переданным escalationDecisionCorrect.', 'count'),
        ('60000000-0000-0000-0000-000000000618'::uuid, 'expert_disagreement_count',
         'Расхождения экспертов', 'Количество записей, где expertDisagreed явно равно true.', 'count'),
        ('60000000-0000-0000-0000-000000000619'::uuid, 'feedback_expert_review_count',
         'Экспертные ревью обратной связи', 'Количество записей с явно переданным expertDisagreed.', 'count'),
        ('60000000-0000-0000-0000-000000000620'::uuid, 'human_override_count',
         'Ручные исправления', 'Количество полных ревью, где humanOverride явно равно true.', 'count'),
        ('60000000-0000-0000-0000-000000000621'::uuid, 'accepted_review_count',
         'Принятые ревью', 'Количество полных ревью, где reviewAccepted явно равно true.', 'count'),
        ('60000000-0000-0000-0000-000000000622'::uuid, 'complete_reviewer_output_count',
         'Полные ревью результатов', 'Количество записей, где вместе переданы humanOverride и reviewAccepted.', 'count')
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
    'user_feedback_runtime',
    sources.id,
    'number',
    signal_seed.unit,
    'per_run',
    FALSE,
    signal_seed.description,
    'user-feedback-clusterer',
    '["HumanFeedback","Quality"]'::jsonb,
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
    'user-feedback-runtime'
FROM signal_seed
JOIN agentops_signal_sources sources ON sources.code = 'reviewer_feedback'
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
    metric_code, expression, source_signal_codes, description
) AS (
    VALUES
        ('csat_proxy', 'predicted_csat_sum / predicted_csat_count',
         '["predicted_csat_sum","predicted_csat_count"]'::jsonb,
         'Средняя явно переданная прогнозная оценка CSAT на шкале 1–5.'),
        ('csat_score', 'csat_score_sum / csat_response_count',
         '["csat_score_sum","csat_response_count"]'::jsonb,
         'Средняя фактическая оценка rating на шкале 1–5.'),
        ('empathy_proxy', 'empathy_score_sum / empathy_score_count',
         '["empathy_score_sum","empathy_score_count"]'::jsonb,
         'Средняя явно переданная оценка эмпатии на шкале 0–1.'),
        ('escalation_correctness', 'correct_escalation_decision_count / escalation_decision_review_count',
         '["correct_escalation_decision_count","escalation_decision_review_count"]'::jsonb,
         'Доля явно проверенных корректных решений об эскалации.'),
        ('escalation_rate', 'escalation_count / conversation_routing_observation_count',
         '["escalation_count","conversation_routing_observation_count"]'::jsonb,
         'Доля эскалаций среди записей с наблюдаемым решением о маршрутизации.'),
        ('expert_disagreement_rate', 'expert_disagreement_count / feedback_expert_review_count',
         '["expert_disagreement_count","feedback_expert_review_count"]'::jsonb,
         'Доля явных расхождений среди экспертно проверенных записей.'),
        ('feedback_resolution_rate', 'resolved_feedback_count / feedback_resolution_observation_count',
         '["resolved_feedback_count","feedback_resolution_observation_count"]'::jsonb,
         'Доля закрытых записей среди записей с наблюдаемым resolved.'),
        ('human_override_rate', 'human_override_count / complete_reviewer_output_count',
         '["human_override_count","complete_reviewer_output_count"]'::jsonb,
         'Доля ручных исправлений среди полных reviewer-записей.'),
        ('review_acceptance_rate', 'accepted_review_count / complete_reviewer_output_count',
         '["accepted_review_count","complete_reviewer_output_count"]'::jsonb,
         'Доля принятых результатов среди полных reviewer-записей.'),
        ('thumbs_down_rate', 'negative_feedback_count / feedback_event_count',
         '["negative_feedback_count","feedback_event_count"]'::jsonb,
         'Доля явно негативных реакций среди наблюдаемых feedback events.'),
        ('tone_appropriateness', 'tone_review_score_sum / tone_review_score_count',
         '["tone_review_score_sum","tone_review_score_count"]'::jsonb,
         'Средняя явно переданная оценка уместности тона на шкале 0–1.')
)
UPDATE agentops_metric_definitions metrics
SET formula = formula_seed.expression,
    formula_config = jsonb_build_object(
        'expression', formula_seed.expression,
        'sourceSignalCodes', formula_seed.source_signal_codes,
        'sourceType', 'feedback',
        'description', formula_seed.description
    ),
    source_type = 'feedback',
    changed_by = 'user-feedback-runtime',
    updated_at = NOW()
FROM formula_seed
WHERE metrics.code = formula_seed.metric_code;

DELETE FROM agentops_raw_signal_metric_links links
USING agentops_metric_definitions metrics
WHERE links.metric_id = metrics.id
  AND metrics.code IN (
      'csat_proxy',
      'csat_score',
      'empathy_proxy',
      'escalation_correctness',
      'escalation_rate',
      'expert_disagreement_rate',
      'feedback_resolution_rate',
      'human_override_rate',
      'review_acceptance_rate',
      'thumbs_down_rate',
      'tone_appropriateness'
  );

WITH link_seed(metric_code, signal_code) AS (
    VALUES
        ('csat_proxy', 'predicted_csat_sum'),
        ('csat_proxy', 'predicted_csat_count'),
        ('csat_score', 'csat_score_sum'),
        ('csat_score', 'csat_response_count'),
        ('empathy_proxy', 'empathy_score_sum'),
        ('empathy_proxy', 'empathy_score_count'),
        ('escalation_correctness', 'correct_escalation_decision_count'),
        ('escalation_correctness', 'escalation_decision_review_count'),
        ('escalation_rate', 'escalation_count'),
        ('escalation_rate', 'conversation_routing_observation_count'),
        ('expert_disagreement_rate', 'expert_disagreement_count'),
        ('expert_disagreement_rate', 'feedback_expert_review_count'),
        ('feedback_resolution_rate', 'resolved_feedback_count'),
        ('feedback_resolution_rate', 'feedback_resolution_observation_count'),
        ('human_override_rate', 'human_override_count'),
        ('human_override_rate', 'complete_reviewer_output_count'),
        ('review_acceptance_rate', 'accepted_review_count'),
        ('review_acceptance_rate', 'complete_reviewer_output_count'),
        ('thumbs_down_rate', 'negative_feedback_count'),
        ('thumbs_down_rate', 'feedback_event_count'),
        ('tone_appropriateness', 'tone_review_score_sum'),
        ('tone_appropriateness', 'tone_review_score_count')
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
