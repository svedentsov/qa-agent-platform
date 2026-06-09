-- Makes the table description artifact template independent from the Knowledge Decomposition window.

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
VALUES (
    'document-structure-analyst',
    'Структура документа',
    'Определяет структуру исходной страницы: заголовки, таблицы, списки, блоки кода, sourcePath и sourceSnippet без запуска конвейера декомпозиции.',
    'EXTRACTION',
    '{"sourceTypes":["PAGE","FILE"],"extracts":["headingTree","tables","lists","codeBlocks","sourcePath","sourceSnippet"]}'::jsonb,
    '{"patchFields":["sourceStructure","tableName","columns","keys","relations","sourcePaths"]}'::jsonb,
    'STABLE',
    'GLOBAL'
)
ON CONFLICT DO NOTHING;

UPDATE artifact_skills
SET name = 'Структура документа',
    description = 'Определяет структуру исходной страницы: заголовки, таблицы, списки, блоки кода, sourcePath и sourceSnippet без запуска конвейера декомпозиции.',
    skill_type = 'EXTRACTION',
    input_contract_json = '{"sourceTypes":["PAGE","FILE"],"extracts":["headingTree","tables","lists","codeBlocks","sourcePath","sourceSnippet"]}'::jsonb,
    output_contract_json = '{"patchFields":["sourceStructure","tableName","columns","keys","relations","sourcePaths"]}'::jsonb,
    status = 'STABLE',
    updated_at = CURRENT_TIMESTAMP
WHERE key = 'document-structure-analyst';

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
    $$Разбери исходную страницу как структурный источник для артефакта "Страница описания таблицы". Сохраняй иерархию заголовков, порядок таблиц и строк, названия колонок, типы, подписи, списки, code blocks, sourcePath и короткий sourceSnippet. Не извлекай требования и не запускай декомпозицию: твоя задача - дать downstream skills устойчивый каркас таблицы. Если таблиц несколько, выбери основную по заголовку и контексту, а спорные варианты вынеси в openQuestions.$$,
    $$[{"input":{"title":"Table: payments","content":"| Column | Type | Description |\n|---|---|---|\n| payment_id | UUID | Unique payment identifier. |"},"output":{"tableName":"payments","columns":[{"name":"payment_id","type":"UUID","description":"Unique payment identifier."}],"sourceStructure":{"tables":1}}}]$$::jsonb,
    $$[{"name":"сохраняет структуру markdown-таблицы","assertions":["колонки идут в исходном порядке","sourceSnippet содержит строку таблицы","не создаются отсутствующие в источнике колонки"]}]$$::jsonb,
    'Initial standalone structure skill for the table description template.',
    'STABLE'
FROM artifact_skills skill
WHERE skill.key = 'document-structure-analyst'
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
    (
        'table-structure-coverage-validator',
        'Покрытие структуры таблицы',
        'Проверяет, что колонки, найденные в исходной структуре таблицы, перенесены в payload артефакта.',
        'COMPLETENESS',
        'HIGH',
        TRUE,
        '{"sourceSignals":["markdownTable","columnDeclarations","artifactPayload.columns"],"requiredPayloadPath":"columns"}'::jsonb,
        '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb,
        'STABLE',
        'GLOBAL'
    ),
    (
        'source-structure-preservation-validator',
        'Сохранение структуры источника',
        'Проверяет, что итоговый Markdown сохраняет табличную форму и синхронизирован с payload колонок.',
        'STYLE',
        'HIGH',
        TRUE,
        '{"requiresMarkdownTableWhenSourceHasTable":true,"comparePayloadColumns":true}'::jsonb,
        '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb,
        'STABLE',
        'GLOBAL'
    )
ON CONFLICT DO NOTHING;

UPDATE artifact_validators
SET name = CASE key
        WHEN 'table-structure-coverage-validator' THEN 'Покрытие структуры таблицы'
        WHEN 'source-structure-preservation-validator' THEN 'Сохранение структуры источника'
        ELSE name
    END,
    description = CASE key
        WHEN 'table-structure-coverage-validator' THEN 'Проверяет, что колонки, найденные в исходной структуре таблицы, перенесены в payload артефакта.'
        WHEN 'source-structure-preservation-validator' THEN 'Проверяет, что итоговый Markdown сохраняет табличную форму и синхронизирован с payload колонок.'
        ELSE description
    END,
    validator_type = CASE key
        WHEN 'table-structure-coverage-validator' THEN 'COMPLETENESS'
        WHEN 'source-structure-preservation-validator' THEN 'STYLE'
        ELSE validator_type
    END,
    severity = 'HIGH',
    blocking = TRUE,
    rule_config_json = CASE key
        WHEN 'table-structure-coverage-validator' THEN '{"sourceSignals":["markdownTable","columnDeclarations","artifactPayload.columns"],"requiredPayloadPath":"columns"}'::jsonb
        WHEN 'source-structure-preservation-validator' THEN '{"requiresMarkdownTableWhenSourceHasTable":true,"comparePayloadColumns":true}'::jsonb
        ELSE rule_config_json
    END,
    input_contract_json = '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb,
    status = 'STABLE',
    updated_at = CURRENT_TIMESTAMP
WHERE key IN ('table-structure-coverage-validator', 'source-structure-preservation-validator');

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
    'table-description-page',
    'Страница описания таблицы',
    'Самостоятельный artifact-agent шаблон: разбирает структуру источника, извлекает таблицу, формирует описание и проверяет покрытие без зависимости от окна "Декомпозиция".',
    'TABLE_DESCRIPTION_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["DATA_CONTRACT", "API_CONTRACT", "BUSINESS_RULE", "REQUIREMENT", "REFERENCE", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "preserveTables": true,
        "preserveCodeBlocks": true,
        "primaryArtifact": "TABLE_DESCRIPTION_PAGE"
      },
      "artifactGeneration": {
        "maxSourceChars": 24000,
        "maxFragments": 1,
        "maxOutputTokens": 4096
      }
    }'::jsonb,
    contract.id,
    '{"requiredBeforePublish":true,"requiredForBlockingIssues":true}'::jsonb,
    '{"target":"KNOWLEDGE_PAGE","requiresApproval":true}'::jsonb,
    TRUE,
    'GLOBAL',
    'system'
FROM artifact_contracts contract
WHERE contract.artifact_type = 'TABLE_DESCRIPTION_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'TABLE_DESCRIPTION_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Страница описания таблицы',
    description = 'Самостоятельный artifact-agent шаблон: разбирает структуру источника, извлекает таблицу, формирует описание и проверяет покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'TABLE_DESCRIPTION_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = (
        COALESCE(template.input_policy_json, '{}'::jsonb)
        - 'decompositionProfileId'
        - 'decompositionProfileVersionId'
        - 'decompositionConfig'
    ) || '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["DATA_CONTRACT", "API_CONTRACT", "BUSINESS_RULE", "REQUIREMENT", "REFERENCE", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "preserveTables": true,
        "preserveCodeBlocks": true,
        "primaryArtifact": "TABLE_DESCRIPTION_PAGE"
      },
      "artifactGeneration": {
        "maxSourceChars": 24000,
        "maxFragments": 1,
        "maxOutputTokens": 4096
      }
    }'::jsonb,
    review_policy_json = '{"requiredBeforePublish":true,"requiredForBlockingIssues":true}'::jsonb,
    publish_policy_json = '{"target":"KNOWLEDGE_PAGE","requiresApproval":true}'::jsonb,
    enabled = TRUE,
    updated_at = CURRENT_TIMESTAMP
FROM contract
WHERE template.key = 'table-description-page';

WITH ordered_skills(key, sort_order) AS (
    VALUES
        ('document-structure-analyst', 0),
        ('table-structure-extractor', 10),
        ('column-definition-normalizer', 20),
        ('business-purpose-summarizer', 30),
        ('table-description-writer', 40),
        ('open-question-extractor', 50),
        ('source-citation-builder', 60),
        ('formatting-corporate-md', 70)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'table-description-page'
JOIN artifact_skills skill ON skill.key = ordered.key
LEFT JOIN artifact_skill_versions version
    ON version.skill_id = skill.id
   AND version.version = '1.0.0'
WHERE template.scope_type = 'GLOBAL'
ON CONFLICT (template_id, skill_id) DO UPDATE
SET skill_version_id = EXCLUDED.skill_version_id,
    sort_order = EXCLUDED.sort_order,
    enabled = TRUE;

WITH ordered_validators(key, sort_order) AS (
    VALUES
        ('required-fields-validator', 10),
        ('table-structure-coverage-validator', 20),
        ('citation-coverage-validator', 30),
        ('columns-completeness-validator', 40),
        ('source-structure-preservation-validator', 50),
        ('no-unsupported-facts-validator', 60),
        ('duplicate-section-validator', 70),
        ('open-questions-validator', 80),
        ('format-contract-validator', 90),
        ('conflict-with-source-validator', 100),
        ('manual-edit-conflict-validator', 110),
        ('publish-policy-validator', 120)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'table-description-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
