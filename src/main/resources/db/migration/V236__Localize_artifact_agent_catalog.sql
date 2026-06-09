-- Localizes user-facing seed data for artifact agents and replaces MVP placeholder skill specs.

UPDATE artifact_contracts
SET render_template = '# Описание таблицы: {tableName}',
    updated_at = CURRENT_TIMESTAMP
WHERE artifact_type = 'TABLE_DESCRIPTION_PAGE'
  AND schema_version = '1.0.0';

UPDATE artifact_agent_feature_flags
SET description = CASE key
        WHEN 'artifact-agent-mvp' THEN 'Включает точки входа артефактных агентов в разделе базы знаний.'
        WHEN 'artifact-agent-template-builder' THEN 'Включает конструктор шаблонов, навыков и проверок для артефактных агентов.'
        WHEN 'artifact-agent-evals' THEN 'Включает регрессионные проверки артефактных агентов на эталонных наборах данных.'
        ELSE description
    END,
    updated_at = CURRENT_TIMESTAMP
WHERE key IN ('artifact-agent-mvp', 'artifact-agent-template-builder', 'artifact-agent-evals');

WITH localized_skills(key, name, description, input_contract_json, output_contract_json) AS (
    VALUES
        (
            'table-structure-extractor',
            'Извлечение структуры таблицы',
            'Находит в фрагментах знаний название таблицы, колонки, ключи, связи и ограничения без добавления неподтвержденных фактов.',
            '{"fragmentTypes":["DATA_CONTRACT","API_CONTRACT","REQUIREMENT","REFERENCE"]}'::jsonb,
            '{"patchFields":["tableName","columns","keys","relations","validationRules"]}'::jsonb
        ),
        (
            'table-description-writer',
            'Описание таблицы и колонок',
            'Формирует человекочитаемое описание таблицы и бизнес-смысл колонок на основе извлеченной структуры и источников.',
            '{"requires":["tableName","columns"]}'::jsonb,
            '{"patchFields":["businessPurpose","columns.description","columns.businessMeaning"]}'::jsonb
        ),
        (
            'column-definition-normalizer',
            'Нормализация колонок',
            'Приводит названия, типы, обязательность и ограничения колонок к единому виду, сохраняя неизвестные значения как открытые вопросы.',
            '{"requires":["columns"]}'::jsonb,
            '{"patchFields":["columns"]}'::jsonb
        ),
        (
            'business-purpose-summarizer',
            'Краткое назначение таблицы',
            'Собирает короткое назначение таблицы с привязкой к источникам и без маркетинговых обобщений.',
            '{"requires":["sourceFragments"]}'::jsonb,
            '{"patchFields":["businessPurpose"]}'::jsonb
        ),
        (
            'formatting-corporate-md',
            'Корпоративное Markdown-форматирование',
            'Рендерит payload артефакта в стабильный Markdown-документ с обязательными русскими разделами.',
            '{"requires":["payload"]}'::jsonb,
            '{"patchFields":["renderedMarkdown"]}'::jsonb
        ),
        (
            'open-question-extractor',
            'Извлечение открытых вопросов',
            'Выносит неоднозначности, пропуски и неподтвержденные решения в явный список открытых вопросов.',
            '{"requires":["sourceFragments","payload"]}'::jsonb,
            '{"patchFields":["openQuestions"]}'::jsonb
        ),
        (
            'source-citation-builder',
            'Построение ссылок на источники',
            'Создает field-level citations для ключевых полей артефакта, чтобы каждое важное утверждение было проверяемым.',
            '{"requires":["payload","sourceFragments"]}'::jsonb,
            '{"patchFields":["citations"]}'::jsonb
        )
)
UPDATE artifact_skills skill
SET name = localized.name,
    description = localized.description,
    input_contract_json = localized.input_contract_json,
    output_contract_json = localized.output_contract_json,
    updated_at = CURRENT_TIMESTAMP
FROM localized_skills localized
WHERE skill.key = localized.key;

WITH skill_specs(key, instruction, examples_json, tests_json, changelog) AS (
    VALUES
        (
            'table-structure-extractor',
            $$Извлекай только явно найденную структуру таблицы: имя, колонки, ключи, связи и ограничения. Если значение не указано в источнике, оставляй его пустым или передавай как открытый вопрос. Не объединяй разные таблицы без явного признака, что это один объект.$$,
            $$[{"input":{"fragment":"Таблица payment содержит payment_id, status, created_at."},"output":{"tableName":"payment","columns":["payment_id","status","created_at"]}}]$$::jsonb,
            $$[{"name":"не добавляет вымышленные колонки","assertions":["в output присутствуют только колонки из источника","неизвестные ограничения не заполняются догадками"]}]$$::jsonb,
            'Русская рабочая спецификация извлечения структуры без заглушечных формулировок.'
        ),
        (
            'table-description-writer',
            $$Пиши описание таблицы и колонок простым техническим языком. Каждая формулировка должна опираться на source fragments или уже извлеченные поля payload. Не придумывай назначение, если источник описывает только структуру.$$,
            $$[{"input":{"tableName":"payment","columns":[{"name":"status","type":"varchar"}]},"output":{"columns":[{"name":"status","description":"Статус платежа согласно источнику."}]}}]$$::jsonb,
            $$[{"name":"описания подтверждены источником","assertions":["нет неподтвержденных бизнес-выводов","для пустых источников создается открытый вопрос"]}]$$::jsonb,
            'Русская спецификация формирования описаний таблицы и колонок.'
        ),
        (
            'column-definition-normalizer',
            $$Нормализуй каждую колонку: name, type, required, description, constraints, sourceCitationIds. Сохраняй исходное имя без переименования, если в источнике нет канонического алиаса. Спорные типы или обязательность переносить в openQuestions.$$,
            $$[{"input":{"columns":[{"name":"created_at","type":"timestamp nullable"}]},"output":{"columns":[{"name":"created_at","type":"timestamp","required":false}]}}]$$::jsonb,
            $$[{"name":"nullable не теряется","assertions":["required=false при явном nullable","нет преобразования имени без источника"]}]$$::jsonb,
            'Русская спецификация нормализации колонок.'
        ),
        (
            'business-purpose-summarizer',
            $$Сформируй одно-два предложения о назначении таблицы из наиболее релевантных фрагментов. Не используй общие фразы вроде "используется в системе", если они не раскрывают конкретную роль таблицы.$$,
            $$[{"input":{"fragments":["payment хранит состояние платежей для сверки операций"]},"output":{"businessPurpose":"Таблица хранит состояние платежей для сверки операций."}}]$$::jsonb,
            $$[{"name":"краткое назначение","assertions":["не длиннее двух предложений","содержит конкретную роль таблицы"]}]$$::jsonb,
            'Русская спецификация краткого назначения таблицы.'
        ),
        (
            'formatting-corporate-md',
            $$Собери Markdown с разделами: Назначение, Колонки, Ключи и связи, Ограничения и правила, Примеры использования, Риски, Открытые вопросы, Источники. Не скрывай пустые разделы, если они важны для ревью.$$,
            $$[{"input":{"tableName":"payment"},"output":{"renderedMarkdown":"# Описание таблицы: payment\n\n## Назначение\n\n..."}}]$$::jsonb,
            $$[{"name":"обязательные разделы","assertions":["в markdown есть все обязательные русские заголовки","таблица колонок корректна"]}]$$::jsonb,
            'Русская спецификация Markdown-рендера.'
        ),
        (
            'open-question-extractor',
            $$Собирай открытые вопросы из пропусков и неоднозначностей: неизвестная обязательность, конфликтующие типы, неподтвержденные связи, отсутствующее назначение. Вопрос должен помогать человеку быстро дозаполнить источник.$$,
            $$[{"input":{"columns":[{"name":"status","required":null}]},"output":{"openQuestions":["Уточнить обязательность колонки status."]}}]$$::jsonb,
            $$[{"name":"вопросы полезны для ревью","assertions":["каждый вопрос связан с конкретным полем","нет дублирующих вопросов"]}]$$::jsonb,
            'Русская спецификация извлечения открытых вопросов.'
        ),
        (
            'source-citation-builder',
            $$Создавай ссылки на источники для tableName, businessPurpose и columns[].description. Если для поля нет источника, не создавай фиктивную ссылку, а возвращай сигнал для валидатора покрытия цитатами.$$,
            $$[{"input":{"field":"columns[0].description","fragmentId":"frag-1"},"output":{"artifactFieldPath":"columns[0].description","analysisFragmentId":"frag-1"}}]$$::jsonb,
            $$[{"name":"нет фиктивных ссылок","assertions":["citation указывает на реальный fragment/page","missing citation остается видимой проблемой качества"]}]$$::jsonb,
            'Русская спецификация построения ссылок на источники.'
        )
)
INSERT INTO artifact_skill_versions (
    skill_id,
    version,
    instruction,
    examples_json,
    tests_json,
    changelog,
    status
)
SELECT
    skill.id,
    '1.0.0',
    spec.instruction,
    spec.examples_json,
    spec.tests_json,
    spec.changelog,
    'STABLE'
FROM skill_specs spec
JOIN artifact_skills skill ON skill.key = spec.key
ON CONFLICT (skill_id, version) DO UPDATE
SET instruction = EXCLUDED.instruction,
    examples_json = EXCLUDED.examples_json,
    tests_json = EXCLUDED.tests_json,
    changelog = EXCLUDED.changelog,
    status = EXCLUDED.status,
    updated_at = CURRENT_TIMESTAMP;

WITH localized_validators(key, name, description, rule_config_json, input_contract_json) AS (
    VALUES
        (
            'required-fields-validator',
            'Проверка обязательных полей',
            'Проверяет, что payload артефакта содержит обязательные поля контракта.',
            '{"required":["tableName","businessPurpose","columns","openQuestions","sourceCitationIds"]}'::jsonb,
            '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb
        ),
        (
            'citation-coverage-validator',
            'Проверка покрытия ссылками',
            'Проверяет field-level ссылки на источники для важных полей артефакта.',
            '{"requiredFieldPaths":["tableName","businessPurpose","columns[].description"]}'::jsonb,
            '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb
        ),
        (
            'no-unsupported-facts-validator',
            'Проверка фактов без источника',
            'Находит уверенные утверждения, для которых нет подтверждения в источниках.',
            '{}'::jsonb,
            '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb
        ),
        (
            'columns-completeness-validator',
            'Проверка полноты колонок',
            'Проверяет, что найденные колонки имеют названия и описания.',
            '{}'::jsonb,
            '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb
        ),
        (
            'open-questions-validator',
            'Проверка открытых вопросов',
            'Проверяет, что неоднозначности и пропуски отражены в openQuestions.',
            '{}'::jsonb,
            '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb
        ),
        (
            'format-contract-validator',
            'Проверка структуры Markdown',
            'Проверяет, что Markdown содержит обязательные разделы итогового документа.',
            '{"requiredSections":["Назначение","Колонки","Ключи и связи","Ограничения и правила","Примеры использования","Риски","Открытые вопросы","Источники"]}'::jsonb,
            '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb
        ),
        (
            'duplicate-section-validator',
            'Проверка дублей',
            'Находит повторяющиеся разделы, колонки и дублирующие описания.',
            '{}'::jsonb,
            '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb
        ),
        (
            'conflict-with-source-validator',
            'Проверка конфликтов с источником',
            'Находит противоречия между фактами артефакта и исходными фрагментами.',
            '{}'::jsonb,
            '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb
        ),
        (
            'manual-edit-conflict-validator',
            'Проверка конфликтов ручных правок',
            'Находит конфликт между повторной генерацией и ручными изменениями артефакта.',
            '{}'::jsonb,
            '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb
        ),
        (
            'publish-policy-validator',
            'Проверка политики публикации',
            'Проверяет approval и политику доступа перед публикацией.',
            '{}'::jsonb,
            '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb
        )
)
UPDATE artifact_validators validator
SET name = localized.name,
    description = localized.description,
    rule_config_json = localized.rule_config_json,
    input_contract_json = localized.input_contract_json,
    updated_at = CURRENT_TIMESTAMP
FROM localized_validators localized
WHERE validator.key = localized.key;

UPDATE agent_templates
SET name = 'Страница описания таблицы',
    description = 'Создает Markdown-страницу с описанием таблицы или структуры данных на основе источников базы знаний и ссылок на них.',
    updated_at = CURRENT_TIMESTAMP
WHERE key = 'table-description-page';

COMMENT ON TABLE agent_templates IS 'Пользовательские шаблоны артефактных агентов, объединяющие источники, навыки, проверки и контракты артефактов.';
COMMENT ON TABLE artifact_runs IS 'Конкретные запуски шаблонов артефактных агентов.';
COMMENT ON TABLE artifacts IS 'Сгенерированные черновики артефактов и опубликованные записи.';
