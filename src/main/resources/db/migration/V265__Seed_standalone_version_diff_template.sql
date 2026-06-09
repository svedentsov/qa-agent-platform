-- Moves the "Diff версий" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'VERSION_DIFF_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "comparedVersions", "diffItems", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "comparedVersions": {
          "type": "object",
          "required": ["baseVersion", "targetVersion"],
          "properties": {
            "baseVersion": { "type": "string" },
            "targetVersion": { "type": "string" },
            "comparisonScope": { "type": "string" },
            "sourcePath": { "type": "string" },
            "sourceSnippet": { "type": "string" },
            "sourceCitationIds": { "type": "array" }
          }
        },
        "diffItems": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "fragmentTitle", "changeType", "riskLevel", "sourcePath", "sourceSnippet"],
            "properties": {
              "id": { "type": "string" },
              "fragmentTitle": { "type": "string" },
              "changeType": {
                "type": "string",
                "enum": ["ADDED", "REMOVED", "MODIFIED", "MOVED", "SPLIT", "MERGED", "UNCHANGED"]
              },
              "previousValue": { "type": "string" },
              "currentValue": { "type": "string" },
              "impact": { "type": "string" },
              "riskLevel": {
                "type": "string",
                "enum": ["CRITICAL", "HIGH", "MEDIUM", "LOW", "NONE"]
              },
              "recommendation": { "type": "string" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "confidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "riskSummary": { "type": "array" },
        "recommendations": { "type": "array" },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Diff версий: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Requirements",
        "summary": "Diff between decomposition versions v1 and v2.",
        "comparedVersions": {
          "baseVersion": "v1",
          "targetVersion": "v2",
          "comparisonScope": "Payment decomposition",
          "sourcePath": "Payment Requirements",
          "sourceSnippet": "Version diff Payment Requirements: baseVersion v1; targetVersion v2; added fragment Payment audit trail; removed fragment Legacy retry rule; modified fragment Rollback wording; riskLevel HIGH.",
          "sourceCitationIds": []
        },
        "diffItems": [
          {
            "id": "VDF-001",
            "fragmentTitle": "Payment audit trail",
            "changeType": "ADDED",
            "previousValue": "",
            "currentValue": "Audit trail fragment added for payment events.",
            "impact": "Requires new traceability and test coverage.",
            "riskLevel": "HIGH",
            "recommendation": "Add regression tests for audit trail visibility.",
            "sourcePath": "Payment Requirements",
            "sourceSnippet": "Version diff Payment Requirements: baseVersion v1; targetVersion v2; added fragment Payment audit trail; removed fragment Legacy retry rule; modified fragment Rollback wording; riskLevel HIGH.",
            "confidence": 0.9,
            "sourceCitationIds": []
          }
        ],
        "riskSummary": ["New audit trail fragment changes coverage scope."],
        "recommendations": ["Review high-risk changes before publishing."],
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
        ('version-diff-analyst', 'Diff версий', 'Сравнивает версии декомпозиции и объясняет добавленные, удаленные, измененные и рискованные фрагменты без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["comparedVersions","diffItems","riskSummary","recommendations","openQuestions"]}'::jsonb, '{"patchFields":["comparedVersions","diffItems","riskSummary","recommendations"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('version-diff-normalizer', 'Нормализация diff версий', 'Нормализует VDF-id, changeType, previousValue/currentValue, riskLevel, recommendations и confidence 0..1.', 'FORMATION', '{"requires":["comparedVersions.baseVersion","comparedVersions.targetVersion","diffItems.fragmentTitle"]}'::jsonb, '{"patchFields":["diffItems.id","diffItems.changeType","diffItems.riskLevel","diffItems.confidence"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('version-diff-risk-assessor', 'Оценка рисков diff версий', 'Оценивает риск и влияние добавленных, удаленных, измененных, перемещенных, разделенных и объединенных фрагментов.', 'DOMAIN_RULE', '{"requires":["diffItems.changeType","diffItems.impact"]}'::jsonb, '{"patchFields":["diffItems.riskLevel","diffItems.recommendation","riskSummary"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('version-diff-markdown-writer', 'Markdown-страница diff версий', 'Формирует markdown-отчет diff версий с сравниваемыми версиями, таблицей изменений, рискованными изменениями, рекомендациями и источниками.', 'FORMATTING', '{"requires":["documentTitle","comparedVersions","diffItems"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('version-diff-analyst', 'Diff версий', 'Сравнивает версии декомпозиции и объясняет добавленные, удаленные, измененные и рискованные фрагменты без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["comparedVersions","diffItems","riskSummary","recommendations","openQuestions"]}'::jsonb, '{"patchFields":["comparedVersions","diffItems","riskSummary","recommendations"]}'::jsonb, 'STABLE'),
        ('version-diff-normalizer', 'Нормализация diff версий', 'Нормализует VDF-id, changeType, previousValue/currentValue, riskLevel, recommendations и confidence 0..1.', 'FORMATION', '{"requires":["comparedVersions.baseVersion","comparedVersions.targetVersion","diffItems.fragmentTitle"]}'::jsonb, '{"patchFields":["diffItems.id","diffItems.changeType","diffItems.riskLevel","diffItems.confidence"]}'::jsonb, 'STABLE'),
        ('version-diff-risk-assessor', 'Оценка рисков diff версий', 'Оценивает риск и влияние добавленных, удаленных, измененных, перемещенных, разделенных и объединенных фрагментов.', 'DOMAIN_RULE', '{"requires":["diffItems.changeType","diffItems.impact"]}'::jsonb, '{"patchFields":["diffItems.riskLevel","diffItems.recommendation","riskSummary"]}'::jsonb, 'STABLE'),
        ('version-diff-markdown-writer', 'Markdown-страница diff версий', 'Формирует markdown-отчет diff версий с сравниваемыми версиями, таблицей изменений, рискованными изменениями, рекомендациями и источниками.', 'FORMATTING', '{"requires":["documentTitle","comparedVersions","diffItems"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '3.3.0',
            $$Разбери исходную страницу как источник для standalone артефакта "Diff версий". Сохраняй baseVersion, targetVersion, область сравнения, добавленные, удаленные, измененные, перемещенные, разделенные, объединенные и рискованные фрагменты, sourcePath и sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для VERSION_DIFF_PAGE.$$,
            $$[{"input":{"title":"Payment Requirements","content":"Version diff Payment Requirements: baseVersion v1; targetVersion v2; added fragment Payment audit trail; removed fragment Legacy retry rule; modified fragment Rollback wording; riskLevel HIGH."},"output":{"sourceSignals":["baseVersion v1","targetVersion v2","added Payment audit trail","removed Legacy retry rule","modified Rollback wording"]}}]$$::jsonb,
            $$[{"name":"сохраняет сигналы diff версий","assertions":["baseVersion не теряется","targetVersion не теряется","added/removed/modified fragments не теряются"]}]$$::jsonb,
            'Standalone document structure skill version for version diff artifacts.',
            'STABLE'
        ),
        (
            'version-diff-analyst',
            '1.0.0',
            $$Сравни версии декомпозиции и верни VERSION_DIFF_PAGE: comparedVersions, diffItems[], riskSummary[], recommendations[] и openQuestions[]. Объясняй добавленные, удаленные, измененные и рискованные фрагменты. Не придумывай изменения, если источник не содержит сигнала сравнения.$$,
            $$[{"input":{"content":"baseVersion v1; targetVersion v2; added fragment Payment audit trail; removed fragment Legacy retry rule."},"output":{"comparedVersions":{"baseVersion":"v1","targetVersion":"v2"},"diffItems":[{"fragmentTitle":"Payment audit trail","changeType":"ADDED"},{"fragmentTitle":"Legacy retry rule","changeType":"REMOVED"}]}}]$$::jsonb,
            $$[{"name":"строит diff версий","assertions":["comparedVersions заполнены","diffItems[] заполнены","changeType нормализован"]}]$$::jsonb,
            'Initial standalone version diff analyst skill.',
            'STABLE'
        ),
        (
            'version-diff-normalizer',
            '1.0.0',
            $$Нормализуй diffItems: id должен идти как VDF-001, VDF-002; changeType выбирай из ADDED, REMOVED, MODIFIED, MOVED, SPLIT, MERGED, UNCHANGED; riskLevel выбирай из CRITICAL, HIGH, MEDIUM, LOW, NONE; confidence держи в диапазоне 0..1.$$,
            $$[{"input":{"diffItems":[{"fragmentTitle":"Payment audit trail","changeType":"added","risk":"high"}]},"output":{"diffItems":[{"id":"VDF-001","changeType":"ADDED","riskLevel":"HIGH"}]}}]$$::jsonb,
            $$[{"name":"нормализует diff","assertions":["id заполнен","changeType из enum","riskLevel из enum"]}]$$::jsonb,
            'Initial standalone version diff normalizer skill.',
            'STABLE'
        ),
        (
            'version-diff-risk-assessor',
            '1.0.0',
            $$Оцени риск каждого diffItems[] по changeType и impact. HIGH/CRITICAL используй для изменений, влияющих на данные, безопасность, контракт, регрессию или покрытие. Для каждого рискованного изменения дай recommendation и добавь краткий riskSummary.$$,
            $$[{"input":{"diffItems":[{"fragmentTitle":"Payment audit trail","changeType":"ADDED","impact":"Requires new traceability coverage."}]},"output":{"diffItems":[{"riskLevel":"HIGH","recommendation":"Add regression tests for audit trail visibility."}],"riskSummary":["New traceability scope requires coverage."]}}]$$::jsonb,
            $$[{"name":"оценивает риск diff","assertions":["riskLevel заполнен","recommendation заполнена для HIGH","riskSummary отражает риск"]}]$$::jsonb,
            'Initial standalone version diff risk assessor skill.',
            'STABLE'
        ),
        (
            'version-diff-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу diff версий. Используй заголовок "# Diff версий: {documentTitle}", разделы "## Сводка", "## Сравниваемые версии", "## Изменения фрагментов", "## Рискованные изменения", "## Рекомендации", "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payment Requirements","comparedVersions":{"baseVersion":"v1","targetVersion":"v2"},"diffItems":[{"id":"VDF-001","fragmentTitle":"Payment audit trail","changeType":"ADDED","riskLevel":"HIGH"}]},"output":"# Diff версий: Payment Requirements\n\n## Сравниваемые версии\n\n- Базовая версия: v1\n\n## Изменения фрагментов\n\n| ID | Фрагмент | Тип изменения |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть сравниваемые версии","есть таблица изменений","каждый diffItems[] выведен"]}]$$::jsonb,
            'Initial standalone version diff markdown writer skill.',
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
        ('version-diff-required-fields-validator', 'Обязательные поля diff версий', 'Проверяет documentTitle, comparedVersions.baseVersion, comparedVersions.targetVersion, diffItems, fragmentTitle, changeType, sourcePath и sourceSnippet.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","comparedVersions.baseVersion","comparedVersions.targetVersion","diffItems","diffItems[].fragmentTitle","diffItems[].changeType","diffItems[].sourcePath","diffItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"VERSION_DIFF_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('version-diff-contract-validator', 'Контракт diff версий', 'Проверяет уникальность diffItems, enum changeType/riskLevel, разные версии и confidence 0..1.', 'CONSISTENCY', 'HIGH', TRUE, '{"changeTypes":["ADDED","REMOVED","MODIFIED","MOVED","SPLIT","MERGED","UNCHANGED"],"riskLevels":["CRITICAL","HIGH","MEDIUM","LOW","NONE"],"confidenceRange":[0,1]}'::jsonb, '{"artifactType":"VERSION_DIFF_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('version-diff-source-coverage-validator', 'Покрытие исходного diff версий', 'Проверяет, что явные baseVersion/targetVersion/added/removed/modified signals из источника перенесены в comparedVersions и diffItems.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["baseVersion","targetVersion","added fragment","removed fragment","modified fragment","risky fragment"],"requiredPayloadPath":"diffItems"}'::jsonb, '{"artifactType":"VERSION_DIFF_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('version-diff-citation-coverage-validator', 'Покрытие источниками diff версий', 'Проверяет field-level citations для comparedVersions, fragmentTitle, changeType, previousValue/currentValue, riskLevel, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","comparedVersions.baseVersion","comparedVersions.targetVersion","diffItems[].fragmentTitle","diffItems[].changeType","diffItems[].previousValue","diffItems[].currentValue","diffItems[].riskLevel","diffItems[].sourcePath","diffItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"VERSION_DIFF_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('version-diff-format-contract-validator', 'Markdown-контракт diff версий', 'Проверяет итоговый markdown: заголовок, сравниваемые версии, таблицу изменений, рискованные изменения и источники.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Сравниваемые версии","Изменения фрагментов","Рискованные изменения","Рекомендации","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"VERSION_DIFF_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('version-diff-required-fields-validator', 'Обязательные поля diff версий', 'Проверяет documentTitle, comparedVersions.baseVersion, comparedVersions.targetVersion, diffItems, fragmentTitle, changeType, sourcePath и sourceSnippet.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","comparedVersions.baseVersion","comparedVersions.targetVersion","diffItems","diffItems[].fragmentTitle","diffItems[].changeType","diffItems[].sourcePath","diffItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"VERSION_DIFF_PAGE"}'::jsonb, 'STABLE'),
        ('version-diff-contract-validator', 'Контракт diff версий', 'Проверяет уникальность diffItems, enum changeType/riskLevel, разные версии и confidence 0..1.', 'CONSISTENCY', 'HIGH', TRUE, '{"changeTypes":["ADDED","REMOVED","MODIFIED","MOVED","SPLIT","MERGED","UNCHANGED"],"riskLevels":["CRITICAL","HIGH","MEDIUM","LOW","NONE"],"confidenceRange":[0,1]}'::jsonb, '{"artifactType":"VERSION_DIFF_PAGE"}'::jsonb, 'STABLE'),
        ('version-diff-source-coverage-validator', 'Покрытие исходного diff версий', 'Проверяет, что явные baseVersion/targetVersion/added/removed/modified signals из источника перенесены в comparedVersions и diffItems.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["baseVersion","targetVersion","added fragment","removed fragment","modified fragment","risky fragment"],"requiredPayloadPath":"diffItems"}'::jsonb, '{"artifactType":"VERSION_DIFF_PAGE"}'::jsonb, 'STABLE'),
        ('version-diff-citation-coverage-validator', 'Покрытие источниками diff версий', 'Проверяет field-level citations для comparedVersions, fragmentTitle, changeType, previousValue/currentValue, riskLevel, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","comparedVersions.baseVersion","comparedVersions.targetVersion","diffItems[].fragmentTitle","diffItems[].changeType","diffItems[].previousValue","diffItems[].currentValue","diffItems[].riskLevel","diffItems[].sourcePath","diffItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"VERSION_DIFF_PAGE"}'::jsonb, 'STABLE'),
        ('version-diff-format-contract-validator', 'Markdown-контракт diff версий', 'Проверяет итоговый markdown: заголовок, сравниваемые версии, таблицу изменений, рискованные изменения и источники.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Сравниваемые версии","Изменения фрагментов","Рискованные изменения","Рекомендации","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"VERSION_DIFF_PAGE"}'::jsonb, 'STABLE')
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
    'version-diff-page',
    'Diff версий',
    'Самостоятельный artifact-agent шаблон: сравнивает версии декомпозиции и объясняет добавленные, удаленные, измененные и рискованные фрагменты без зависимости от окна "Декомпозиция".',
    'VERSION_DIFF_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "TEST_DATA", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "compareVersions": true,
        "extractAddedRemovedModified": true,
        "assessRiskyChanges": true,
        "primaryArtifact": "VERSION_DIFF_PAGE"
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
WHERE contract.artifact_type = 'VERSION_DIFF_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'VERSION_DIFF_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Diff версий',
    description = 'Самостоятельный artifact-agent шаблон: сравнивает версии декомпозиции и объясняет добавленные, удаленные, измененные и рискованные фрагменты без зависимости от окна "Декомпозиция".',
    artifact_type = 'VERSION_DIFF_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "TEST_DATA", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "compareVersions": true,
        "extractAddedRemovedModified": true,
        "assessRiskyChanges": true,
        "primaryArtifact": "VERSION_DIFF_PAGE"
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
WHERE template.key = 'version-diff-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '3.3.0', 0),
        ('version-diff-analyst', '1.0.0', 10),
        ('version-diff-normalizer', '1.0.0', 20),
        ('version-diff-risk-assessor', '1.0.0', 30),
        ('source-citation-builder', '1.0.0', 40),
        ('version-diff-markdown-writer', '1.0.0', 50)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'version-diff-page'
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
        ('version-diff-required-fields-validator', 10),
        ('version-diff-contract-validator', 20),
        ('version-diff-source-coverage-validator', 30),
        ('version-diff-citation-coverage-validator', 40),
        ('version-diff-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'version-diff-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
