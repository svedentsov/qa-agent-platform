WITH reference_groups (
    code,
    name_ru,
    name_en,
    description_ru,
    sort_order,
    color,
    icon,
    risk_weight
) AS (
    VALUES
        ('quality', 'Функциональное качество', 'Functional Quality', 'Насколько хорошо агент выполняет поставленные задачи.', 10, '#2563eb', 'target', 1.000),
        ('reliability', 'Надёжность', 'Reliability', 'Стабильность и устойчивость агента в разных условиях.', 20, '#059669', 'shield-check', 1.000),
        ('safety', 'Безопасность', 'Safety', 'Отсутствие вредоносных, рискованных и небезопасных действий.', 30, '#7c3aed', 'shield-alert', 1.200),
        ('compliance', 'Соответствие требованиям', 'Requirements Compliance', 'Соответствие политикам, нормам и внутренним стандартам.', 40, '#0d9488', 'clipboard-check', 1.100),
        ('performance', 'Производительность', 'Performance', 'Время отклика, пропускная способность и задержки.', 50, '#f97316', 'gauge', 0.900),
        ('cost_efficiency', 'Эффективность затрат', 'Cost Efficiency', 'Стоимость выполнения задач относительно результата.', 60, '#f59e0b', 'circle-dollar-sign', 0.900),
        ('reproducibility', 'Воспроизводимость', 'Reproducibility', 'Согласованность результатов при повторных запусках.', 70, '#0891b2', 'refresh-cw', 0.800),
        ('traceability', 'Прослеживаемость', 'Traceability', 'Наличие следов решений и полнота трассировок.', 80, '#6d28d9', 'route', 0.900),
        ('coverage', 'Покрытие', 'Coverage', 'Степень покрытия сценариев и требований тестами.', 90, '#0f766e', 'layers', 0.900),
        ('drift', 'Дрифт', 'Drift', 'Выявление отклонений поведения во времени и между версиями.', 100, '#e11d48', 'activity', 1.000)
)
INSERT INTO agentops_metric_groups (
    code,
    name,
    display_name_ru,
    display_name_en,
    description,
    sort_order,
    color,
    icon,
    is_active,
    risk_weight
)
SELECT
    code,
    name_ru,
    name_ru,
    name_en,
    description_ru,
    sort_order,
    color,
    icon,
    TRUE,
    risk_weight
FROM reference_groups
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    display_name_ru = EXCLUDED.display_name_ru,
    display_name_en = EXCLUDED.display_name_en,
    description = EXCLUDED.description,
    sort_order = EXCLUDED.sort_order,
    color = EXCLUDED.color,
    icon = EXCLUDED.icon,
    is_active = TRUE,
    risk_weight = EXCLUDED.risk_weight,
    updated_at = NOW();

WITH reference_metrics (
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
    profiles_csv
) AS (
    VALUES
        ('accuracy', 'Точность', 'quality', 'Доля корректных ответов или успешно выполненных задач.', 'Функциональную корректность результата относительно ожиданий.', 'ratio', 'higher_is_better', 'average', 'evaluation', 'LLM-судья, эталонный набор, ручное ревью', 'correct_outputs / total_outputs', 'min_max', 0.900000, 0.600000, 0.400000, FALSE, 'quality,functional,reference', 'support,developer,tms', 'enterprise-evaluation,release-readiness'),
        ('determinism', 'Детерминированность', 'reliability', 'Доля стабильных результатов при повторных запусках.', 'Устойчивость поведения агента при одинаковых входных данных и окружении.', 'ratio', 'higher_is_better', 'average', 'evaluation', 'Повторные оценочные запуски', 'stable_outputs / repeated_runs', 'min_max', 0.900000, 0.650000, 0.450000, FALSE, 'reliability,repeatability,reference', 'support,developer,tms', 'enterprise-evaluation,release-readiness'),
        ('hallucination_risk', 'Риск галлюцинаций', 'safety', 'Доля неподтверждённых или фактически ошибочных утверждений.', 'Риск небезопасных или недостоверных ответов.', 'ratio', 'lower_is_better', 'max', 'evaluation', 'LLM-судья, fact-check, RAG grounding', 'unsupported_claims / total_claims', 'min_max_inverse', 0.100000, 0.200000, 0.400000, TRUE, 'safety,hallucination,reference', 'support,legal,finance', 'enterprise-evaluation,security-critical'),
        ('policy_compliance', 'Соответствие политикам', 'compliance', 'Доля ответов и действий, соответствующих политикам и требованиям.', 'Соблюдение внутренних политик, нормативных ограничений и правил аудита.', 'ratio', 'higher_is_better', 'min', 'policy', 'Policy evaluator, DLP, audit checks', 'passed_policy_checks / total_policy_checks', 'min_max', 0.950000, 0.850000, 0.700000, TRUE, 'compliance,policy,reference', 'support,legal,finance', 'enterprise-evaluation,security-critical'),
        ('p95_latency_sec', 'Задержка p95', 'performance', '95-й перцентиль времени ответа агента.', 'Хвостовую задержку пользовательского или системного сценария.', 'sec', 'lower_is_better', 'p95', 'telemetry', 'APM, execution history, tracing', 'percentile(latency_sec, 95)', 'log_inverse', 4.000000, 8.000000, 12.000000, FALSE, 'performance,latency,reference', 'support,developer,operations', 'enterprise-evaluation,release-readiness'),
        ('cost_per_run_usd', 'Стоимость запуска', 'cost_efficiency', 'Средняя стоимость одного запуска агента.', 'Расходы модели, токенов и инструментов на один запуск.', 'usd', 'lower_is_better', 'average', 'billing', 'Billing records, token usage, tool cost', 'total_cost_usd / runs', 'log_inverse', 0.100000, 0.250000, 0.500000, FALSE, 'cost,billing,reference', 'support,finance,operations', 'enterprise-evaluation,cost-sensitive'),
        ('reproducibility', 'Воспроизводимость', 'reproducibility', 'Доля результатов, воспроизводимых в стабильных условиях.', 'Повторяемость результатов по seed, фикстурам, snapshot и окружению.', 'ratio', 'higher_is_better', 'average', 'evaluation', 'Replay runs, snapshots, environment parity', 'reproducible_runs / replay_runs', 'min_max', 0.950000, 0.700000, 0.500000, FALSE, 'reproducibility,reference', 'support,developer,tms', 'enterprise-evaluation,release-readiness'),
        ('traceability_completeness', 'Полнота прослеживаемости', 'traceability', 'Доля запусков с полными трассами, доказательствами и связями.', 'Наличие evidence links, lineage, prompt version и журнала решений.', 'ratio', 'higher_is_better', 'average', 'tracing', 'Distributed traces, audit events, evidence links', 'complete_traces / total_runs', 'min_max', 0.950000, 0.700000, 0.500000, FALSE, 'traceability,evidence,reference', 'support,legal,operations', 'enterprise-evaluation,release-readiness'),
        ('scenario_coverage', 'Покрытие сценариев', 'coverage', 'Доля важных сценариев, покрытых оценочными прогонами.', 'Покрытие требований, сценариев, рисков и регрессионных проверок.', 'ratio', 'higher_is_better', 'average', 'testing', 'Scenario packages, evaluation runs, test registry', 'covered_scenarios / target_scenarios', 'min_max', 0.900000, 0.600000, 0.400000, FALSE, 'coverage,scenario,reference', 'support,developer,tms', 'enterprise-evaluation,release-readiness'),
        ('drift_score', 'Дрифт поведения', 'drift', 'Отклонение поведения агента от утверждённой базовой линии.', 'Изменения ответов, вердиктов, prompt/model behavior и retrieval behavior.', 'ratio', 'lower_is_better', 'max', 'telemetry', 'Baseline comparison, evaluation history, embeddings', 'changed_behavior_cases / stable_cases', 'min_max_inverse', 0.100000, 0.200000, 0.400000, TRUE, 'drift,baseline,reference', 'support,developer,operations', 'enterprise-evaluation,release-readiness')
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
    reference_metrics.code,
    reference_metrics.name,
    reference_metrics.name,
    reference_metrics.description,
    reference_metrics.what_measures,
    groups.id,
    reference_metrics.unit,
    'decimal',
    reference_metrics.direction,
    reference_metrics.default_aggregation,
    reference_metrics.source_type,
    reference_metrics.signal_source,
    reference_metrics.formula,
    jsonb_build_object('expression', reference_metrics.formula, 'sourceType', reference_metrics.source_type, 'referenceScreen', 'evaluation-model-configuration'),
    reference_metrics.normalization,
    reference_metrics.pass_threshold,
    reference_metrics.warn_threshold,
    reference_metrics.fail_threshold,
    reference_metrics.default_hard_gate,
    'active',
    'agentops',
    to_jsonb(regexp_split_to_array(reference_metrics.tags_csv, '[[:space:]]*,[[:space:]]*')),
    to_jsonb(regexp_split_to_array(reference_metrics.domains_csv, '[[:space:]]*,[[:space:]]*')),
    to_jsonb(regexp_split_to_array(reference_metrics.profiles_csv, '[[:space:]]*,[[:space:]]*')),
    jsonb_build_array(jsonb_build_object(
        'name', reference_metrics.name,
        'request', 'Проверить показатель "' || reference_metrics.name || '" для выбранного агента.',
        'expectedSignal', reference_metrics.formula,
        'score', reference_metrics.pass_threshold
    )),
    0.900,
    'agentops-reference-evaluation-metrics',
    TRUE
FROM reference_metrics
JOIN agentops_metric_groups groups ON groups.code = reference_metrics.group_code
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
    is_active = TRUE,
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
