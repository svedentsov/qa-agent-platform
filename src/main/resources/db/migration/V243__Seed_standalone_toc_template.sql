-- Moves the "Оглавление" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'TABLE_OF_CONTENTS_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "items", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "items": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["title", "level", "anchor"],
            "properties": {
              "title": { "type": "string" },
              "level": { "type": "integer", "minimum": 1, "maximum": 6 },
              "anchor": { "type": "string" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Оглавление: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payments API",
        "summary": "Оглавление восстановлено по заголовкам страницы.",
        "items": [
          { "title": "Введение", "level": 1, "anchor": "введение" },
          { "title": "Платежи", "level": 2, "anchor": "платежи" }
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

WITH seed(key, name, description, skill_type, input_contract_json, output_contract_json, status, scope_type) AS (
    VALUES
        (
            'toc-recovery-agent',
            'Оглавление',
            'Восстанавливает оглавление, если оно есть только текстом, и сопоставляет пункты с исходными разделами.',
            'EXTRACTION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["plainTextToc","headingTree","sectionTitles","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["documentTitle","items","sourcePaths","openQuestions"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'toc-anchor-normalizer',
            'Нормализация якорей оглавления',
            'Создает стабильные markdown anchors для пунктов оглавления и сохраняет иерархию уровней.',
            'FORMATION',
            '{"requires":["items.title","items.level"]}'::jsonb,
            '{"patchFields":["items.anchor","items.level"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'toc-markdown-writer',
            'Markdown-оглавление',
            'Формирует итоговую страницу оглавления в Markdown с разделами, открытыми вопросами и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","items"]}'::jsonb,
            '{"emits":["markdown"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        )
)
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
SELECT
    key,
    name,
    description,
    skill_type,
    input_contract_json,
    output_contract_json,
    status,
    scope_type
FROM seed
ON CONFLICT DO NOTHING;

WITH seed(key, name, description, skill_type, input_contract_json, output_contract_json, status) AS (
    VALUES
        ('toc-recovery-agent', 'Оглавление', 'Восстанавливает оглавление, если оно есть только текстом, и сопоставляет пункты с исходными разделами.', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["plainTextToc","headingTree","sectionTitles","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["documentTitle","items","sourcePaths","openQuestions"]}'::jsonb, 'STABLE'),
        ('toc-anchor-normalizer', 'Нормализация якорей оглавления', 'Создает стабильные markdown anchors для пунктов оглавления и сохраняет иерархию уровней.', 'FORMATION', '{"requires":["items.title","items.level"]}'::jsonb, '{"patchFields":["items.anchor","items.level"]}'::jsonb, 'STABLE'),
        ('toc-markdown-writer', 'Markdown-оглавление', 'Формирует итоговую страницу оглавления в Markdown с разделами, открытыми вопросами и источниками.', 'FORMATTING', '{"requires":["documentTitle","items"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '1.1.0',
            $$Разбери исходную страницу как структурный источник для артефакта "Оглавление". Сохраняй иерархию markdown-заголовков, порядок разделов, sourcePath и короткий sourceSnippet. Не запускай декомпозицию требований: задача только восстановить структуру документа для downstream skills.$$,
            $$[{"input":{"title":"Payments API","content":"# Payments API\n## Auth\n## Capture"},"output":{"items":[{"title":"Payments API","level":1},{"title":"Auth","level":2},{"title":"Capture","level":2}]}}]$$::jsonb,
            $$[{"name":"сохраняет порядок заголовков","assertions":["items идут в порядке источника","level соответствует количеству #","sourceSnippet содержит исходную строку заголовка"]}]$$::jsonb,
            'Standalone document structure skill version for table-of-contents artifact generation.',
            'STABLE'
        ),
        (
            'toc-recovery-agent',
            '1.0.0',
            $$Восстанови оглавление по исходной странице. Если оглавление задано простым текстом, списком или нумерацией, сопоставь пункты с разделами и сохрани title, level, sourcePath и sourceSnippet. Не придумывай отсутствующие разделы: спорные пункты вынеси в openQuestions.$$,
            $$[{"input":{"content":"1. Overview\n1.1 Payments\n1.2 Refunds"},"output":{"items":[{"title":"Overview","level":1},{"title":"Payments","level":2},{"title":"Refunds","level":2}]}}]$$::jsonb,
            $$[{"name":"восстанавливает текстовое оглавление","assertions":["нумерация преобразуется в level","пункты без источника не добавляются"]}]$$::jsonb,
            'Initial standalone TOC recovery skill.',
            'STABLE'
        ),
        (
            'toc-anchor-normalizer',
            '1.0.0',
            $$Нормализуй anchors для каждого пункта оглавления. Anchor должен быть стабильным markdown slug по title, уникальным внутри артефакта и совместимым с ссылкой вида [title](#anchor). При дублях добавляй числовой суффикс.$$,
            $$[{"input":{"items":[{"title":"Payments"},{"title":"Payments"}]},"output":{"items":[{"title":"Payments","anchor":"payments"},{"title":"Payments","anchor":"payments-2"}]}}]$$::jsonb,
            $$[{"name":"anchors уникальны","assertions":["каждый item имеет anchor","дубли получают суффикс"]}]$$::jsonb,
            'Initial standalone TOC anchor normalization skill.',
            'STABLE'
        ),
        (
            'toc-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу оглавления. Используй заголовок "# Оглавление: {documentTitle}", раздел "## Сводка", раздел "## Разделы" со вложенными ссылками на anchors, затем "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payments API","items":[{"title":"Auth","level":2,"anchor":"auth"}]},"output":"# Оглавление: Payments API\n\n## Разделы\n\n  - [Auth](#auth)"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Разделы","каждый item выведен ссылкой","открытые вопросы не теряются"]}]$$::jsonb,
            'Initial standalone TOC markdown writer skill.',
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

WITH seed(key, name, description, validator_type, severity, blocking, rule_config_json, input_contract_json, status, scope_type) AS (
    VALUES
        ('toc-required-fields-validator', 'Обязательные поля оглавления', 'Проверяет documentTitle и наличие пунктов items.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","items","openQuestions","sourceCitationIds"]}'::jsonb, '{"artifactType":"TABLE_OF_CONTENTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('toc-citation-coverage-validator', 'Покрытие источниками оглавления', 'Проверяет field-level citations для documentTitle и items[].title.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","items[].title"]}'::jsonb, '{"artifactType":"TABLE_OF_CONTENTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('toc-anchor-integrity-validator', 'Целостность anchors оглавления', 'Проверяет уникальность anchors и корректность уровней 1..6.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueAnchors":true,"levelRange":[1,6]}'::jsonb, '{"artifactType":"TABLE_OF_CONTENTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('toc-source-coverage-validator', 'Покрытие структуры источника', 'Проверяет, что заголовки исходной страницы перенесены в items оглавления.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["markdownHeadings","plainTextToc"],"requiredPayloadPath":"items"}'::jsonb, '{"artifactType":"TABLE_OF_CONTENTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('toc-format-contract-validator', 'Markdown-контракт оглавления', 'Проверяет итоговый markdown: заголовок, разделы, ссылки на anchors.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Разделы","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"TABLE_OF_CONTENTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
)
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
SELECT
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
FROM seed
ON CONFLICT DO NOTHING;

WITH seed(key, name, description, validator_type, severity, blocking, rule_config_json, input_contract_json, status) AS (
    VALUES
        ('toc-required-fields-validator', 'Обязательные поля оглавления', 'Проверяет documentTitle и наличие пунктов items.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","items","openQuestions","sourceCitationIds"]}'::jsonb, '{"artifactType":"TABLE_OF_CONTENTS_PAGE"}'::jsonb, 'STABLE'),
        ('toc-citation-coverage-validator', 'Покрытие источниками оглавления', 'Проверяет field-level citations для documentTitle и items[].title.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","items[].title"]}'::jsonb, '{"artifactType":"TABLE_OF_CONTENTS_PAGE"}'::jsonb, 'STABLE'),
        ('toc-anchor-integrity-validator', 'Целостность anchors оглавления', 'Проверяет уникальность anchors и корректность уровней 1..6.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueAnchors":true,"levelRange":[1,6]}'::jsonb, '{"artifactType":"TABLE_OF_CONTENTS_PAGE"}'::jsonb, 'STABLE'),
        ('toc-source-coverage-validator', 'Покрытие структуры источника', 'Проверяет, что заголовки исходной страницы перенесены в items оглавления.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["markdownHeadings","plainTextToc"],"requiredPayloadPath":"items"}'::jsonb, '{"artifactType":"TABLE_OF_CONTENTS_PAGE"}'::jsonb, 'STABLE'),
        ('toc-format-contract-validator', 'Markdown-контракт оглавления', 'Проверяет итоговый markdown: заголовок, разделы, ссылки на anchors.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Разделы","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"TABLE_OF_CONTENTS_PAGE"}'::jsonb, 'STABLE')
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
    'table-of-contents-page',
    'Оглавление',
    'Самостоятельный artifact-agent шаблон: восстанавливает оглавление по структуре источника, нормализует anchors, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    'TABLE_OF_CONTENTS_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REFERENCE", "REQUIREMENT", "BUSINESS_RULE", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "recoverPlainTextToc": true,
        "primaryArtifact": "TABLE_OF_CONTENTS_PAGE"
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
WHERE contract.artifact_type = 'TABLE_OF_CONTENTS_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'TABLE_OF_CONTENTS_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Оглавление',
    description = 'Самостоятельный artifact-agent шаблон: восстанавливает оглавление по структуре источника, нормализует anchors, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'TABLE_OF_CONTENTS_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REFERENCE", "REQUIREMENT", "BUSINESS_RULE", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "recoverPlainTextToc": true,
        "primaryArtifact": "TABLE_OF_CONTENTS_PAGE"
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
WHERE template.key = 'table-of-contents-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '1.1.0', 0),
        ('toc-recovery-agent', '1.0.0', 10),
        ('toc-anchor-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('toc-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'table-of-contents-page'
JOIN artifact_skills skill ON skill.key = ordered.key
LEFT JOIN artifact_skill_versions version
    ON version.skill_id = skill.id
   AND version.version = ordered.version
WHERE template.scope_type = 'GLOBAL'
ON CONFLICT (template_id, skill_id) DO UPDATE
SET skill_version_id = EXCLUDED.skill_version_id,
    sort_order = EXCLUDED.sort_order,
    enabled = TRUE;

WITH ordered_validators(key, sort_order) AS (
    VALUES
        ('toc-required-fields-validator', 10),
        ('toc-anchor-integrity-validator', 20),
        ('toc-source-coverage-validator', 30),
        ('toc-citation-coverage-validator', 40),
        ('toc-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'table-of-contents-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
