WITH group_texts(code, name, description) AS (
    VALUES
        ('performance', 'Производительность', 'Сигналы задержки и производительности времени выполнения.'),
        ('usage', 'Использование', 'Сигналы учета токенов и использования.'),
        ('finance', 'Финансы', 'Сигналы согласованности стоимости и тарифов.'),
        ('answer_quality', 'Качество ответа', 'Сигналы утверждений, цитат и качества ответа.'),
        ('tooling', 'Инструменты', 'Сигналы вызовов инструментов и ошибок инструментов.'),
        ('governance', 'Управление', 'Сигналы ревью и политик управления.'),
        ('traceability', 'Трассируемость', 'Сигналы связей с требованиями и доказательствами.'),
        ('regression', 'Регрессия', 'Сигналы сравнения с базовой линией и регрессии.')
)
UPDATE agentops_signal_quality_rule_groups groups
SET name = group_texts.name,
    description = group_texts.description,
    updated_at = NOW()
FROM group_texts
WHERE groups.code = group_texts.code
  AND (groups.name IS DISTINCT FROM group_texts.name
    OR groups.description IS DISTINCT FROM group_texts.description);

WITH rule_texts(code, name, description) AS (
    VALUES
        ('latency_ms_present', 'Сигнал задержки обязателен',
         'Перед расчётом метрик производительности должна быть доступна сквозная задержка.'),
        ('prompt_tokens_non_negative', 'Токены промпта не могут быть отрицательными',
         'Количество токенов промпта не может быть отрицательным.'),
        ('completion_tokens_non_negative', 'Токены ответа не могут быть отрицательными',
         'Количество токенов ответа не может быть отрицательным.'),
        ('cost_per_run_matches_model_pricing', 'Стоимость запуска должна соответствовать тарифам модели',
         'Стоимость запуска должна соответствовать числу токенов и настроенным тарифам модели.'),
        ('citation_count_lte_answer_claim_count', 'Цитат не может быть больше, чем утверждений в ответе',
         'Количество цитат не должно превышать количество утверждений в ответе.'),
        ('tool_error_count_lte_tool_call_count', 'Ошибок инструментов не может быть больше, чем вызовов',
         'Количество неуспешных вызовов инструментов не должно превышать общее число вызовов.'),
        ('reviewer_decision_present_for_critical', 'Решение ревьюера обязательно для критичных сценариев',
         'Для критичных сценариев должен быть передан сигнал с решением ревьюера.'),
        ('requirement_link_count_present_for_tms', 'Связи с требованиями обязательны для TMS-сценариев',
         'Для TMS-сценариев должны быть переданы связи с требованиями и доказательствами.'),
        ('baseline_diff_score_present_for_regression', 'Оценка отличия от базовой линии обязательна для регрессии',
         'Для регрессионной проверки должна быть доступна оценка отличия от базовой линии.'),
        ('structured_output_required', 'Структурированный вывод обязателен',
         'Структурированный вывод обязателен перед расчётом метрик, зависящих от схемы ответа.')
)
UPDATE agentops_signal_quality_rules rules
SET name = rule_texts.name,
    description = rule_texts.description,
    changed_by = 'agentops-signal-quality-ru-localization',
    updated_at = NOW()
FROM rule_texts
WHERE rules.code = rule_texts.code
  AND (rules.name IS DISTINCT FROM rule_texts.name
    OR rules.description IS DISTINCT FROM rule_texts.description);

WITH profile_texts(code, name, description) AS (
    VALUES
        ('default', 'Профиль по умолчанию', 'Профиль качества по умолчанию для расчёта AgentOps-метрик.'),
        ('support-quality', 'Качество поддержки', 'Профиль качества для оценочных запусков агента поддержки.'),
        ('release-readiness', 'Готовность к релизу', 'Профиль качества для релизных и регрессионных проверок.')
)
UPDATE agentops_signal_quality_profiles profiles
SET name = profile_texts.name,
    description = profile_texts.description,
    updated_at = NOW()
FROM profile_texts
WHERE profiles.code = profile_texts.code
  AND (profiles.name IS DISTINCT FROM profile_texts.name
    OR profiles.description IS DISTINCT FROM profile_texts.description);
