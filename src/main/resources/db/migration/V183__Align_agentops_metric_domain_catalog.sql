WITH canonical_domains(id, code, name, description, parent_code, sort_order, status, domain_type) AS (
    VALUES
        ('92000000-0000-0000-0000-000000000101'::uuid, 'universal', 'Универсальный', 'Базовый домен для общих политик качества агентов.', NULL, 10, 'active', 'business'),
        ('92000000-0000-0000-0000-000000000110'::uuid, 'qa', 'QA', 'Общие QA-агенты и сценарии инженерии качества.', NULL, 20, 'active', 'technical'),
        ('92000000-0000-0000-0000-000000000102'::uuid, 'tms-qa', 'TMS / QA', 'Агенты управления тестированием и обеспечения качества.', NULL, 22, 'active', 'technical'),
        ('92000000-0000-0000-0000-000000000108'::uuid, 'customer-support', 'Клиентская поддержка', 'Агенты поддержки клиентов, качество диалога, возвраты, доставка и эскалации.', NULL, 25, 'active', 'business'),
        ('92000000-0000-0000-0000-000000000111'::uuid, 'commerce', 'Коммерция', 'Коммерческие сценарии, заказы, продажи и пользовательский путь покупки.', NULL, 27, 'active', 'business'),
        ('92000000-0000-0000-0000-000000000112'::uuid, 'developer', 'Разработка', 'Инструменты разработки, кодовые агенты и инженерные workflow.', NULL, 28, 'active', 'technical'),
        ('92000000-0000-0000-0000-000000000113'::uuid, 'hr', 'HR', 'HR-сценарии, внутренние обращения и процессы персонала.', NULL, 29, 'active', 'business'),
        ('92000000-0000-0000-0000-000000000103'::uuid, 'security', 'Безопасность', 'Агенты безопасности, RBAC, инцидентов и соответствия требованиям.', NULL, 30, 'active', 'business'),
        ('92000000-0000-0000-0000-000000000109'::uuid, 'finance', 'Финансы', 'Финансовый анализ, биллинг, стоимость, риски и revenue-impact сценарии.', NULL, 35, 'active', 'business'),
        ('92000000-0000-0000-0000-000000000104'::uuid, 'rag', 'RAG', 'Генерация с дополнением извлеченными знаниями, привязка к источникам и качество базы знаний.', NULL, 40, 'active', 'technical'),
        ('92000000-0000-0000-0000-000000000114'::uuid, 'operations', 'Операции', 'Операционные процессы, SLA, производительность и управление нагрузкой.', NULL, 45, 'active', 'internal'),
        ('92000000-0000-0000-0000-000000000105'::uuid, 'workflow', 'Рабочие процессы', 'Автоматизация и оркестрация сценариев с участием человека.', NULL, 50, 'active', 'technical'),
        ('92000000-0000-0000-0000-000000000106'::uuid, 'compliance', 'Соответствие', 'Профили регуляторного контроля и соблюдения политик.', NULL, 60, 'active', 'business'),
        ('92000000-0000-0000-0000-000000000115'::uuid, 'agentops', 'AgentOps', 'Внутренние сценарии управления качеством, наблюдаемостью и эксплуатацией AI-агентов.', NULL, 65, 'active', 'internal'),
        ('92000000-0000-0000-0000-000000000107'::uuid, 'portfolio', 'Портфель', 'Профили исполнительного управления и оценки ценности.', NULL, 70, 'active', 'business')
)
INSERT INTO agentops_evaluation_domains (id, code, name, description, parent_code, sort_order, status, domain_type)
SELECT id, code, name, description, parent_code, sort_order, status, domain_type
FROM canonical_domains
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    parent_code = EXCLUDED.parent_code,
    sort_order = EXCLUDED.sort_order,
    status = EXCLUDED.status,
    domain_type = EXCLUDED.domain_type,
    updated_at = NOW();

WITH aliases(old_code, new_code) AS (
    VALUES
        ('support', 'customer-support'),
        ('tms', 'tms-qa'),
        ('legal', 'compliance'),
        ('quality', 'qa')
)
UPDATE agentops_evaluation_models models
SET domain_code = aliases.new_code,
    last_changed_by = COALESCE(models.last_changed_by, models.created_by, 'system'),
    updated_at = NOW()
FROM aliases
WHERE LOWER(TRIM(models.domain_code)) = aliases.old_code;

WITH aliases(old_code, new_code) AS (
    VALUES
        ('support', 'customer-support'),
        ('tms', 'tms-qa'),
        ('legal', 'compliance'),
        ('quality', 'qa')
),
normalized AS (
    SELECT
        metrics.id,
        jsonb_agg(mapped.domain_code ORDER BY mapped.first_position) AS domains
    FROM agentops_metric_definitions metrics
    CROSS JOIN LATERAL (
        SELECT domain_code, MIN(position) AS first_position
        FROM (
            SELECT
                COALESCE(aliases.new_code, LOWER(TRIM(domain_value.value))) AS domain_code,
                domain_value.ordinality AS position
            FROM jsonb_array_elements_text(COALESCE(metrics.domains, '[]'::jsonb)) WITH ORDINALITY AS domain_value(value, ordinality)
            LEFT JOIN aliases ON aliases.old_code = LOWER(TRIM(domain_value.value))
            WHERE TRIM(domain_value.value) <> ''
        ) mapped_values
        GROUP BY domain_code
    ) mapped
    GROUP BY metrics.id
)
UPDATE agentops_metric_definitions metrics
SET domains = COALESCE(normalized.domains, '[]'::jsonb),
    updated_at = NOW()
FROM normalized
WHERE metrics.id = normalized.id
  AND metrics.domains IS DISTINCT FROM COALESCE(normalized.domains, '[]'::jsonb);

WITH aliases(old_code, new_code) AS (
    VALUES
        ('support', 'customer-support'),
        ('tms', 'tms-qa'),
        ('legal', 'compliance'),
        ('quality', 'qa')
),
normalized_links AS (
    SELECT
        links.id,
        COALESCE(aliases.new_code, LOWER(TRIM(links.domain_code))) AS domain_code,
        ROW_NUMBER() OVER (
            PARTITION BY links.metric_id, COALESCE(aliases.new_code, LOWER(TRIM(links.domain_code)))
            ORDER BY CASE WHEN LOWER(TRIM(links.domain_code)) = COALESCE(aliases.new_code, LOWER(TRIM(links.domain_code))) THEN 0 ELSE 1 END,
                     links.created_at DESC NULLS LAST,
                     links.id
        ) AS duplicate_rank
    FROM agentops_metric_domain_links links
    LEFT JOIN aliases ON aliases.old_code = LOWER(TRIM(links.domain_code))
)
DELETE FROM agentops_metric_domain_links links
USING normalized_links
WHERE links.id = normalized_links.id
  AND normalized_links.duplicate_rank > 1;

WITH aliases(old_code, new_code) AS (
    VALUES
        ('support', 'customer-support'),
        ('tms', 'tms-qa'),
        ('legal', 'compliance'),
        ('quality', 'qa')
),
normalized_links AS (
    SELECT
        links.id,
        COALESCE(aliases.new_code, LOWER(TRIM(links.domain_code))) AS domain_code
    FROM agentops_metric_domain_links links
    LEFT JOIN aliases ON aliases.old_code = LOWER(TRIM(links.domain_code))
)
UPDATE agentops_metric_domain_links links
SET domain_code = normalized_links.domain_code
FROM normalized_links
WHERE links.id = normalized_links.id
  AND links.domain_code IS DISTINCT FROM normalized_links.domain_code;

UPDATE agentops_metric_domain_links links
SET domain_name = domains.name
FROM agentops_evaluation_domains domains
WHERE links.domain_code = domains.code
  AND links.domain_name IS DISTINCT FROM domains.name;
