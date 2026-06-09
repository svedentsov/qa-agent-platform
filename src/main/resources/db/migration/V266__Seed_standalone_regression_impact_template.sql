-- Moves the "Регрессионное влияние" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'REGRESSION_IMPACT_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "impactedTests", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "impactedTests": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "testName", "impactType", "severity", "sourcePath", "sourceSnippet"],
            "properties": {
              "id": { "type": "string" },
              "testName": { "type": "string" },
              "impactedFragment": { "type": "string" },
              "impactType": {
                "type": "string",
                "enum": ["NEEDS_UPDATE", "NEEDS_ADDITION", "DEPRECATED", "RETEST", "NO_IMPACT"]
              },
              "impactReason": { "type": "string" },
              "severity": {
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
        "recommendations": { "type": "array" },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Регрессионное влияние: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Requirements",
        "summary": "Regression impact for Payment Requirements changes.",
        "impactedTests": [
          {
            "id": "RGI-001",
            "testName": "Payment audit regression",
            "impactedFragment": "Payment audit trail",
            "impactType": "NEEDS_ADDITION",
            "impactReason": "New audit trail requires regression coverage.",
            "severity": "HIGH",
            "recommendation": "Add audit trail regression scenario.",
            "sourcePath": "Payment Requirements",
            "sourceSnippet": "Regression impact: impacted test Payment audit regression; impacted fragment Payment audit trail; impactType NEEDS_ADDITION; severity HIGH.",
            "confidence": 0.9,
            "sourceCitationIds": []
          }
        ],
        "recommendations": ["Review high severity impacts before publishing."],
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
        ('regression-impact-analyst', 'Регрессионное влияние', 'Определяет, какие черновики и существующие тест-кейсы затронуты изменением фрагмента без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["impactedTests","recommendations","openQuestions"]}'::jsonb, '{"patchFields":["impactedTests","recommendations","openQuestions"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('regression-impact-normalizer', 'Нормализация регрессионного влияния', 'Нормализует RGI-id, impactType, severity, recommendations и confidence 0..1.', 'FORMATION', '{"requires":["impactedTests.testName","impactedTests.impactType"]}'::jsonb, '{"patchFields":["impactedTests.id","impactedTests.impactType","impactedTests.severity","impactedTests.confidence"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('regression-impact-coverage-planner', 'План покрытия регрессионного влияния', 'Определяет, какие тесты нужно обновить, добавить, пометить устаревшими или прогнать повторно по измененным фрагментам.', 'DOMAIN_RULE', '{"requires":["impactedTests.impactType","impactedTests.impactReason"]}'::jsonb, '{"patchFields":["impactedTests.recommendation","recommendations"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('regression-impact-markdown-writer', 'Markdown-страница регрессионного влияния', 'Формирует markdown-отчет регрессионного влияния с таблицей затронутых тестов, рекомендациями, открытыми вопросами и источниками.', 'FORMATTING', '{"requires":["documentTitle","impactedTests"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('regression-impact-analyst', 'Регрессионное влияние', 'Определяет, какие черновики и существующие тест-кейсы затронуты изменением фрагмента без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["impactedTests","recommendations","openQuestions"]}'::jsonb, '{"patchFields":["impactedTests","recommendations","openQuestions"]}'::jsonb, 'STABLE'),
        ('regression-impact-normalizer', 'Нормализация регрессионного влияния', 'Нормализует RGI-id, impactType, severity, recommendations и confidence 0..1.', 'FORMATION', '{"requires":["impactedTests.testName","impactedTests.impactType"]}'::jsonb, '{"patchFields":["impactedTests.id","impactedTests.impactType","impactedTests.severity","impactedTests.confidence"]}'::jsonb, 'STABLE'),
        ('regression-impact-coverage-planner', 'План покрытия регрессионного влияния', 'Определяет, какие тесты нужно обновить, добавить, пометить устаревшими или прогнать повторно по измененным фрагментам.', 'DOMAIN_RULE', '{"requires":["impactedTests.impactType","impactedTests.impactReason"]}'::jsonb, '{"patchFields":["impactedTests.recommendation","recommendations"]}'::jsonb, 'STABLE'),
        ('regression-impact-markdown-writer', 'Markdown-страница регрессионного влияния', 'Формирует markdown-отчет регрессионного влияния с таблицей затронутых тестов, рекомендациями, открытыми вопросами и источниками.', 'FORMATTING', '{"requires":["documentTitle","impactedTests"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '3.4.0',
            $$Разбери исходную страницу как источник для standalone артефакта "Регрессионное влияние". Сохраняй заголовки, измененные фрагменты, упоминания черновиков, существующих тест-кейсов, ретеста, устаревания и sourcePath/sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для REGRESSION_IMPACT_PAGE.$$,
            $$[{"input":{"title":"Payment Requirements","content":"Regression impact: impacted test Payment audit regression; impacted fragment Payment audit trail; impactType NEEDS_ADDITION; severity HIGH."},"output":{"sourceSignals":["Payment audit regression","Payment audit trail","NEEDS_ADDITION"]}}]$$::jsonb,
            $$[{"name":"сохраняет сигналы регрессионного влияния","assertions":["impacted test не теряется","impacted fragment не теряется","impactType не теряется"]}]$$::jsonb,
            'Standalone document structure skill version for regression impact artifacts.',
            'STABLE'
        ),
        (
            'regression-impact-analyst',
            '1.0.0',
            $$Определи, какие черновики или существующие тест-кейсы затронуты изменениями фрагментов, и верни REGRESSION_IMPACT_PAGE: impactedTests[], recommendations[] и openQuestions[]. Не придумывай тесты, если источник не содержит затронутого теста, фрагмента или явного сигнала ретеста.$$,
            $$[{"input":{"content":"Regression impact: impacted test Payment audit regression; impacted fragment Payment audit trail; impactType NEEDS_ADDITION."},"output":{"impactedTests":[{"testName":"Payment audit regression","impactedFragment":"Payment audit trail","impactType":"NEEDS_ADDITION"}]}}]$$::jsonb,
            $$[{"name":"строит регрессионное влияние","assertions":["impactedTests[] заполнены","impactType нормализован","recommendation есть для HIGH"]}]$$::jsonb,
            'Initial standalone regression impact analyst skill.',
            'STABLE'
        ),
        (
            'regression-impact-normalizer',
            '1.0.0',
            $$Нормализуй impactedTests: id должен идти как RGI-001, RGI-002; impactType выбирай из NEEDS_UPDATE, NEEDS_ADDITION, DEPRECATED, RETEST, NO_IMPACT; severity выбирай из CRITICAL, HIGH, MEDIUM, LOW, NONE; confidence держи в диапазоне 0..1.$$,
            $$[{"input":{"impactedTests":[{"testName":"Payment audit regression","impactType":"add","severity":"high"}]},"output":{"impactedTests":[{"id":"RGI-001","impactType":"NEEDS_ADDITION","severity":"HIGH"}]}}]$$::jsonb,
            $$[{"name":"нормализует impactedTests","assertions":["id заполнен","impactType из enum","severity из enum"]}]$$::jsonb,
            'Initial standalone regression impact normalizer skill.',
            'STABLE'
        ),
        (
            'regression-impact-coverage-planner',
            '1.0.0',
            $$Для каждого impactedTests[] предложи короткую recommendation: что обновить, добавить, пометить устаревшим или прогнать повторно. CRITICAL/HIGH используй для регрессионных, пользовательских, data/security/contract/integration/release рисков.$$,
            $$[{"input":{"impactedTests":[{"testName":"Payment audit regression","impactType":"NEEDS_ADDITION","severity":"HIGH"}]},"output":{"impactedTests":[{"recommendation":"Add audit trail regression scenario."}],"recommendations":["Review high severity impacts before publishing."]}}]$$::jsonb,
            $$[{"name":"планирует покрытие","assertions":["recommendation заполнена","HIGH имеет конкретное действие","recommendations отражают риск"]}]$$::jsonb,
            'Initial standalone regression impact coverage planner skill.',
            'STABLE'
        ),
        (
            'regression-impact-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу регрессионного влияния. Используй заголовок "# Регрессионное влияние: {documentTitle}", разделы "## Сводка", "## Затронутые тесты", "## Рекомендации", "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payment Requirements","impactedTests":[{"id":"RGI-001","testName":"Payment audit regression","impactedFragment":"Payment audit trail","impactType":"NEEDS_ADDITION","severity":"HIGH"}]},"output":"# Регрессионное влияние: Payment Requirements\n\n## Затронутые тесты\n\n| ID | Тест | Фрагмент | Тип влияния |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть таблица затронутых тестов","каждый impactedTests[] выведен","есть источники"]}]$$::jsonb,
            'Initial standalone regression impact markdown writer skill.',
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
        ('regression-impact-required-fields-validator', 'Обязательные поля регрессионного влияния', 'Проверяет documentTitle, impactedTests, testName, impactType, sourcePath и sourceSnippet.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","impactedTests","impactedTests[].testName","impactedTests[].impactType","impactedTests[].sourcePath","impactedTests[].sourceSnippet"]}'::jsonb, '{"artifactType":"REGRESSION_IMPACT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('regression-impact-contract-validator', 'Контракт регрессионного влияния', 'Проверяет уникальность impactedTests, enum impactType/severity и confidence 0..1.', 'CONSISTENCY', 'HIGH', TRUE, '{"impactTypes":["NEEDS_UPDATE","NEEDS_ADDITION","DEPRECATED","RETEST","NO_IMPACT"],"severities":["CRITICAL","HIGH","MEDIUM","LOW","NONE"],"confidenceRange":[0,1]}'::jsonb, '{"artifactType":"REGRESSION_IMPACT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('regression-impact-source-coverage-validator', 'Покрытие исходного регрессионного влияния', 'Проверяет, что явные impacted test, impacted fragment, retest и update/add signals из источника перенесены в impactedTests.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["impacted test","affected test","impacted fragment","needs update","needs addition","retest","deprecated"],"requiredPayloadPath":"impactedTests"}'::jsonb, '{"artifactType":"REGRESSION_IMPACT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('regression-impact-citation-coverage-validator', 'Покрытие источниками регрессионного влияния', 'Проверяет field-level citations для documentTitle, testName, impactedFragment, impactType, impactReason, severity, recommendation, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","impactedTests[].testName","impactedTests[].impactedFragment","impactedTests[].impactType","impactedTests[].impactReason","impactedTests[].severity","impactedTests[].recommendation","impactedTests[].sourcePath","impactedTests[].sourceSnippet"]}'::jsonb, '{"artifactType":"REGRESSION_IMPACT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('regression-impact-format-contract-validator', 'Markdown-контракт регрессионного влияния', 'Проверяет итоговый markdown: заголовок, таблицу затронутых тестов, рекомендации, открытые вопросы и источники.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Затронутые тесты","Рекомендации","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"REGRESSION_IMPACT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('regression-impact-required-fields-validator', 'Обязательные поля регрессионного влияния', 'Проверяет documentTitle, impactedTests, testName, impactType, sourcePath и sourceSnippet.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","impactedTests","impactedTests[].testName","impactedTests[].impactType","impactedTests[].sourcePath","impactedTests[].sourceSnippet"]}'::jsonb, '{"artifactType":"REGRESSION_IMPACT_PAGE"}'::jsonb, 'STABLE'),
        ('regression-impact-contract-validator', 'Контракт регрессионного влияния', 'Проверяет уникальность impactedTests, enum impactType/severity и confidence 0..1.', 'CONSISTENCY', 'HIGH', TRUE, '{"impactTypes":["NEEDS_UPDATE","NEEDS_ADDITION","DEPRECATED","RETEST","NO_IMPACT"],"severities":["CRITICAL","HIGH","MEDIUM","LOW","NONE"],"confidenceRange":[0,1]}'::jsonb, '{"artifactType":"REGRESSION_IMPACT_PAGE"}'::jsonb, 'STABLE'),
        ('regression-impact-source-coverage-validator', 'Покрытие исходного регрессионного влияния', 'Проверяет, что явные impacted test, impacted fragment, retest и update/add signals из источника перенесены в impactedTests.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["impacted test","affected test","impacted fragment","needs update","needs addition","retest","deprecated"],"requiredPayloadPath":"impactedTests"}'::jsonb, '{"artifactType":"REGRESSION_IMPACT_PAGE"}'::jsonb, 'STABLE'),
        ('regression-impact-citation-coverage-validator', 'Покрытие источниками регрессионного влияния', 'Проверяет field-level citations для documentTitle, testName, impactedFragment, impactType, impactReason, severity, recommendation, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","impactedTests[].testName","impactedTests[].impactedFragment","impactedTests[].impactType","impactedTests[].impactReason","impactedTests[].severity","impactedTests[].recommendation","impactedTests[].sourcePath","impactedTests[].sourceSnippet"]}'::jsonb, '{"artifactType":"REGRESSION_IMPACT_PAGE"}'::jsonb, 'STABLE'),
        ('regression-impact-format-contract-validator', 'Markdown-контракт регрессионного влияния', 'Проверяет итоговый markdown: заголовок, таблицу затронутых тестов, рекомендации, открытые вопросы и источники.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Затронутые тесты","Рекомендации","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"REGRESSION_IMPACT_PAGE"}'::jsonb, 'STABLE')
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
    'regression-impact-page',
    'Регрессионное влияние',
    'Самостоятельный artifact-agent шаблон: определяет, какие черновики и существующие тест-кейсы затронуты изменениями фрагментов без зависимости от окна "Декомпозиция".',
    'REGRESSION_IMPACT_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "TEST_DATA", "RISK", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectRegressionImpact": true,
        "preserveImpactedTests": true,
        "preserveChangedFragments": true,
        "preserveTestCaseReferences": true,
        "primaryArtifact": "REGRESSION_IMPACT_PAGE"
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
WHERE contract.artifact_type = 'REGRESSION_IMPACT_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'REGRESSION_IMPACT_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Регрессионное влияние',
    description = 'Самостоятельный artifact-agent шаблон: определяет, какие черновики и существующие тест-кейсы затронуты изменениями фрагментов без зависимости от окна "Декомпозиция".',
    artifact_type = 'REGRESSION_IMPACT_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "TEST_DATA", "RISK", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectRegressionImpact": true,
        "preserveImpactedTests": true,
        "preserveChangedFragments": true,
        "preserveTestCaseReferences": true,
        "primaryArtifact": "REGRESSION_IMPACT_PAGE"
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
WHERE template.key = 'regression-impact-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '3.4.0', 0),
        ('regression-impact-analyst', '1.0.0', 10),
        ('regression-impact-normalizer', '1.0.0', 20),
        ('regression-impact-coverage-planner', '1.0.0', 30),
        ('source-citation-builder', '1.0.0', 40),
        ('regression-impact-markdown-writer', '1.0.0', 50)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'regression-impact-page'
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
        ('regression-impact-required-fields-validator', 10),
        ('regression-impact-contract-validator', 20),
        ('regression-impact-source-coverage-validator', 30),
        ('regression-impact-citation-coverage-validator', 40),
        ('regression-impact-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'regression-impact-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
