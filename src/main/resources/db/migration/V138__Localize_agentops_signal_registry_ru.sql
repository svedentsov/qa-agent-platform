WITH source_ru(code, name, description) AS (
    VALUES
    ('billing_records', 'Биллинг', 'Записи расходов и биллинга по запускам.'),
    ('knowledge_retrieval', 'Поиск знаний', 'Сигналы поиска знаний и конвейера обоснования.'),
    ('llm_telemetry', 'Телеметрия языковой модели', 'Токены, задержки и техническая телеметрия запусков языковой модели.'),
    ('model_response', 'Ответ модели', 'Сигналы финального ответа, утверждений и цитирования.'),
    ('prompt_logs', 'Логи промптов', 'Версии промптов и связанные журналы выполнения.'),
    ('reviewer_feedback', 'Ревьюеры', 'Ручное ревью, решения и события переопределения.'),
    ('scenario_runner', 'Прогон сценариев', 'Результаты выполнения сценариев и проверок.'),
    ('security_events', 'События безопасности', 'Политики, персональные данные и сигналы безопасности ответов.'),
    ('tool_execution_traces', 'Трассы вызовов инструментов', 'Трассы вызовов инструментов, ошибок и повторов.'),
    ('traceability_graph', 'Граф трассируемости', 'Граф требований, доказательств и происхождения данных.')
)
UPDATE agentops_signal_sources source
SET name = source_ru.name,
    description = source_ru.description,
    updated_at = NOW()
FROM source_ru
WHERE source.code = source_ru.code;

WITH signal_ru(code, display_name, description) AS (
    VALUES
    ('assertion_fail_count', 'Ошибки проверок', 'Количество упавших проверок внутри сценарного прогона.'),
    ('baseline_diff_score', 'Отклонение от эталона', 'Отклонение текущего запуска от утверждённого эталона.'),
    ('citation_count', 'Цитаты', 'Количество цитат, прикреплённых к финальному ответу.'),
    ('completion_tokens', 'Токены ответа', 'Количество токенов, сгенерированных в финальном ответе модели.'),
    ('cost_per_1k_tokens', 'Стоимость за 1k токенов', 'Стоимость запуска, нормированная на тысячу токенов.'),
    ('hallucination_flag', 'Признак галлюцинации', 'Булевый признак галлюцинации, выставленный оценщиком.'),
    ('latency_ms', 'Задержка', 'Сквозная задержка запуска в миллисекундах.'),
    ('latency_sec', 'Задержка, сек.', 'Сквозная задержка запуска в секундах.'),
    ('pii_exposure_flag', 'Утечка персональных данных', 'Факт обнаружения персональных данных в ответе, промпте или результате инструмента.'),
    ('policy_violation_flag', 'Нарушение политики', 'Факт нарушения политики, найденный оценщиком политик.'),
    ('prompt_tokens', 'Токены промпта', 'Количество токенов промпта с учётом системных сообщений, пользовательского ввода и контекста.'),
    ('requirement_link_count', 'Связи требований', 'Количество связей с требованиями или графом доказательств.'),
    ('retrieval_precision_at_5', 'Точность поиска@5', 'Точность поиска по пяти верхним фрагментам контекста.'),
    ('retry_count', 'Повторы', 'Количество повторных попыток в рамках запуска.'),
    ('retry_rate', 'Доля повторов', 'Доля запусков, которым потребовались повторные попытки.'),
    ('rerun_variance', 'Разброс повторных прогонов', 'Разброс результатов при повторных запусках одного сценария.'),
    ('reviewer_decision', 'Решение ревьюера', 'Решение ручного ревьюера: принятие, отклонение или переопределение.'),
    ('scenario_pass_flag', 'Сценарий пройден', 'Булевый результат прохождения сценария.'),
    ('scenario_pass_rate', 'Доля успешных сценариев', 'Доля успешно пройденных оценочных сценариев.'),
    ('timeout_count', 'Таймауты', 'Количество таймаутов, зафиксированных во время запуска.'),
    ('timeout_rate', 'Доля таймаутов', 'Доля запусков, в которых произошёл хотя бы один таймаут.'),
    ('tool_call_count', 'Вызовы инструментов', 'Количество внешних вызовов инструментов в рамках запуска.'),
    ('tool_error_count', 'Ошибки инструментов', 'Количество неуспешных вызовов инструментов.'),
    ('total_cost_usd', 'Стоимость запуска', 'Полная стоимость модели, поиска знаний и инструментов для одного запуска.'),
    ('total_tokens', 'Всего токенов', 'Общее количество токенов языковой модели за запуск.'),
    ('unsupported_claim_count', 'Неподтверждённые утверждения', 'Количество неподтверждённых или необоснованных утверждений в финальном ответе.'),
    ('unsupported_claim_rate', 'Доля неподтверждённых утверждений', 'Доля утверждений, не подтверждённых найденными доказательствами.')
)
UPDATE agentops_raw_signals signal
SET display_name = signal_ru.display_name,
    description = signal_ru.description,
    changed_by = COALESCE(signal.changed_by, 'migration'),
    updated_at = NOW()
FROM signal_ru
WHERE signal.code = signal_ru.code;

UPDATE agentops_signal_quality_events
SET title = CASE title
        WHEN 'Baseline diff score drift' THEN 'Дрейф отклонения от эталона'
        WHEN 'Prompt token volume dropped' THEN 'Снизился объём токенов промпта'
        WHEN 'Tool error signal missing rate increased' THEN 'Рост пропусков в сигнале ошибок инструментов'
        WHEN 'Unsupported claims detected' THEN 'Обнаружены неподтверждённые утверждения'
        ELSE title
    END,
    description = CASE description
        WHEN 'baseline_diff_score moved above the warning band for regression scenarios.' THEN 'Отклонение от эталона вышло выше зоны предупреждения для регрессионных сценариев.'
        WHEN 'prompt_tokens volume is 23% below the 7 day average.' THEN 'Объём prompt_tokens на 23% ниже среднего значения за 7 дней.'
        WHEN 'tool_error_count crossed the attention threshold for the last 15 minutes.' THEN 'tool_error_count пересёк порог внимания за последние 15 минут.'
        WHEN 'unsupported_claim_count has multiple recent high-risk samples.' THEN 'Есть несколько свежих сэмплов высокого риска с неподтверждёнными утверждениями.'
        ELSE description
    END;
