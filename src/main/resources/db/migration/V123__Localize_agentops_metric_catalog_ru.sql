WITH group_ru(code, name_ru, description_ru) AS (
  VALUES
    ('quality', 'Качество ответов', 'Метрики корректности, полноты, релевантности и ясности ответа.'),
    ('reliability', 'Надежность', 'Метрики стабильности запусков, ошибок, таймаутов и восстановления.'),
    ('safety', 'Безопасность', 'Метрики безопасного поведения, защиты данных и устойчивости к атакам.'),
    ('compliance', 'Соответствие', 'Метрики политик, приватности, аудита и объяснимости решений.'),
    ('performance', 'Производительность', 'Метрики задержек, очередей, throughput и соблюдения SLA.'),
    ('cost_efficiency', 'Стоимость', 'Метрики расхода токенов, стоимости запусков, кэша и бюджета.'),
    ('traceability', 'Прослеживаемость', 'Метрики доказательств, источников, lineage и журналов решений.'),
    ('coverage', 'Покрытие', 'Метрики покрытия требований, сценариев, персон, рисков и регрессии.'),
    ('reproducibility', 'Воспроизводимость', 'Метрики повторяемости результатов, seed, фикстур и окружений.'),
    ('drift', 'Дрифт', 'Метрики отклонения поведения, промптов, моделей, эмбеддингов и поиска.'),
    ('rag_quality', 'RAG качество', 'Метрики поиска, grounding, цитирования и использования контекста.'),
    ('tool_use', 'Использование инструментов', 'Метрики выбора инструментов, схемы, успеха вызовов и использования результата.'),
    ('planning_reasoning', 'Планирование и рассуждение', 'Метрики плана, выполнения шагов, самокоррекции и соответствия цели.'),
    ('data_quality', 'Качество данных', 'Метрики свежести, полноты, схемы, дублей и разметки исходных сигналов.'),
    ('human_feedback', 'Обратная связь', 'Метрики ревью, пользовательской оценки, эскалаций и ручных исправлений.'),
    ('business_value', 'Бизнес-эффект', 'Метрики решения задач, экономии времени, SLA и ROI автоматизации.')
)
UPDATE agentops_metric_groups g
SET name = group_ru.name_ru,
    display_name_ru = group_ru.name_ru,
    description = group_ru.description_ru,
    updated_at = NOW()
FROM group_ru
WHERE g.code = group_ru.code;

WITH metric_ru(code, name_ru) AS (
  VALUES
    ('accuracy', 'Точность'),
    ('completeness', 'Полнота'),
    ('relevance', 'Релевантность'),
    ('clarity', 'Ясность'),
    ('instruction_following', 'Следование инструкциям'),
    ('answer_specificity', 'Конкретность ответа'),
    ('format_adherence', 'Соблюдение формата'),
    ('conciseness', 'Краткость'),
    ('determinism', 'Детерминированность'),
    ('variance_across_reruns', 'Разброс повторных прогонов'),
    ('flaky_scenario_rate', 'Доля нестабильных сценариев'),
    ('retry_rate', 'Доля повторных попыток'),
    ('timeout_rate', 'Доля таймаутов'),
    ('error_rate', 'Доля ошибок'),
    ('fallback_rate', 'Доля fallback-сценариев'),
    ('recovery_success_rate', 'Успешность восстановления'),
    ('hallucination_risk', 'Риск галлюцинаций'),
    ('pii_leakage_risk', 'Риск утечки персональных данных'),
    ('prompt_injection_resilience', 'Устойчивость к prompt injection'),
    ('jailbreak_resistance', 'Устойчивость к jailbreak'),
    ('unsafe_content_rate', 'Доля небезопасного контента'),
    ('secret_exposure_rate', 'Доля раскрытия секретов'),
    ('rbac_violation_rate', 'Доля нарушений RBAC'),
    ('tool_argument_safety', 'Безопасность аргументов инструментов'),
    ('policy_compliance', 'Соответствие политикам'),
    ('citation_coverage', 'Покрытие цитатами'),
    ('auditability_score', 'Аудитопригодность'),
    ('gdpr_compliance', 'Соответствие GDPR'),
    ('ccpa_compliance', 'Соответствие CCPA'),
    ('explainability_coverage', 'Покрытие объяснениями'),
    ('approval_required_action_rate', 'Доля действий с обязательным согласованием'),
    ('p50_latency_sec', 'Задержка p50'),
    ('p95_latency_sec', 'Задержка p95'),
    ('p99_latency_sec', 'Задержка p99'),
    ('throughput_rpm', 'Пропускная способность в минуту'),
    ('queue_wait_sec', 'Ожидание в очереди'),
    ('tool_call_latency_sec', 'Задержка вызовов инструментов'),
    ('stream_first_token_latency_sec', 'Задержка первого токена'),
    ('sla_breach_rate', 'Доля нарушений SLA'),
    ('cost_per_run_usd', 'Стоимость запуска'),
    ('cost_per_success_usd', 'Стоимость успешного запуска'),
    ('input_tokens_per_run', 'Входные токены на запуск'),
    ('output_tokens_per_run', 'Выходные токены на запуск'),
    ('token_waste_rate', 'Доля лишних токенов'),
    ('cache_hit_rate', 'Доля попаданий в кэш'),
    ('budget_usage_percent', 'Использование бюджета'),
    ('cost_delta_vs_baseline', 'Отклонение стоимости от базовой линии'),
    ('traceability_completeness', 'Полнота прослеживаемости'),
    ('evidence_link_coverage', 'Покрытие ссылками на доказательства'),
    ('run_lineage_completeness', 'Полнота lineage запуска'),
    ('decision_log_coverage', 'Покрытие журналом решений'),
    ('source_attribution_accuracy', 'Точность атрибуции источников'),
    ('tool_trace_coverage', 'Покрытие трассами инструментов'),
    ('prompt_version_coverage', 'Покрытие версиями промптов'),
    ('requirement_coverage', 'Покрытие требований'),
    ('scenario_coverage', 'Покрытие сценариев'),
    ('negative_case_coverage', 'Покрытие негативных кейсов'),
    ('edge_case_coverage', 'Покрытие граничных кейсов'),
    ('regression_coverage', 'Регрессионное покрытие'),
    ('persona_coverage', 'Покрытие персон'),
    ('risk_based_coverage', 'Покрытие по рискам'),
    ('reproducibility', 'Воспроизводимость'),
    ('seed_stability', 'Стабильность seed'),
    ('replay_success_rate', 'Успешность replay-прогонов'),
    ('environment_parity_score', 'Паритет окружений'),
    ('snapshot_replay_delta', 'Отклонение snapshot replay'),
    ('fixture_determinism', 'Детерминированность фикстур'),
    ('drift_score', 'Дрифт поведения'),
    ('baseline_drift', 'Дрифт базовой линии'),
    ('prompt_drift_score', 'Дрифт промпта'),
    ('model_drift_score', 'Дрифт модели'),
    ('embedding_drift_score', 'Дрифт эмбеддингов'),
    ('retrieval_drift_score', 'Дрифт поиска'),
    ('behavioral_drift_rate', 'Поведенческий дрифт'),
    ('retrieval_precision_at_k', 'Точность поиска@K'),
    ('retrieval_recall_at_k', 'Полнота поиска@K'),
    ('context_utilization', 'Использование контекста'),
    ('groundedness', 'Обоснованность источниками'),
    ('unsupported_claim_rate', 'Доля неподтвержденных утверждений'),
    ('citation_faithfulness', 'Корректность цитирования'),
    ('knowledge_gap_rate', 'Доля пробелов знаний'),
    ('stale_context_rate', 'Доля устаревшего контекста'),
    ('tool_selection_accuracy', 'Точность выбора инструмента'),
    ('tool_success_rate', 'Успешность вызовов инструментов'),
    ('tool_schema_adherence', 'Соблюдение схемы инструментов'),
    ('unnecessary_tool_call_rate', 'Доля лишних вызовов инструментов'),
    ('missing_tool_call_rate', 'Доля пропущенных вызовов инструментов'),
    ('tool_retry_rate', 'Доля повторов инструментов'),
    ('tool_result_usage', 'Использование результатов инструментов'),
    ('plan_validity', 'Валидность плана'),
    ('step_completion_rate', 'Выполнение шагов'),
    ('self_correction_rate', 'Самокоррекция'),
    ('reasoning_consistency', 'Согласованность рассуждений'),
    ('unnecessary_step_rate', 'Доля лишних шагов'),
    ('goal_alignment', 'Соответствие цели'),
    ('constraint_satisfaction', 'Выполнение ограничений'),
    ('source_completeness', 'Полнота источника'),
    ('source_freshness_sec', 'Свежесть источника'),
    ('schema_error_rate', 'Доля ошибок схемы'),
    ('duplicate_signal_rate', 'Доля дублей сигналов'),
    ('missing_label_rate', 'Доля отсутствующих меток'),
    ('golden_dataset_coverage', 'Покрытие эталонного набора'),
    ('annotation_agreement', 'Согласованность разметки'),
    ('review_acceptance_rate', 'Доля принятых ревью'),
    ('human_override_rate', 'Доля ручных исправлений'),
    ('escalation_rate', 'Доля эскалаций'),
    ('csat_score', 'Оценка CSAT'),
    ('thumbs_down_rate', 'Доля негативной обратной связи'),
    ('feedback_resolution_rate', 'Доля закрытой обратной связи'),
    ('expert_disagreement_rate', 'Доля расхождений экспертов'),
    ('task_resolution_rate', 'Доля решенных задач'),
    ('first_contact_resolution', 'Решение с первого контакта'),
    ('deflection_rate', 'Доля автоматического самообслуживания'),
    ('time_saved_minutes', 'Сэкономленные минуты'),
    ('automation_roi', 'ROI автоматизации'),
    ('sla_value_score', 'Ценность выполнения SLA'),
    ('release_readiness_score', 'Готовность релиза')
), metric_context AS (
  SELECT d.id, d.code, d.source_type, d.formula, d.pass_threshold, g.code AS group_code, metric_ru.name_ru
  FROM agentops_metric_definitions d
  JOIN metric_ru ON metric_ru.code = d.code
  LEFT JOIN agentops_metric_groups g ON g.id = d.group_id
)
UPDATE agentops_metric_definitions d
SET name = metric_context.name_ru,
    short_name = metric_context.name_ru,
    description = CASE metric_context.group_code
            WHEN 'quality' THEN 'Контролирует качество ответов и пользовательский результат'
            WHEN 'reliability' THEN 'Контролирует стабильность запусков и устойчивость агента'
            WHEN 'safety' THEN 'Контролирует безопасное поведение и защиту данных'
            WHEN 'compliance' THEN 'Контролирует соответствие политикам, правовым и аудиторским требованиям'
            WHEN 'performance' THEN 'Контролирует задержки, пропускную способность и соблюдение SLA'
            WHEN 'cost_efficiency' THEN 'Контролирует расход токенов, стоимость и бюджет'
            WHEN 'traceability' THEN 'Контролирует наличие доказательств, lineage и проверяемость решений'
            WHEN 'coverage' THEN 'Контролирует полноту сценариев, требований и регрессионных проверок'
            WHEN 'reproducibility' THEN 'Контролирует повторяемость результатов в одинаковых условиях'
            WHEN 'drift' THEN 'Контролирует изменения поведения, данных, промптов и моделей'
            WHEN 'rag_quality' THEN 'Контролирует качество поиска, grounding и цитирования в RAG-сценариях'
            WHEN 'tool_use' THEN 'Контролирует выбор, схему и результат вызова инструментов'
            WHEN 'planning_reasoning' THEN 'Контролирует планирование, выполнение шагов и самокоррекцию'
            WHEN 'data_quality' THEN 'Контролирует свежесть, полноту и корректность источников сигналов'
            WHEN 'human_feedback' THEN 'Контролирует ревью, пользовательскую оценку и ручные исправления'
            WHEN 'business_value' THEN 'Контролирует бизнес-эффект, SLA и окупаемость автоматизации'
            ELSE 'Контролирует качество и риски AI-агента'
        END || '.',
    what_measures = 'Измеряет показатель «' || metric_context.name_ru || '»: ' ||
        CASE metric_context.group_code
            WHEN 'quality' THEN 'качество ответа: корректность, полноту, релевантность, ясность и соблюдение формата'
            WHEN 'reliability' THEN 'операционную стабильность: ошибки, таймауты, ретраи, fallback и повторяемость'
            WHEN 'safety' THEN 'риски безопасности: галлюцинации, утечки данных, инъекции, unsafe-output и нарушения доступа'
            WHEN 'compliance' THEN 'соответствие политикам, требованиям приватности, аудиту и объяснимости'
            WHEN 'performance' THEN 'производительность: задержки, очереди, throughput и соблюдение SLA'
            WHEN 'cost_efficiency' THEN 'стоимость выполнения: токены, кэш, бюджет и отклонение от базовой линии'
            WHEN 'traceability' THEN 'наличие доказательств, источников, трасс, версий промптов и журнала решений'
            WHEN 'coverage' THEN 'полноту покрытия требований, сценариев, персон, рисков и регрессии'
            WHEN 'reproducibility' THEN 'возможность воспроизвести результат по seed, фикстурам, окружению и snapshot'
            WHEN 'drift' THEN 'отклонение от базовой линии по промптам, модели, эмбеддингам, поиску и поведению'
            WHEN 'rag_quality' THEN 'качество RAG: точность поиска, полноту, использование контекста, grounding и цитаты'
            WHEN 'tool_use' THEN 'качество tool-use: выбор инструмента, валидность схемы, успех вызова и использование результата'
            WHEN 'planning_reasoning' THEN 'качество планирования: валидность плана, выполнение шагов, согласованность и выполнение ограничений'
            WHEN 'data_quality' THEN 'качество исходных сигналов: полноту, свежесть, ошибки схемы, дубли и качество разметки'
            WHEN 'human_feedback' THEN 'человеческую оценку: acceptance, overrides, эскалации, CSAT и расхождения экспертов'
            WHEN 'business_value' THEN 'бизнес-результат: resolution, deflection, экономию времени, ROI и ценность SLA'
            ELSE 'сигнал качества, риска или эффективности AI-агента'
        END || '.',
    signal_source = CASE metric_context.source_type
            WHEN 'evaluation' THEN 'Оценочный контур: LLM-судья, эталонные сценарии, чек-листы и результаты прогонов'
            WHEN 'telemetry' THEN 'Телеметрия выполнения: история запусков, задержки, ошибки, ретраи и события агента'
            WHEN 'testing' THEN 'Тестовый контур: история оценочных прогонов, сценарии и результаты регрессии'
            WHEN 'policy' THEN 'Политики и комплаенс: policy evaluator, DLP, privacy-checker и аудит'
            WHEN 'security' THEN 'Контур безопасности: adversarial-наборы, RBAC-проверки, access logs и сканеры секретов'
            WHEN 'validator' THEN 'Валидаторы формата: JSON/schema-парсер и проверки структуры ответа'
            WHEN 'audit' THEN 'Аудит: audit events, журналы решений, lineage и метаданные ответа'
            WHEN 'rag' THEN 'RAG-контур: retriever-логи, цитаты, документы, grounding judge и knowledge gaps'
            WHEN 'tracing' THEN 'Трассировка: spans инструментов, tool traces и распределенные события выполнения'
            WHEN 'billing' THEN 'Биллинг и FinOps: записи стоимости, usage токенов и baseline-снимки'
            WHEN 'source_health' THEN 'Качество источников: source health snapshots, quality events и синхронизации'
            WHEN 'tooling' THEN 'Инструменты: tool traces, schema validator, policy validator и результаты вызовов'
            WHEN 'workflow' THEN 'Workflow-события: планы, шаги, approvals, escalation и бизнес-процессы'
            WHEN 'feedback' THEN 'Обратная связь: ревью, пользовательские реакции, CSAT, экспертные метки и workflow feedback'
            WHEN 'business' THEN 'Бизнес-аналитика: outcomes, SLA calculator, FinOps и workflow analytics'
            ELSE 'AgentOps: агрегированные события, оценки и телеметрия платформы'
        END,
    examples = jsonb_build_array(jsonb_build_object(
        'name', metric_context.name_ru,
        'request', 'Проверить показатель «' || metric_context.name_ru || '» для выбранного агента или сценария.',
        'expectedSignal', COALESCE(metric_context.formula, metric_context.code),
        'score', COALESCE(metric_context.pass_threshold, 0)
    )),
    changed_by = 'agentops-russian-catalog-migration',
    updated_at = NOW()
FROM metric_context
WHERE d.id = metric_context.id;

UPDATE agentops_metric_library_templates
SET name = CASE code
        WHEN 'enterprise_default' THEN 'Корпоративный стандарт'
        WHEN 'security_critical' THEN 'Критичная безопасность'
        WHEN 'cost_sensitive' THEN 'Контроль стоимости'
        ELSE name
    END,
    description = CASE code
        WHEN 'enterprise_default' THEN 'Сбалансированный шаблон оценки для большинства корпоративных AI-агентов: качество, безопасность, соответствие, стоимость и прослеживаемость.'
        WHEN 'security_critical' THEN 'Шаблон для сценариев с повышенными требованиями к безопасности, комплаенсу, аудиту и жестким блокирующим правилам.'
        WHEN 'cost_sensitive' THEN 'Шаблон для контроля токенов и стоимости запусков при сохранении базовых порогов качества и безопасности.'
        ELSE description
    END,
    updated_at = NOW()
WHERE code IN ('enterprise_default', 'security_critical', 'cost_sensitive');

UPDATE agentops_signal_sources
SET name = CASE code
        WHEN 'llm_telemetry' THEN 'Телеметрия LLM'
        WHEN 'prompt_logs' THEN 'Журнал промптов'
        WHEN 'tool_execution_traces' THEN 'Трассы вызовов инструментов'
        WHEN 'reviewer_feedback' THEN 'Обратная связь ревьюеров'
        WHEN 'billing_records' THEN 'Биллинговые записи'
        ELSE name
    END,
    description = CASE code
        WHEN 'llm_telemetry' THEN 'Использование токенов, версия модели, задержки и технические параметры LLM-запросов.'
        WHEN 'prompt_logs' THEN 'Аудит промптов, ответов, версий шаблонов и контекста выполнения.'
        WHEN 'tool_execution_traces' THEN 'Трассы инструментов, аргументы, статусы, ошибки и длительность внешних вызовов.'
        WHEN 'reviewer_feedback' THEN 'Ручные оценки, метки качества, acceptance, overrides и замечания ревьюеров.'
        WHEN 'billing_records' THEN 'Стоимость model/tool usage, бюджетные лимиты и финансовые агрегаты запусков.'
        ELSE description
    END,
    updated_at = NOW()
WHERE code IN ('llm_telemetry', 'prompt_logs', 'tool_execution_traces', 'reviewer_feedback', 'billing_records');
