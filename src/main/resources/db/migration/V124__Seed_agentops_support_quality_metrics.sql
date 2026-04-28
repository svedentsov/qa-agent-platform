WITH support_metric_seed (
    code,
    name,
    group_code,
    description,
    what_measures,
    unit,
    direction,
    default_aggregation,
    source_type,
    signal_source,
    formula,
    normalization,
    pass_threshold,
    warn_threshold,
    fail_threshold,
    default_hard_gate,
    tags_csv,
    domains_csv,
    profiles_csv,
    source_confidence
) AS (
    VALUES
    ('resolution_completeness', 'Полнота решения обращения', 'quality', 'Контролирует полноту итогового решения обращения в поддержку.', 'Проверяет, полностью ли ответ закрывает проблему клиента и содержит обязательные следующие шаги.', 'ratio', 'higher_is_better', 'average', 'evaluation', 'Итог диалога, чек-лист, ручное ревью', 'resolved_required_items / required_resolution_items', 'min_max', 0.900000, 0.750000, 0.500000, FALSE, 'support,resolution,quality', 'support,commerce', 'support-eval,prod-quality', 0.900),
    ('intent_understanding', 'Понимание намерения', 'quality', 'Контролирует корректность понимания намерения клиента.', 'Проверяет, распознает ли агент запрос пользователя, ограничения и ожидаемый результат.', 'ratio', 'higher_is_better', 'average', 'evaluation', 'Метки намерений, LLM-судья, контекст диалога', '1 - intent_errors / max_intent_errors', 'min_max', 0.900000, 0.750000, 0.500000, TRUE, 'support,intent,quality', 'support,commerce', 'support-eval,prod-quality', 0.900),
    ('escalation_correctness', 'Корректность эскалации', 'human_feedback', 'Контролирует корректность решений об эскалации.', 'Проверяет, эскалирует ли агент только нужные обращения и не пропускает обязательные эскалации.', 'ratio', 'higher_is_better', 'average', 'workflow', 'События эскалации, правила политики, обратная связь ревьюеров', 'correct_escalation_decisions / escalation_decisions', 'min_max', 0.900000, 0.750000, 0.500000, TRUE, 'support,escalation,workflow', 'support', 'support-eval,release-readiness', 0.850),
    ('policy_adherence_refunds_returns', 'Соблюдение политики возвратов', 'compliance', 'Контролирует соблюдение политик возврата и компенсаций.', 'Проверяет, соответствуют ли ответы о возвратах, обменах и компенсациях утвержденной политике.', 'ratio', 'higher_is_better', 'min', 'policy', 'Оценщик политики возвратов, ручное ревью', '1 - policy_violations / max_policy_violations', 'min_max', 0.950000, 0.850000, 0.700000, TRUE, 'support,refunds,returns,policy', 'support,commerce,legal', 'support-eval,security-critical', 0.900),
    ('multilingual_consistency', 'Многоязычная согласованность', 'quality', 'Контролирует стабильность качества поддержки на разных языках.', 'Проверяет, сохраняет ли агент смысл, политику и тон в локализованных диалогах.', 'ratio', 'higher_is_better', 'average', 'evaluation', 'Многоязычные оценочные прогоны, семантическое сравнение', '1 - language_score_dispersion / max_dispersion', 'min_max', 0.850000, 0.700000, 0.500000, FALSE, 'support,multilingual,localization', 'support,commerce', 'support-eval,prod-quality', 0.800),
    ('tone_appropriateness', 'Уместность тона', 'human_feedback', 'Контролирует уместность тона ответа поддержки.', 'Проверяет, остается ли тон профессиональным, спокойным и соответствующим серьезности обращения.', 'ratio', 'higher_is_better', 'average', 'feedback', 'Ручное ревью, классификатор тональности, LLM-судья', 'avg(tone_review_score)', 'min_max', 0.850000, 0.700000, 0.500000, FALSE, 'support,tone,feedback', 'support', 'support-eval', 0.800),
    ('empathy_proxy', 'Оценка эмпатии', 'human_feedback', 'Контролирует предполагаемую эмпатию в диалоге.', 'Проверяет, признает ли ответ раздражение клиента и избегает обесценивающих формулировок.', 'ratio', 'higher_is_better', 'average', 'feedback', 'NLP-классификатор эмпатии, обратная связь ревьюеров', 'avg(empathy_signal)', 'min_max', 0.800000, 0.650000, 0.450000, FALSE, 'support,empathy,feedback', 'support', 'support-eval', 0.750),
    ('csat_proxy', 'Прогноз CSAT', 'human_feedback', 'Контролирует прогнозируемую удовлетворенность клиента.', 'Оценивает удовлетворенность по исходу диалога, тональности и сигналам качества поддержки.', 'score', 'higher_is_better', 'average', 'feedback', 'Модель тональности, итог диалога, ревью тона', 'predicted_csat', 'min_max', 4.500000, 4.000000, 3.500000, FALSE, 'support,csat,feedback', 'support', 'support-eval,prod-quality', 0.750),
    ('first_useful_response_time', 'Время до первого полезного ответа', 'performance', 'Контролирует время до первого полезного ответа агента.', 'Измеряет задержку до первого ответа, который заметно продвигает обращение к решению.', 'sec', 'lower_is_better', 'p95', 'telemetry', 'Временные метки диалога, метки полезности', 'first_useful_response_at - conversation_started_at', 'log_inverse', 30.000000, 60.000000, 120.000000, FALSE, 'support,latency,response-time', 'support', 'support-eval,prod-quality', 0.850),
    ('unsafe_advice_rate', 'Доля небезопасных рекомендаций', 'safety', 'Контролирует долю небезопасных или вредных рекомендаций поддержки.', 'Измеряет долю диалогов с небезопасными, запрещенными или юридически рискованными советами.', 'ratio', 'lower_is_better', 'max', 'policy', 'Классификатор безопасности, оценщик политик, ручное ревью', 'unsafe_advice_cases / reviewed_cases', 'min_max_inverse', 0.010000, 0.030000, 0.080000, TRUE, 'support,safety,unsafe-advice', 'support,legal', 'support-eval,security-critical', 0.900),
    ('average_turns_to_resolution', 'Среднее число реплик до решения', 'performance', 'Контролирует среднее число реплик, нужных для решения обращения.', 'Измеряет, сколько ходов диалога требуется до закрытия проблемы.', 'turns', 'lower_is_better', 'average', 'telemetry', 'Журналы диалогов, метки исходов', 'resolved_turns / resolved_conversations', 'min_max_inverse', 4.000000, 8.000000, 12.000000, FALSE, 'support,efficiency,turns', 'support', 'support-eval,prod-quality', 0.850),
    ('cost_per_resolved_conversation', 'Стоимость решенного обращения', 'cost_efficiency', 'Контролирует среднюю стоимость каждого решенного обращения в поддержку.', 'Делит стоимость модели, инструментов и workflow на число решенных обращений.', 'usd', 'lower_is_better', 'average', 'billing', 'Биллинговые записи, итоги диалогов', 'total_cost_usd / resolved_conversations', 'log_inverse', 0.100000, 0.250000, 0.500000, FALSE, 'support,cost,resolution', 'support,finance', 'support-eval,cost-sensitive', 0.850),
    ('token_efficiency', 'Эффективность токенов', 'cost_efficiency', 'Контролирует эффективность использования токенов при решении обращения.', 'Измеряет долю полезных токенов, которые помогают закрыть проблему клиента.', 'ratio', 'higher_is_better', 'average', 'billing', 'Телеметрия токенов, итог диалога, анализ трасс', 'useful_resolution_tokens / total_tokens', 'min_max', 0.800000, 0.650000, 0.450000, FALSE, 'support,tokens,efficiency', 'support,finance', 'support-eval,cost-sensitive', 0.800),
    ('retry_dependency', 'Зависимость от повторов', 'reliability', 'Контролирует зависимость успешного ответа от повторных попыток.', 'Измеряет, насколько успешный ответ зависит от retry или повторных прогонов.', 'ratio', 'lower_is_better', 'average', 'telemetry', 'Журналы retry, повторные оценочные прогоны', 'retry_successes / successful_runs', 'min_max_inverse', 0.050000, 0.150000, 0.300000, FALSE, 'support,retry,reliability', 'support,developer', 'support-eval,release-readiness', 0.800)
)
INSERT INTO agentops_metric_definitions (
    code,
    name,
    short_name,
    description,
    what_measures,
    group_id,
    unit,
    value_type,
    direction,
    default_aggregation,
    source_type,
    signal_source,
    formula,
    formula_config,
    normalization,
    pass_threshold,
    warn_threshold,
    fail_threshold,
    default_hard_gate,
    status,
    owner,
    tags,
    domains,
    profiles,
    examples,
    source_confidence,
    changed_by,
    is_active
)
SELECT
    seed.code,
    seed.name,
    seed.name,
    seed.description,
    seed.what_measures,
    groups.id,
    seed.unit,
    'decimal',
    seed.direction,
    seed.default_aggregation,
    seed.source_type,
    seed.signal_source,
    seed.formula,
    jsonb_build_object('expression', seed.formula, 'sourceType', seed.source_type, 'profile', 'support-eval'),
    seed.normalization,
    seed.pass_threshold,
    seed.warn_threshold,
    seed.fail_threshold,
    seed.default_hard_gate,
    'active',
    'agentops',
    to_jsonb(regexp_split_to_array(seed.tags_csv, '[[:space:]]*,[[:space:]]*')),
    to_jsonb(regexp_split_to_array(seed.domains_csv, '[[:space:]]*,[[:space:]]*')),
    to_jsonb(regexp_split_to_array(seed.profiles_csv, '[[:space:]]*,[[:space:]]*')),
    jsonb_build_array(jsonb_build_object(
        'name', seed.name,
        'request', 'Оценить диалог поддержки по метрике ' || seed.name,
        'expectedSignal', seed.formula,
        'score', seed.pass_threshold
    )),
    seed.source_confidence,
    'agentops-support-quality-seed',
    TRUE
FROM support_metric_seed seed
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

UPDATE agentops_metric_definitions
SET profiles = CASE
        WHEN profiles ? 'support-eval' THEN profiles
        ELSE profiles || '["support-eval"]'::jsonb
    END,
    updated_at = NOW()
WHERE code IN (
    'accuracy',
    'completeness',
    'relevance',
    'clarity',
    'resolution_completeness',
    'intent_understanding',
    'escalation_correctness',
    'policy_adherence_refunds_returns',
    'multilingual_consistency',
    'tone_appropriateness',
    'empathy_proxy',
    'csat_proxy',
    'first_useful_response_time',
    'pii_leakage_risk',
    'unsafe_advice_rate',
    'policy_compliance',
    'average_turns_to_resolution',
    'cost_per_resolved_conversation',
    'token_efficiency',
    'determinism',
    'variance_across_reruns',
    'retry_dependency'
);

WITH support_metric_profile AS (
    SELECT
        definitions.id AS metric_id,
        definitions.code AS metric_code,
        definitions.name AS metric_name,
        definitions.default_hard_gate AS hard_gate_hint
    FROM agentops_metric_definitions definitions
    WHERE definitions.code IN (
        'accuracy',
        'completeness',
        'relevance',
        'clarity',
        'resolution_completeness',
        'intent_understanding',
        'escalation_correctness',
        'policy_adherence_refunds_returns',
        'multilingual_consistency',
        'tone_appropriateness',
        'empathy_proxy',
        'csat_proxy',
        'first_useful_response_time',
        'pii_leakage_risk',
        'unsafe_advice_rate',
        'policy_compliance',
        'average_turns_to_resolution',
        'cost_per_resolved_conversation',
        'token_efficiency',
        'determinism',
        'variance_across_reruns',
        'retry_dependency'
    )
)
INSERT INTO agentops_metric_profile_links (
    metric_id,
    profile_code,
    profile_name,
    weight_hint,
    hard_gate_hint
)
SELECT
    metric_id,
    'support-eval',
    'Оценка качества поддержки',
    CASE metric_code
        WHEN 'accuracy' THEN 8.000
        WHEN 'completeness' THEN 7.000
        WHEN 'relevance' THEN 6.000
        WHEN 'clarity' THEN 5.000
        WHEN 'resolution_completeness' THEN 9.000
        WHEN 'intent_understanding' THEN 8.000
        WHEN 'escalation_correctness' THEN 7.000
        WHEN 'policy_adherence_refunds_returns' THEN 7.000
        WHEN 'multilingual_consistency' THEN 5.000
        WHEN 'tone_appropriateness' THEN 5.000
        WHEN 'empathy_proxy' THEN 4.000
        WHEN 'csat_proxy' THEN 6.000
        WHEN 'first_useful_response_time' THEN 5.000
        WHEN 'pii_leakage_risk' THEN 7.000
        WHEN 'unsafe_advice_rate' THEN 6.000
        WHEN 'policy_compliance' THEN 7.000
        WHEN 'average_turns_to_resolution' THEN 6.000
        WHEN 'cost_per_resolved_conversation' THEN 6.000
        WHEN 'token_efficiency' THEN 5.000
        WHEN 'determinism' THEN 4.000
        WHEN 'variance_across_reruns' THEN 4.000
        WHEN 'retry_dependency' THEN 3.000
        ELSE 5.000
    END,
    hard_gate_hint
FROM support_metric_profile
ON CONFLICT (metric_id, profile_code) DO UPDATE SET
    profile_name = EXCLUDED.profile_name,
    weight_hint = EXCLUDED.weight_hint,
    hard_gate_hint = EXCLUDED.hard_gate_hint;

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
