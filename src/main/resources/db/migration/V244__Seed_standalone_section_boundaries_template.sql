-- Moves the "Границы секций" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'SECTION_BOUNDARIES_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "sections", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "sections": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["title", "level", "order", "startMarker"],
            "properties": {
              "title": { "type": "string" },
              "level": { "type": "integer", "minimum": 1, "maximum": 6 },
              "order": { "type": "integer", "minimum": 1 },
              "startMarker": { "type": "string" },
              "endMarker": { "type": "string" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "contentPreview": { "type": "string" },
              "boundaryConfidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Границы секций: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payments API",
        "summary": "Границы секций восстановлены по заголовкам страницы.",
        "sections": [
          {
            "title": "Auth",
            "level": 2,
            "order": 1,
            "startMarker": "## Auth",
            "endMarker": "## Capture",
            "sourcePath": "Payments API",
            "sourceSnippet": "## Auth",
            "contentPreview": "API key rules stay together.",
            "boundaryConfidence": 0.86,
            "sourceCitationIds": []
          }
        ],
        "openQuestions": [],
        "sourceCitationIds": []
      }
    ]
    $json$::jsonb,
    'STABLE'
)
ON CONFLICT (artifact_type, schema_version) DO UPDATE
SET json_schema_json = EXCLUDED.json_schema_json,
    render_template = EXCLUDED.render_template,
    examples_json = EXCLUDED.examples_json,
    status = EXCLUDED.status,
    updated_at = CURRENT_TIMESTAMP;

INSERT INTO artifact_skills (
    key,
    name,
    description,
    skill_type,
    input_contract_json,
    output_contract_json,
    status,
    scope_type
)
VALUES
    (
        'section-boundary-detector',
        'Границы секций',
        'Находит устойчивые границы смысловых секций и сохраняет атомарные блоки правил, payload и шагов процесса.',
        'EXTRACTION',
        '{"sourceTypes":["PAGE","FILE"],"extracts":["headingTree","semanticSections","startMarker","endMarker","sourcePath","sourceSnippet"]}'::jsonb,
        '{"patchFields":["sections","openQuestions"]}'::jsonb,
        'STABLE',
        'GLOBAL'
    ),
    (
        'section-boundary-normalizer',
        'Нормализация границ секций',
        'Нормализует порядок, уровни, startMarker/endMarker и confidence для найденных секций.',
        'FORMATION',
        '{"requires":["sections.title","sections.startMarker"]}'::jsonb,
        '{"patchFields":["sections.order","sections.level","sections.endMarker","sections.boundaryConfidence"]}'::jsonb,
        'STABLE',
        'GLOBAL'
    ),
    (
        'section-boundary-markdown-writer',
        'Markdown-границы секций',
        'Формирует итоговую markdown-страницу с таблицей границ секций, открытыми вопросами и источниками.',
        'FORMATTING',
        '{"requires":["documentTitle","sections"]}'::jsonb,
        '{"emits":["markdown"]}'::jsonb,
        'STABLE',
        'GLOBAL'
    )
ON CONFLICT DO NOTHING;

WITH seed(key, name, description, skill_type, input_contract_json, output_contract_json, status) AS (
    VALUES
        ('section-boundary-detector', 'Границы секций', 'Находит устойчивые границы смысловых секций и сохраняет атомарные блоки правил, payload и шагов процесса.', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["headingTree","semanticSections","startMarker","endMarker","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["sections","openQuestions"]}'::jsonb, 'STABLE'),
        ('section-boundary-normalizer', 'Нормализация границ секций', 'Нормализует порядок, уровни, startMarker/endMarker и confidence для найденных секций.', 'FORMATION', '{"requires":["sections.title","sections.startMarker"]}'::jsonb, '{"patchFields":["sections.order","sections.level","sections.endMarker","sections.boundaryConfidence"]}'::jsonb, 'STABLE'),
        ('section-boundary-markdown-writer', 'Markdown-границы секций', 'Формирует итоговую markdown-страницу с таблицей границ секций, открытыми вопросами и источниками.', 'FORMATTING', '{"requires":["documentTitle","sections"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
)
UPDATE artifact_skills skill
SET name = seed.name,
    description = seed.description,
    skill_type = seed.skill_type,
    input_contract_json = seed.input_contract_json,
    output_contract_json = seed.output_contract_json,
    status = seed.status,
    updated_at = CURRENT_TIMESTAMP
FROM seed
WHERE skill.key = seed.key
  AND skill.scope_type = 'GLOBAL';

WITH seed(key, version, instruction, examples_json, tests_json, changelog, status) AS (
    VALUES
        (
            'document-structure-analyst',
            '1.2.0',
            $$Разбери исходную страницу как структурный источник для артефакта "Границы секций". Сохраняй markdown-иерархию, порядок заголовков, sourcePath и короткий sourceSnippet. Не запускай декомпозицию требований: задача только выделить устойчивые секции документа для downstream skills.$$,
            $$[{"input":{"title":"Payments API","content":"# Payments API\n## Auth\n## Capture"},"output":{"sections":[{"title":"Payments API","level":1,"startMarker":"# Payments API"},{"title":"Auth","level":2,"startMarker":"## Auth"},{"title":"Capture","level":2,"startMarker":"## Capture"}]}}]$$::jsonb,
            $$[{"name":"сохраняет структуру заголовков","assertions":["sections идут в порядке источника","level соответствует количеству #","sourceSnippet содержит исходную строку заголовка"]}]$$::jsonb,
            'Standalone document structure skill version for section-boundaries artifact generation.',
            'STABLE'
        ),
        (
            'section-boundary-detector',
            '1.0.0',
            $$Определи устойчивые смысловые границы секций. Не разрезай правила, JSON/XML payload, markdown-таблицы, примеры и шаги процесса посередине. Для каждой секции верни title, level, order, startMarker, endMarker, sourcePath, sourceSnippet, contentPreview и boundaryConfidence. Если граница спорная, добавь вопрос в openQuestions.$$,
            $$[{"input":{"content":"## Auth\nAPI key rules stay together.\n## Capture\nPayload example stays in Capture."},"output":{"sections":[{"title":"Auth","level":2,"startMarker":"## Auth","endMarker":"## Capture"},{"title":"Capture","level":2,"startMarker":"## Capture","endMarker":"EOF"}]}}]$$::jsonb,
            $$[{"name":"не режет payload посередине","assertions":["payload example остается в секции, где он начался","endMarker указывает на следующую секцию или EOF"]}]$$::jsonb,
            'Initial standalone section boundary detector skill.',
            'STABLE'
        ),
        (
            'section-boundary-normalizer',
            '1.0.0',
            $$Нормализуй sections: order должен идти по источнику с 1, level должен быть 1..6, startMarker должен быть непустым и уникальным, endMarker должен ссылаться на следующий startMarker или EOF. Не добавляй секции без источника.$$,
            $$[{"input":{"sections":[{"title":"Auth","level":2,"startMarker":"## Auth"},{"title":"Capture","level":2,"startMarker":"## Capture"}]},"output":{"sections":[{"title":"Auth","order":1,"endMarker":"## Capture"},{"title":"Capture","order":2,"endMarker":"EOF"}]}}]$$::jsonb,
            $$[{"name":"нормализует порядок","assertions":["order монотонный","startMarker уникальны","endMarker заполнен"]}]$$::jsonb,
            'Initial standalone section boundary normalizer skill.',
            'STABLE'
        ),
        (
            'section-boundary-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу границ секций. Используй заголовок "# Границы секций: {documentTitle}", раздел "## Сводка", раздел "## Секции" с таблицей order/level/title/startMarker/endMarker/sourcePath, затем "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payments API","sections":[{"title":"Auth","level":2,"order":1,"startMarker":"## Auth","endMarker":"## Capture"}]},"output":"# Границы секций: Payments API\n\n## Секции\n\n| # | Уровень | Секция | Начало | Конец | Источник |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Секции","каждая секция выведена в таблице","открытые вопросы не теряются"]}]$$::jsonb,
            'Initial standalone section boundary markdown writer skill.',
            'STABLE'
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
    seed.version,
    seed.instruction,
    seed.examples_json,
    seed.tests_json,
    seed.changelog,
    seed.status
FROM seed
JOIN artifact_skills skill ON skill.key = seed.key
WHERE skill.scope_type = 'GLOBAL'
ON CONFLICT (skill_id, version) DO UPDATE
SET instruction = EXCLUDED.instruction,
    examples_json = EXCLUDED.examples_json,
    tests_json = EXCLUDED.tests_json,
    changelog = EXCLUDED.changelog,
    status = EXCLUDED.status,
    updated_at = CURRENT_TIMESTAMP;

INSERT INTO artifact_validators (
    key,
    name,
    description,
    validator_type,
    severity,
    blocking,
    rule_config_json,
    input_contract_json,
    status,
    scope_type
)
VALUES
    ('section-boundaries-required-fields-validator', 'Обязательные поля границ секций', 'Проверяет documentTitle, sections[].title и sections[].startMarker.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","sections","sections[].title","sections[].startMarker"]}'::jsonb, '{"artifactType":"SECTION_BOUNDARIES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
    ('section-boundary-order-validator', 'Порядок границ секций', 'Проверяет монотонный order, уровни 1..6 и уникальные startMarker.', 'CONSISTENCY', 'HIGH', TRUE, '{"order":"monotonic","levelRange":[1,6],"uniqueStartMarkers":true}'::jsonb, '{"artifactType":"SECTION_BOUNDARIES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
    ('section-boundary-source-coverage-validator', 'Покрытие структуры источника секциями', 'Проверяет, что markdown-заголовки исходной страницы перенесены в sections.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["markdownHeadings"],"requiredPayloadPath":"sections"}'::jsonb, '{"artifactType":"SECTION_BOUNDARIES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
    ('section-boundary-citation-coverage-validator', 'Покрытие источниками границ секций', 'Проверяет field-level citations для documentTitle, sections[].title и sections[].startMarker.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","sections[].title","sections[].startMarker"]}'::jsonb, '{"artifactType":"SECTION_BOUNDARIES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
    ('section-boundary-format-contract-validator', 'Markdown-контракт границ секций', 'Проверяет итоговый markdown: заголовок, разделы и таблицу секций.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Секции","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"SECTION_BOUNDARIES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
ON CONFLICT DO NOTHING;

WITH seed(key, name, description, validator_type, severity, blocking, rule_config_json, input_contract_json, status) AS (
    VALUES
        ('section-boundaries-required-fields-validator', 'Обязательные поля границ секций', 'Проверяет documentTitle, sections[].title и sections[].startMarker.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","sections","sections[].title","sections[].startMarker"]}'::jsonb, '{"artifactType":"SECTION_BOUNDARIES_PAGE"}'::jsonb, 'STABLE'),
        ('section-boundary-order-validator', 'Порядок границ секций', 'Проверяет монотонный order, уровни 1..6 и уникальные startMarker.', 'CONSISTENCY', 'HIGH', TRUE, '{"order":"monotonic","levelRange":[1,6],"uniqueStartMarkers":true}'::jsonb, '{"artifactType":"SECTION_BOUNDARIES_PAGE"}'::jsonb, 'STABLE'),
        ('section-boundary-source-coverage-validator', 'Покрытие структуры источника секциями', 'Проверяет, что markdown-заголовки исходной страницы перенесены в sections.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["markdownHeadings"],"requiredPayloadPath":"sections"}'::jsonb, '{"artifactType":"SECTION_BOUNDARIES_PAGE"}'::jsonb, 'STABLE'),
        ('section-boundary-citation-coverage-validator', 'Покрытие источниками границ секций', 'Проверяет field-level citations для documentTitle, sections[].title и sections[].startMarker.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","sections[].title","sections[].startMarker"]}'::jsonb, '{"artifactType":"SECTION_BOUNDARIES_PAGE"}'::jsonb, 'STABLE'),
        ('section-boundary-format-contract-validator', 'Markdown-контракт границ секций', 'Проверяет итоговый markdown: заголовок, разделы и таблицу секций.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Секции","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"SECTION_BOUNDARIES_PAGE"}'::jsonb, 'STABLE')
)
UPDATE artifact_validators validator
SET name = seed.name,
    description = seed.description,
    validator_type = seed.validator_type,
    severity = seed.severity,
    blocking = seed.blocking,
    rule_config_json = seed.rule_config_json,
    input_contract_json = seed.input_contract_json,
    status = seed.status,
    updated_at = CURRENT_TIMESTAMP
FROM seed
WHERE validator.key = seed.key
  AND validator.scope_type = 'GLOBAL';

INSERT INTO agent_templates (
    key,
    name,
    description,
    artifact_type,
    input_policy_json,
    artifact_contract_id,
    review_policy_json,
    publish_policy_json,
    enabled,
    scope_type,
    created_by
)
SELECT
    'section-boundaries-page',
    'Границы секций',
    'Самостоятельный artifact-agent шаблон: выделяет устойчивые смысловые границы секций, сохраняет атомарные блоки правил, payload и шагов процесса, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    'SECTION_BOUNDARIES_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REFERENCE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectSemanticBoundaries": true,
        "preserveAtomicExamples": true,
        "primaryArtifact": "SECTION_BOUNDARIES_PAGE"
      },
      "artifactGeneration": {
        "maxSourceChars": 24000,
        "maxFragments": 1,
        "maxOutputTokens": 3072
      }
    }'::jsonb,
    contract.id,
    '{"requiredBeforePublish":true,"requiredForBlockingIssues":true}'::jsonb,
    '{"target":"KNOWLEDGE_PAGE","requiresApproval":true}'::jsonb,
    TRUE,
    'GLOBAL',
    'system'
FROM artifact_contracts contract
WHERE contract.artifact_type = 'SECTION_BOUNDARIES_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'SECTION_BOUNDARIES_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Границы секций',
    description = 'Самостоятельный artifact-agent шаблон: выделяет устойчивые смысловые границы секций, сохраняет атомарные блоки правил, payload и шагов процесса, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'SECTION_BOUNDARIES_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REFERENCE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectSemanticBoundaries": true,
        "preserveAtomicExamples": true,
        "primaryArtifact": "SECTION_BOUNDARIES_PAGE"
      },
      "artifactGeneration": {
        "maxSourceChars": 24000,
        "maxFragments": 1,
        "maxOutputTokens": 3072
      }
    }'::jsonb,
    review_policy_json = '{"requiredBeforePublish":true,"requiredForBlockingIssues":true}'::jsonb,
    publish_policy_json = '{"target":"KNOWLEDGE_PAGE","requiresApproval":true}'::jsonb,
    enabled = TRUE,
    updated_at = CURRENT_TIMESTAMP
FROM contract
WHERE template.key = 'section-boundaries-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '1.2.0', 0),
        ('section-boundary-detector', '1.0.0', 10),
        ('section-boundary-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('section-boundary-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'section-boundaries-page'
JOIN artifact_skills skill ON skill.key = ordered.key
LEFT JOIN artifact_skill_versions version
    ON version.skill_id = skill.id
   AND version.version = ordered.version
WHERE template.scope_type = 'GLOBAL'
  AND skill.scope_type = 'GLOBAL'
ON CONFLICT (template_id, skill_id) DO UPDATE
SET skill_version_id = EXCLUDED.skill_version_id,
    sort_order = EXCLUDED.sort_order,
    enabled = TRUE;

WITH ordered_validators(key, sort_order) AS (
    VALUES
        ('section-boundaries-required-fields-validator', 10),
        ('section-boundary-order-validator', 20),
        ('section-boundary-source-coverage-validator', 30),
        ('section-boundary-citation-coverage-validator', 40),
        ('section-boundary-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'section-boundaries-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
