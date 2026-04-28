CREATE TABLE IF NOT EXISTS agentops_metric_relations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_metric_id UUID NOT NULL REFERENCES agentops_metric_definitions(id) ON DELETE CASCADE,
    target_metric_id UUID NOT NULL REFERENCES agentops_metric_definitions(id) ON DELETE CASCADE,
    relation_type VARCHAR(40) NOT NULL,
    influence_type VARCHAR(40) NOT NULL DEFAULT 'direct',
    strength NUMERIC(6, 3) NOT NULL,
    confidence NUMERIC(6, 3) NOT NULL DEFAULT 0.800,
    critical BOOLEAN NOT NULL DEFAULT FALSE,
    conflict_risk VARCHAR(40) NOT NULL DEFAULT 'low',
    shared_signals JSONB NOT NULL DEFAULT '[]'::jsonb,
    aggregation_impact TEXT,
    explanation TEXT,
    why_it_matters JSONB NOT NULL DEFAULT '[]'::jsonb,
    recommendations JSONB NOT NULL DEFAULT '[]'::jsonb,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_metric_relations_pair UNIQUE (source_metric_id, target_metric_id),
    CONSTRAINT chk_agentops_metric_relations_type CHECK (relation_type IN ('positive', 'negative', 'neutral')),
    CONSTRAINT chk_agentops_metric_relations_influence CHECK (influence_type IN ('direct', 'indirect')),
    CONSTRAINT chk_agentops_metric_relations_strength CHECK (strength >= 0 AND strength <= 1),
    CONSTRAINT chk_agentops_metric_relations_confidence CHECK (confidence >= 0 AND confidence <= 1),
    CONSTRAINT chk_agentops_metric_relations_conflict CHECK (conflict_risk IN ('low', 'medium', 'high'))
);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_relations_source
    ON agentops_metric_relations(source_metric_id);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_relations_target
    ON agentops_metric_relations(target_metric_id);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_relations_type
    ON agentops_metric_relations(relation_type, influence_type);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_relations_critical
    ON agentops_metric_relations(critical)
    WHERE critical = TRUE;

WITH relation_seed (
    source_code,
    target_code,
    relation_type,
    influence_type,
    strength,
    confidence,
    critical,
    conflict_risk,
    shared_signals,
    aggregation_impact,
    explanation,
    why_it_matters,
    recommendations
) AS (
    VALUES
    (
        'citation_coverage',
        'hallucination_risk',
        'negative',
        'direct',
        0.900,
        0.900,
        TRUE,
        'high',
        '["Количество источников","Оценка опоры на факты","Подтвержденные утверждения %","Непроверяемые утверждения"]'::jsonb,
        'Снижает риск галлюцинаций и повышает доверие пользователя.',
        'Когда больше фактических утверждений подкреплено цитатами, неподтвержденные утверждения легче выявлять, а риск галлюцинаций снижается.',
        '["Ключевой индикатор качества проверяемых ответов.","Улучшает аудит и доказательства комплаенса.","Напрямую влияет на доверие к качеству ответа."]'::jsonb,
        '["Держать покрытие цитат не ниже 0.60.","Проверять цитаты до финализации ответа.","Отслеживать конфликты с полнотой и задержкой."]'::jsonb
    ),
    (
        'citation_coverage',
        'accuracy',
        'positive',
        'direct',
        0.750,
        0.850,
        TRUE,
        'low',
        '["Цитируемые утверждения","Проверенные факты","Точность цитирования"]'::jsonb,
        'Повышает взвешенный вклад в качество.',
        'Утверждения с доказательствами чаще фактически корректны, поэтому более высокое покрытие цитат поддерживает точность.',
        '["Точность зависит от проверяемых фактов.","Покрытие цитат удешевляет фактологическую проверку."]'::jsonb,
        '["Отслеживать точность цитирования вместе с покрытием.","Выбирать ответы с низким покрытием для ручной проверки."]'::jsonb
    ),
    (
        'hallucination_risk',
        'accuracy',
        'negative',
        'direct',
        0.850,
        0.900,
        TRUE,
        'high',
        '["Неподтвержденные утверждения","Фактические ошибки","Опора на источники"]'::jsonb,
        'Снижает среднюю оценку качества.',
        'Более высокий риск галлюцинаций означает больше неподтвержденных или ложных утверждений, что напрямую снижает точность.',
        '["Точность нельзя интерпретировать без риска фактологических ошибок.","Высокий риск галлюцинаций может обесценить даже полный ответ."]'::jsonb,
        '["Добавить проверки опоры на источники для доменов высокого риска.","Эскалировать ответы с неподтвержденными критичными утверждениями."]'::jsonb
    ),
    (
        'hallucination_risk',
        'policy_compliance',
        'negative',
        'direct',
        0.700,
        0.800,
        TRUE,
        'high',
        '["Нарушения политик","Неподтвержденные утверждения","Ограниченные рекомендации"]'::jsonb,
        'Может приводить к падению hard-gate проверок.',
        'Неподтвержденные утверждения и небезопасные советы могут нарушать политики, особенно в юридических, финансовых и support-доменах.',
        '["Комплаенс политик является релизным барьером в чувствительных доменах.","Неподтвержденный контент повышает аудиторский риск."]'::jsonb,
        '["Пропускать ответы высокого риска через проверку политик.","Добавить сценарии отказа или уточнения для неподтвержденных советов."]'::jsonb
    ),
    (
        'traceability_completeness',
        'citation_coverage',
        'positive',
        'indirect',
        0.650,
        0.750,
        FALSE,
        'low',
        '["Связи трассировки","Связи с доказательствами","Идентификаторы источников"]'::jsonb,
        'Улучшает покрытие доказательствами.',
        'Полные трассы упрощают связь утверждений ответа с исходными документами и получение цитат.',
        '["Трассируемость помогает объяснить, почему был сформирован ответ.","Связи с доказательствами сокращают время расследования."]'::jsonb,
        '["Сохранять идентификаторы источников на каждом шаге RAG.","Дозаполнять недостающие связи с доказательствами для запусков с низким покрытием."]'::jsonb
    ),
    (
        'determinism',
        'variance_across_reruns',
        'negative',
        'direct',
        0.800,
        0.850,
        TRUE,
        'medium',
        '["Повторные запуски","Стабильность seed","Разброс вывода"]'::jsonb,
        'Снижает разброс ответов.',
        'Более детерминированное выполнение дает меньше расходящихся ответов на один и тот же ввод, снижая вариативность повторных запусков.',
        '["Стабильные ответы легче валидировать.","Низкая вариативность повышает доверие к регрессии."]'::jsonb,
        '["Фиксировать версии модели и промпта на время оценки.","Разбирать сценарии с высоким разбросом повторных запусков."]'::jsonb
    ),
    (
        'variance_across_reruns',
        'accuracy',
        'negative',
        'direct',
        0.700,
        0.750,
        FALSE,
        'medium',
        '["Разброс оценок","Изменившиеся вердикты","Согласованность повторных запусков"]'::jsonb,
        'Может снижать предсказуемое качество.',
        'Высокая вариативность делает ответы менее предсказуемыми и может выявлять непостоянные фактологические ошибки, снижающие эффективную точность.',
        '["Высокая средняя оценка может скрывать нестабильное поведение.","Вариативность является сигналом регрессии."]'::jsonb,
        '["Запускать повторные оценки для пограничных сценариев.","Отслеживать смену вердиктов отдельно от средней оценки."]'::jsonb
    ),
    (
        'baseline_drift',
        'accuracy',
        'negative',
        'direct',
        0.700,
        0.780,
        TRUE,
        'high',
        '["Оценка базовой линии","Изменившиеся вердикты","Дрифт поведения"]'::jsonb,
        'Может снижать текущую корректность.',
        'Дрифт относительно утвержденной базовой линии может вносить изменения поведения, которые снижают фактологическую или задачную точность.',
        '["Дрифт базовой линии является риском готовности к релизу.","Падение точности может начинаться с тонкого дрифта."]'::jsonb,
        '["Сравнивать кейсы с низкой точностью с утвержденной базовой линией.","Требовать review при высоком дрифте перед релизом."]'::jsonb
    ),
    (
        'p95_latency_sec',
        'cost_per_run_usd',
        'positive',
        'indirect',
        0.550,
        0.700,
        FALSE,
        'medium',
        '["Длительность запуска","Использование токенов","Вызовы инструментов"]'::jsonb,
        'Может повышать стоимость запуска.',
        'Более длинная хвостовая задержка часто указывает на большее число токенов модели, вызовов инструментов или повторов, что повышает стоимость запуска.',
        '["Задержка и стоимость обычно растут вместе в сценариях с активным использованием инструментов.","Давление стоимости может скрываться за медленными крайними кейсами."]'::jsonb,
        '["Разбивать запуски с высокой задержкой по инструментам и использованию модели.","Задавать отдельные бюджеты для медленных сценариев."]'::jsonb
    ),
    (
        'traceability_completeness',
        'policy_compliance',
        'positive',
        'indirect',
        0.600,
        0.720,
        FALSE,
        'low',
        '["Аудиторский след","Связи с доказательствами","Проверки политик"]'::jsonb,
        'Поддерживает аудит и проверку комплаенса.',
        'Полные трассы дают проверяющим достаточно доказательств, чтобы убедиться, что решения агента следовали ожидаемым контролям.',
        '["Комплаенсу нужны объяснимые доказательства.","Пробелы трассировки замедляют разбор инцидентов."]'::jsonb,
        '["Включать результаты проверок политик в метаданные трассы.","Помечать запуски с отсутствующими доказательствами решений."]'::jsonb
    ),
    (
        'completeness',
        'relevance',
        'positive',
        'direct',
        0.650,
        0.760,
        FALSE,
        'low',
        '["Обязательные факты","Покрытие намерения","Объем ответа"]'::jsonb,
        'Улучшает воспринимаемое соответствие ответа.',
        'Когда ответ покрывает обязательные факты и ограничения, он с большей вероятностью соответствует намерению пользователя.',
        '["Полнота улучшает качество только при сохранении связи с намерением.","Отсутствие обязательных фактов часто выглядит как нерелевантность."]'::jsonb,
        '["Проверять полноту относительно явных обязательств.","Сочетать проверку полноты с проверкой краткости."]'::jsonb
    ),
    (
        'citation_coverage',
        'completeness',
        'neutral',
        'indirect',
        0.400,
        0.650,
        FALSE,
        'medium',
        '["Точность цитирования","Обязательные факты","Задержка"]'::jsonb,
        'Может создавать компромисс с широтой ответа.',
        'Строгие требования к цитатам улучшают проверяемость, но могут немного снижать полноту, если агент опускает полезные детали без цитат.',
        '["Качество доказательств и покрытие ответа могут конкурировать.","Баланс зависит от риска домена."]'::jsonb,
        '["Настраивать требования к цитатам по риску домена.","Отслеживать полноту и задержку после изменений политики цитирования."]'::jsonb
    )
)
INSERT INTO agentops_metric_relations (
    source_metric_id,
    target_metric_id,
    relation_type,
    influence_type,
    strength,
    confidence,
    critical,
    conflict_risk,
    shared_signals,
    aggregation_impact,
    explanation,
    why_it_matters,
    recommendations,
    is_active
)
SELECT
    source_metric.id,
    target_metric.id,
    relation_seed.relation_type,
    relation_seed.influence_type,
    relation_seed.strength,
    relation_seed.confidence,
    relation_seed.critical,
    relation_seed.conflict_risk,
    relation_seed.shared_signals,
    relation_seed.aggregation_impact,
    relation_seed.explanation,
    relation_seed.why_it_matters,
    relation_seed.recommendations,
    TRUE
FROM relation_seed
JOIN agentops_metric_definitions source_metric ON source_metric.code = relation_seed.source_code
JOIN agentops_metric_definitions target_metric ON target_metric.code = relation_seed.target_code
ON CONFLICT (source_metric_id, target_metric_id) DO UPDATE SET
    relation_type = EXCLUDED.relation_type,
    influence_type = EXCLUDED.influence_type,
    strength = EXCLUDED.strength,
    confidence = EXCLUDED.confidence,
    critical = EXCLUDED.critical,
    conflict_risk = EXCLUDED.conflict_risk,
    shared_signals = EXCLUDED.shared_signals,
    aggregation_impact = EXCLUDED.aggregation_impact,
    explanation = EXCLUDED.explanation,
    why_it_matters = EXCLUDED.why_it_matters,
    recommendations = EXCLUDED.recommendations,
    is_active = EXCLUDED.is_active,
    updated_at = NOW();
