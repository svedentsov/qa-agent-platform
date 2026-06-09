-- Moves the "Названия" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'TITLES_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "titleItems", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "titleItems": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "originalTitle", "normalizedTitle", "titleType", "sourcePath", "sourceSnippet"],
            "properties": {
              "id": { "type": "string" },
              "originalTitle": { "type": "string" },
              "normalizedTitle": { "type": "string" },
              "titleType": {
                "type": "string",
                "enum": ["PAGE", "FILE", "SECTION", "FRAGMENT", "TABLE", "API", "EVENT", "ENTITY", "TEST_DRAFT", "OTHER"]
              },
              "targetUse": { "type": "string" },
              "namingBasis": { "type": "array" },
              "aliases": { "type": "array" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "confidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "namingRules": { "type": "array" },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Названия: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Requirements",
        "summary": "Stable titles for child pages and draft test cases.",
        "titleItems": [
          {
            "id": "TTL-001",
            "originalTitle": "CFI-30.13 Модуль обратной связи.Roll Back в процессе ОФЖН(MVP)",
            "normalizedTitle": "Roll Back feedback module",
            "titleType": "PAGE",
            "targetUse": "CHILD_PAGE",
            "namingBasis": ["technical prefix removed", "domain action preserved"],
            "aliases": ["CFI-30.13"],
            "sourcePath": "Payment Requirements",
            "sourceSnippet": "Title Payment rollback page: originalTitle CFI-30.13 Модуль обратной связи.Roll Back в процессе ОФЖН(MVP); normalizedTitle Roll Back feedback module; titleType PAGE; namingBasis technical prefix removed and domain action preserved; aliases CFI-30.13.",
            "confidence": 0.9,
            "sourceCitationIds": []
          }
        ],
        "namingRules": ["Keep domain action and remove noisy technical prefixes."],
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
            'fragment-title-normalizer',
            'Названия',
            'Нормализует названия файлов, страниц, разделов и фрагментов в устойчивые читаемые названия дочерних страниц и черновиков тест-кейсов.',
            'FORMATION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["titleItems","originalTitle","normalizedTitle","titleType","targetUse","namingBasis","aliases","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["titleItems"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'titles-normalizer',
            'Нормализация названий',
            'Нормализует TTL-id, titleType, targetUse, aliases, namingBasis, confidence и безопасную длину normalizedTitle.',
            'FORMATION',
            '{"requires":["titleItems.originalTitle","titleItems.normalizedTitle"]}'::jsonb,
            '{"patchFields":["titleItems.id","titleItems.titleType","titleItems.targetUse","titleItems.normalizedTitle"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'titles-markdown-writer',
            'Markdown-страница названий',
            'Формирует markdown-страницу названий с таблицей originalTitle, normalizedTitle, titleType, targetUse, namingBasis, aliases и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","titleItems"]}'::jsonb,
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
SELECT key, name, description, skill_type, input_contract_json, output_contract_json, status, scope_type
FROM seed
ON CONFLICT DO NOTHING;

WITH seed(key, name, description, skill_type, input_contract_json, output_contract_json, status) AS (
    VALUES
        ('fragment-title-normalizer', 'Названия', 'Нормализует названия файлов, страниц, разделов и фрагментов в устойчивые читаемые названия дочерних страниц и черновиков тест-кейсов.', 'FORMATION', '{"sourceTypes":["PAGE","FILE"],"extracts":["titleItems","originalTitle","normalizedTitle","titleType","targetUse","namingBasis","aliases","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["titleItems"]}'::jsonb, 'STABLE'),
        ('titles-normalizer', 'Нормализация названий', 'Нормализует TTL-id, titleType, targetUse, aliases, namingBasis, confidence и безопасную длину normalizedTitle.', 'FORMATION', '{"requires":["titleItems.originalTitle","titleItems.normalizedTitle"]}'::jsonb, '{"patchFields":["titleItems.id","titleItems.titleType","titleItems.targetUse","titleItems.normalizedTitle"]}'::jsonb, 'STABLE'),
        ('titles-markdown-writer', 'Markdown-страница названий', 'Формирует markdown-страницу названий с таблицей originalTitle, normalizedTitle, titleType, targetUse, namingBasis, aliases и источниками.', 'FORMATTING', '{"requires":["documentTitle","titleItems"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '3.1.0',
            $$Разбери исходную страницу как источник для standalone артефакта "Названия". Сохраняй заголовки, имена файлов/страниц, названия фрагментов, технические префиксы, алиасы, sourcePath и sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для TITLES_PAGE.$$,
            $$[{"input":{"title":"Payment Requirements","content":"Title Payment rollback page: originalTitle CFI-30.13 Модуль обратной связи.Roll Back в процессе ОФЖН(MVP); normalizedTitle Roll Back feedback module; titleType PAGE; namingBasis technical prefix removed and domain action preserved; aliases CFI-30.13."},"output":{"sourceSignals":["CFI-30.13 Модуль обратной связи.Roll Back в процессе ОФЖН(MVP)","Roll Back feedback module"]}}]$$::jsonb,
            $$[{"name":"сохраняет сигналы названий","assertions":["originalTitle не теряется","normalizedTitle не теряется","aliases не теряются"]}]$$::jsonb,
            'Standalone document structure skill version for title normalization artifacts.',
            'STABLE'
        ),
        (
            'fragment-title-normalizer',
            '1.0.0',
            $$Нормализуй заголовки, имена файлов/страниц и названия фрагментов в устойчивые читаемые названия дочерних страниц и черновиков тест-кейсов. Для каждого элемента верни id, originalTitle, normalizedTitle, titleType, targetUse, namingBasis, aliases, sourcePath, sourceSnippet и confidence. Не меняй смысл источника и не придумывай названия для отсутствующих объектов.$$,
            $$[{"input":{"content":"Title Payment rollback page: originalTitle CFI-30.13 Модуль обратной связи.Roll Back в процессе ОФЖН(MVP); normalizedTitle Roll Back feedback module; titleType PAGE; namingBasis technical prefix removed and domain action preserved; aliases CFI-30.13."},"output":{"titleItems":[{"originalTitle":"CFI-30.13 Модуль обратной связи.Roll Back в процессе ОФЖН(MVP)","normalizedTitle":"Roll Back feedback module","titleType":"PAGE"}]}}]$$::jsonb,
            $$[{"name":"строит устойчивые названия","assertions":["originalTitle заполнен","normalizedTitle заполнен","sourcePath/sourceSnippet заполнены"]}]$$::jsonb,
            'Initial standalone title normalizer skill.',
            'STABLE'
        ),
        (
            'titles-normalizer',
            '1.0.0',
            $$Нормализуй titleItems: id должен идти как TTL-001, TTL-002; titleType выбирай из PAGE, FILE, SECTION, FRAGMENT, TABLE, API, EVENT, ENTITY, TEST_DRAFT, OTHER; targetUse выбирай из CHILD_PAGE, TEST_DRAFT, FILE, FRAGMENT, OTHER. normalizedTitle должен быть коротким, читаемым, без небезопасных символов пути и не длиннее 140 символов; confidence держи в диапазоне 0..1.$$,
            $$[{"input":{"titleItems":[{"originalTitle":"CFI-30.13 Модуль обратной связи.Roll Back в процессе ОФЖН(MVP)","normalizedTitle":"Roll Back feedback module","type":"page"}]},"output":{"titleItems":[{"id":"TTL-001","titleType":"PAGE","targetUse":"CHILD_PAGE"}]}}]$$::jsonb,
            $$[{"name":"нормализует названия","assertions":["id заполнен","titleType из enum","normalizedTitle безопасен"]}]$$::jsonb,
            'Initial standalone titles normalizer skill.',
            'STABLE'
        ),
        (
            'titles-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу названий. Используй заголовок "# Названия: {documentTitle}", раздел "## Сводка", раздел "## Нормализованные названия" с таблицей ID/Исходное название/Нормализованное название/Тип/Назначение/Основание/Алиасы/Источник, затем детали каждого TTL-элемента, "## Правила именования", "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payment Requirements","titleItems":[{"id":"TTL-001","originalTitle":"CFI-30.13 Модуль обратной связи.Roll Back в процессе ОФЖН(MVP)","normalizedTitle":"Roll Back feedback module","titleType":"PAGE"}]},"output":"# Названия: Payment Requirements\n\n## Нормализованные названия\n\n| ID | Исходное название |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Нормализованные названия","каждый titleItems[] выведен","originalTitle/normalizedTitle видны"]}]$$::jsonb,
            'Initial standalone titles markdown writer skill.',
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
        ('titles-required-fields-validator', 'Обязательные поля названий', 'Проверяет documentTitle, titleItems, originalTitle, normalizedTitle, titleType, sourcePath и sourceSnippet.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","titleItems","titleItems[].originalTitle","titleItems[].normalizedTitle","titleItems[].titleType","titleItems[].sourcePath","titleItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"TITLES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('titles-contract-validator', 'Контракт названий', 'Проверяет уникальность пары originalTitle/normalizedTitle, enum titleType, безопасность normalizedTitle, длину названия и confidence 0..1.', 'CONSISTENCY', 'HIGH', TRUE, '{"titleTypes":["PAGE","FILE","SECTION","FRAGMENT","TABLE","API","EVENT","ENTITY","TEST_DRAFT","OTHER"],"maxNormalizedTitleChars":140,"confidenceRange":[0,1]}'::jsonb, '{"artifactType":"TITLES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('titles-source-coverage-validator', 'Покрытие исходных названий', 'Проверяет, что явные title/originalTitle/normalizedTitle/page title/file title signals из источника перенесены в titleItems.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["title","original title","normalized title","stable title","page title","file title"],"requiredPayloadPath":"titleItems"}'::jsonb, '{"artifactType":"TITLES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('titles-citation-coverage-validator', 'Покрытие источниками названий', 'Проверяет field-level citations для documentTitle, originalTitle, normalizedTitle, titleType, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","titleItems[].originalTitle","titleItems[].normalizedTitle","titleItems[].titleType","titleItems[].sourcePath","titleItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"TITLES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('titles-format-contract-validator', 'Markdown-контракт названий', 'Проверяет итоговый markdown: заголовок, раздел Нормализованные названия и таблицу titleItems.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Нормализованные названия","Правила именования","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"TITLES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
SELECT key, name, description, validator_type, severity, blocking, rule_config_json, input_contract_json, status, scope_type
FROM seed
ON CONFLICT DO NOTHING;

WITH seed(key, name, description, validator_type, severity, blocking, rule_config_json, input_contract_json, status) AS (
    VALUES
        ('titles-required-fields-validator', 'Обязательные поля названий', 'Проверяет documentTitle, titleItems, originalTitle, normalizedTitle, titleType, sourcePath и sourceSnippet.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","titleItems","titleItems[].originalTitle","titleItems[].normalizedTitle","titleItems[].titleType","titleItems[].sourcePath","titleItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"TITLES_PAGE"}'::jsonb, 'STABLE'),
        ('titles-contract-validator', 'Контракт названий', 'Проверяет уникальность пары originalTitle/normalizedTitle, enum titleType, безопасность normalizedTitle, длину названия и confidence 0..1.', 'CONSISTENCY', 'HIGH', TRUE, '{"titleTypes":["PAGE","FILE","SECTION","FRAGMENT","TABLE","API","EVENT","ENTITY","TEST_DRAFT","OTHER"],"maxNormalizedTitleChars":140,"confidenceRange":[0,1]}'::jsonb, '{"artifactType":"TITLES_PAGE"}'::jsonb, 'STABLE'),
        ('titles-source-coverage-validator', 'Покрытие исходных названий', 'Проверяет, что явные title/originalTitle/normalizedTitle/page title/file title signals из источника перенесены в titleItems.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["title","original title","normalized title","stable title","page title","file title"],"requiredPayloadPath":"titleItems"}'::jsonb, '{"artifactType":"TITLES_PAGE"}'::jsonb, 'STABLE'),
        ('titles-citation-coverage-validator', 'Покрытие источниками названий', 'Проверяет field-level citations для documentTitle, originalTitle, normalizedTitle, titleType, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","titleItems[].originalTitle","titleItems[].normalizedTitle","titleItems[].titleType","titleItems[].sourcePath","titleItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"TITLES_PAGE"}'::jsonb, 'STABLE'),
        ('titles-format-contract-validator', 'Markdown-контракт названий', 'Проверяет итоговый markdown: заголовок, раздел Нормализованные названия и таблицу titleItems.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Нормализованные названия","Правила именования","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"TITLES_PAGE"}'::jsonb, 'STABLE')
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
    'titles-page',
    'Названия',
    'Самостоятельный artifact-agent шаблон: нормализует названия файлов, страниц, разделов и фрагментов в устойчивые читаемые названия дочерних страниц и черновиков тест-кейсов без зависимости от окна "Декомпозиция".',
    'TITLES_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "TEST_DATA", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "normalizeTitles": true,
        "preserveOriginalTitles": true,
        "buildStableNames": true,
        "preserveAliases": true,
        "primaryArtifact": "TITLES_PAGE"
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
WHERE contract.artifact_type = 'TITLES_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'TITLES_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Названия',
    description = 'Самостоятельный artifact-agent шаблон: нормализует названия файлов, страниц, разделов и фрагментов в устойчивые читаемые названия дочерних страниц и черновиков тест-кейсов без зависимости от окна "Декомпозиция".',
    artifact_type = 'TITLES_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "TEST_DATA", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "normalizeTitles": true,
        "preserveOriginalTitles": true,
        "buildStableNames": true,
        "preserveAliases": true,
        "primaryArtifact": "TITLES_PAGE"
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
WHERE template.key = 'titles-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '3.1.0', 0),
        ('fragment-title-normalizer', '1.0.0', 10),
        ('titles-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('titles-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'titles-page'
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
        ('titles-required-fields-validator', 10),
        ('titles-contract-validator', 20),
        ('titles-source-coverage-validator', 30),
        ('titles-citation-coverage-validator', 40),
        ('titles-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'titles-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
