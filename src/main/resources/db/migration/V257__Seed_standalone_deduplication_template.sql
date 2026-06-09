-- Moves the "Дедупликация" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'DEDUPLICATION_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "duplicateGroups", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "duplicateGroups": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "canonicalTitle", "duplicateTitles", "duplicateType", "similarityScore", "decision"],
            "properties": {
              "id": { "type": "string" },
              "canonicalFragmentId": { "type": "string" },
              "canonicalTitle": { "type": "string" },
              "duplicateFragmentIds": { "type": "array" },
              "duplicateTitles": { "type": "array" },
              "duplicateType": { "type": "string" },
              "similarityScore": { "type": "number", "minimum": 0, "maximum": 1 },
              "decision": { "type": "string" },
              "rationale": { "type": "string" },
              "mergeTarget": { "type": "string" },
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
    '# Дедупликация: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Requirements",
        "summary": "Repeated payment fraud check fragments were grouped into one canonical requirement.",
        "duplicateGroups": [
          {
            "id": "DUP-001",
            "canonicalFragmentId": "REQ-001",
            "canonicalTitle": "Payment requires fraud check",
            "duplicateFragmentIds": ["REQ-002"],
            "duplicateTitles": ["Fraud check is required before payment authorization"],
            "duplicateType": "SEMANTIC",
            "similarityScore": 0.92,
            "decision": "MERGE",
            "rationale": "Both fragments describe the same fraud check before authorization.",
            "mergeTarget": "REQ-001",
            "sourcePath": "Payments/Risk",
            "sourceSnippet": "Duplicate Fraud check is required before payment authorization -> Payment requires fraud check; similarity 0.92; decision MERGE.",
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

WITH seed(key, name, description, skill_type, input_contract_json, output_contract_json, status, scope_type) AS (
    VALUES
        (
            'fragment-deduplication-specialist',
            'Дедупликация',
            'Находит повторные фрагменты, semantic/content/source дубли и формирует решения: merge, link as repeat, keep separate или review.',
            'EXTRACTION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["DUPLICATE_GROUP","canonicalFragment","duplicateFragments","duplicateType","similarityScore","decision","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["duplicateGroups","openQuestions"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'deduplication-normalizer',
            'Нормализация дедупликации',
            'Нормализует DUP-id, duplicateType, similarityScore, decision и канонический/дублирующие фрагменты.',
            'FORMATION',
            '{"requires":["duplicateGroups.canonicalTitle","duplicateGroups.duplicateTitles","duplicateGroups.decision"]}'::jsonb,
            '{"patchFields":["duplicateGroups.id","duplicateGroups.duplicateType","duplicateGroups.similarityScore","duplicateGroups.decision"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'deduplication-markdown-writer',
            'Markdown-страница дедупликации',
            'Формирует markdown-страницу решений по дублям с таблицей canonical, duplicates, type, similarity, decision, rationale и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","duplicateGroups"]}'::jsonb,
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
        ('fragment-deduplication-specialist', 'Дедупликация', 'Находит повторные фрагменты, semantic/content/source дубли и формирует решения: merge, link as repeat, keep separate или review.', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["DUPLICATE_GROUP","canonicalFragment","duplicateFragments","duplicateType","similarityScore","decision","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["duplicateGroups","openQuestions"]}'::jsonb, 'STABLE'),
        ('deduplication-normalizer', 'Нормализация дедупликации', 'Нормализует DUP-id, duplicateType, similarityScore, decision и канонический/дублирующие фрагменты.', 'FORMATION', '{"requires":["duplicateGroups.canonicalTitle","duplicateGroups.duplicateTitles","duplicateGroups.decision"]}'::jsonb, '{"patchFields":["duplicateGroups.id","duplicateGroups.duplicateType","duplicateGroups.similarityScore","duplicateGroups.decision"]}'::jsonb, 'STABLE'),
        ('deduplication-markdown-writer', 'Markdown-страница дедупликации', 'Формирует markdown-страницу решений по дублям с таблицей canonical, duplicates, type, similarity, decision, rationale и источниками.', 'FORMATTING', '{"requires":["documentTitle","duplicateGroups"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '2.5.0',
            $$Разбери исходную страницу как структурный источник для артефакта "Дедупликация". Сохраняй заголовки, строки с duplicate, dedup, same as, repeat, repeated, similarity, merge, canonical, content hash, semantic key, sourcePath и sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для извлечения DEDUPLICATION_PAGE.$$,
            $$[{"input":{"title":"Payment Requirements","content":"Duplicate Fraud check is required before payment authorization -> Payment requires fraud check; similarity 0.92; decision MERGE."},"output":{"sourceSignals":["Fraud check is required before payment authorization","Payment requires fraud check","0.92","MERGE"]}}]$$::jsonb,
            $$[{"name":"сохраняет признаки дублей","assertions":["canonical не теряется","duplicate не теряется","similarity не теряется"]}]$$::jsonb,
            'Standalone document structure skill version for deduplication artifact generation.',
            'STABLE'
        ),
        (
            'fragment-deduplication-specialist',
            '1.0.0',
            $$Не создавай дублирующиеся фрагменты как независимые элементы. Находи exact, semantic, sourcePath, content hash и overlap дубли. Для каждой группы верни id, canonicalFragmentId, canonicalTitle, duplicateFragmentIds, duplicateTitles, duplicateType, similarityScore, decision, rationale, mergeTarget, sourcePath и sourceSnippet. Повторные упоминания сохраняй как metadata/link, а спорные совпадения выноси в openQuestions.$$,
            $$[{"input":{"content":"Duplicate Fraud check is required before payment authorization -> Payment requires fraud check; similarity 0.92; decision MERGE."},"output":{"duplicateGroups":[{"canonicalTitle":"Payment requires fraud check","duplicateTitles":["Fraud check is required before payment authorization"],"duplicateType":"SEMANTIC","similarityScore":0.92,"decision":"MERGE"}]}}]$$::jsonb,
            $$[{"name":"находит группу дублей","assertions":["canonicalTitle заполнен","duplicateTitles заполнен","decision заполнен"]}]$$::jsonb,
            'Initial standalone fragment deduplication skill.',
            'STABLE'
        ),
        (
            'deduplication-normalizer',
            '1.0.0',
            $$Нормализуй duplicateGroups: id должен идти как DUP-001, DUP-002; duplicateType используй из EXACT, SEMANTIC, SOURCE_PATH, CONTENT_HASH, OVERLAP; decision используй из MERGE, LINK_AS_REPEAT, KEEP_SEPARATE, REVIEW; similarityScore держи в диапазоне 0..1. MERGE допустим только для сильных дублей.$$,
            $$[{"input":{"duplicateGroups":[{"canonicalTitle":"Payment requires fraud check","duplicateTitles":["Fraud check is required"],"type":"semantic","score":0.92,"action":"merge"}]},"output":{"duplicateGroups":[{"id":"DUP-001","duplicateType":"SEMANTIC","similarityScore":0.92,"decision":"MERGE"}]}}]$$::jsonb,
            $$[{"name":"нормализует решение по дублю","assertions":["id заполнен","duplicateType нормализован","decision нормализован"]}]$$::jsonb,
            'Initial standalone deduplication normalizer skill.',
            'STABLE'
        ),
        (
            'deduplication-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу дедупликации. Используй заголовок "# Дедупликация: {documentTitle}", раздел "## Сводка", раздел "## Группы дублей" с таблицей ID/Канонический фрагмент/Дубли/Тип/Similarity/Решение/Обоснование/Источник, затем детали каждой группы, "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payment Requirements","duplicateGroups":[{"id":"DUP-001","canonicalTitle":"Payment requires fraud check","duplicateTitles":["Fraud check is required"],"duplicateType":"SEMANTIC","similarityScore":0.92,"decision":"MERGE"}]},"output":"# Дедупликация: Payment Requirements\n\n## Группы дублей\n\n| ID | Канонический фрагмент | Дубли |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Группы дублей","каждая группа выведена","decision виден в таблице"]}]$$::jsonb,
            'Initial standalone deduplication markdown writer skill.',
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
        ('deduplication-required-fields-validator', 'Обязательные поля дедупликации', 'Проверяет documentTitle, duplicateGroups, canonicalTitle, duplicateTitles, duplicateType и decision.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","duplicateGroups","duplicateGroups[].canonicalTitle","duplicateGroups[].duplicateTitles","duplicateGroups[].duplicateType","duplicateGroups[].decision"]}'::jsonb, '{"artifactType":"DEDUPLICATION_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('deduplication-contract-validator', 'Контракт дедупликации', 'Проверяет уникальность групп, отсутствие self-duplicate, диапазон similarityScore и согласованность MERGE с высокой similarity.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueGroups":true,"noSelfDuplicate":true,"similarityRange":[0,1],"mergeMinSimilarity":0.75}'::jsonb, '{"artifactType":"DEDUPLICATION_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('deduplication-source-coverage-validator', 'Покрытие исходных дублей', 'Проверяет, что явные duplicate/canonical/similarity/decision сигналы источника перенесены в duplicateGroups.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["duplicate","canonical","similarity","decision"],"requiredPayloadPath":"duplicateGroups"}'::jsonb, '{"artifactType":"DEDUPLICATION_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('deduplication-citation-coverage-validator', 'Покрытие источниками дедупликации', 'Проверяет field-level citations для documentTitle, canonicalTitle, duplicateTitles, duplicateType, decision, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","duplicateGroups[].canonicalTitle","duplicateGroups[].duplicateTitles[]","duplicateGroups[].duplicateType","duplicateGroups[].decision","duplicateGroups[].sourcePath","duplicateGroups[].sourceSnippet"]}'::jsonb, '{"artifactType":"DEDUPLICATION_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('deduplication-format-contract-validator', 'Markdown-контракт дедупликации', 'Проверяет итоговый markdown: заголовок, раздел Группы дублей и таблицу решений.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Группы дублей","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"DEDUPLICATION_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('deduplication-required-fields-validator', 'Обязательные поля дедупликации', 'Проверяет documentTitle, duplicateGroups, canonicalTitle, duplicateTitles, duplicateType и decision.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","duplicateGroups","duplicateGroups[].canonicalTitle","duplicateGroups[].duplicateTitles","duplicateGroups[].duplicateType","duplicateGroups[].decision"]}'::jsonb, '{"artifactType":"DEDUPLICATION_PAGE"}'::jsonb, 'STABLE'),
        ('deduplication-contract-validator', 'Контракт дедупликации', 'Проверяет уникальность групп, отсутствие self-duplicate, диапазон similarityScore и согласованность MERGE с высокой similarity.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueGroups":true,"noSelfDuplicate":true,"similarityRange":[0,1],"mergeMinSimilarity":0.75}'::jsonb, '{"artifactType":"DEDUPLICATION_PAGE"}'::jsonb, 'STABLE'),
        ('deduplication-source-coverage-validator', 'Покрытие исходных дублей', 'Проверяет, что явные duplicate/canonical/similarity/decision сигналы источника перенесены в duplicateGroups.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["duplicate","canonical","similarity","decision"],"requiredPayloadPath":"duplicateGroups"}'::jsonb, '{"artifactType":"DEDUPLICATION_PAGE"}'::jsonb, 'STABLE'),
        ('deduplication-citation-coverage-validator', 'Покрытие источниками дедупликации', 'Проверяет field-level citations для documentTitle, canonicalTitle, duplicateTitles, duplicateType, decision, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","duplicateGroups[].canonicalTitle","duplicateGroups[].duplicateTitles[]","duplicateGroups[].duplicateType","duplicateGroups[].decision","duplicateGroups[].sourcePath","duplicateGroups[].sourceSnippet"]}'::jsonb, '{"artifactType":"DEDUPLICATION_PAGE"}'::jsonb, 'STABLE'),
        ('deduplication-format-contract-validator', 'Markdown-контракт дедупликации', 'Проверяет итоговый markdown: заголовок, раздел Группы дублей и таблицу решений.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Группы дублей","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"DEDUPLICATION_PAGE"}'::jsonb, 'STABLE')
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
    'deduplication-page',
    'Дедупликация',
    'Самостоятельный artifact-agent шаблон: выявляет дубли фрагментов, выбирает канонический вариант, фиксирует merge/link/review решения и валидирует покрытие без зависимости от окна "Декомпозиция".',
    'DEDUPLICATION_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "DEPENDENCY", "CONFIGURATION", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectDuplicateFragments": true,
        "preserveRepeatedMentions": true,
        "maxDuplicateRate": 0.08,
        "primaryArtifact": "DEDUPLICATION_PAGE"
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
WHERE contract.artifact_type = 'DEDUPLICATION_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'DEDUPLICATION_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Дедупликация',
    description = 'Самостоятельный artifact-agent шаблон: выявляет дубли фрагментов, выбирает канонический вариант, фиксирует merge/link/review решения и валидирует покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'DEDUPLICATION_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "DEPENDENCY", "CONFIGURATION", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectDuplicateFragments": true,
        "preserveRepeatedMentions": true,
        "maxDuplicateRate": 0.08,
        "primaryArtifact": "DEDUPLICATION_PAGE"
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
WHERE template.key = 'deduplication-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '2.5.0', 0),
        ('fragment-deduplication-specialist', '1.0.0', 10),
        ('deduplication-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('deduplication-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'deduplication-page'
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
        ('deduplication-required-fields-validator', 10),
        ('deduplication-contract-validator', 20),
        ('deduplication-source-coverage-validator', 30),
        ('deduplication-citation-coverage-validator', 40),
        ('deduplication-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'deduplication-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
