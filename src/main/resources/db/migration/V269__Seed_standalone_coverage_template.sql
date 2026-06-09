-- Moves the "Coverage" decomposition specialist into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'COVERAGE_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "coverageItems", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "coverageItems": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "target", "targetType", "coverageTypes", "priority", "riskLevel", "sourcePath", "sourceSnippet"],
            "properties": {
              "id": { "type": "string" },
              "target": { "type": "string" },
              "targetType": {
                "type": "string",
                "enum": ["REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API", "INTEGRATION", "DATA", "CONFIGURATION", "EVENT", "RISK", "UI", "OTHER"]
              },
              "coverageTypes": {
                "type": "array",
                "items": {
                  "type": "string",
                  "enum": ["FUNCTIONAL", "POSITIVE", "NEGATIVE", "BOUNDARY", "API", "INTEGRATION", "REGRESSION", "SECURITY", "DATA", "PERFORMANCE", "USABILITY", "OTHER"]
                }
              },
              "priority": {
                "type": "string",
                "enum": ["CRITICAL", "HIGH", "MEDIUM", "LOW", "OPTIONAL"]
              },
              "riskLevel": {
                "type": "string",
                "enum": ["CRITICAL", "HIGH", "MEDIUM", "LOW", "NONE"]
              },
              "testFocus": { "type": "string" },
              "positiveScenarios": { "type": "array" },
              "negativeScenarios": { "type": "array" },
              "boundaryScenarios": { "type": "array" },
              "automationNotes": { "type": "array" },
              "coverageGaps": { "type": "array" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "confidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "coverageSummary": { "type": "array" },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Покрытие: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Requirements",
        "summary": "Coverage plan for payment requirements.",
        "coverageItems": [
          {
            "id": "COV-001",
            "target": "Payment rollback preserves audit trail",
            "targetType": "REQUIREMENT",
            "coverageTypes": ["POSITIVE", "NEGATIVE", "REGRESSION", "DATA"],
            "priority": "HIGH",
            "riskLevel": "HIGH",
            "testFocus": "Verify rollback leaves audit records intact.",
            "positiveScenarios": ["Successful rollback keeps audit trail."],
            "negativeScenarios": ["Rollback failure does not delete audit trail."],
            "boundaryScenarios": ["Rollback after partial authorization."],
            "automationNotes": ["Automate as regression API test."],
            "coverageGaps": [],
            "sourcePath": "Payment Requirements / Rollback",
            "sourceSnippet": "Rollback must preserve the audit trail.",
            "confidence": 0.9,
            "sourceCitationIds": []
          }
        ],
        "coverageSummary": ["High-risk data preservation requirement has regression coverage."],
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
        ('coverage-planner', 'Покрытие', 'Строит standalone матрицу тестового покрытия по требованиям, правилам, процессам, API, данным, интеграциям, регрессии и рискам без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["coverageItems","coverageSummary","openQuestions"]}'::jsonb, '{"patchFields":["coverageItems","coverageSummary","openQuestions"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('coverage-normalizer', 'Нормализация покрытия', 'Нормализует targetType, coverageTypes, priority, riskLevel, confidence и идентификаторы coverageItems.', 'FORMATION', '{"requires":["coverageItems.target","coverageItems.coverageTypes"]}'::jsonb, '{"patchFields":["coverageItems.id","coverageItems.targetType","coverageItems.coverageTypes","coverageItems.priority","coverageItems.riskLevel","coverageItems.confidence"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('coverage-gap-analyzer', 'Анализ пробелов покрытия', 'Выявляет coverageGaps, testFocus, positive/negative/boundary scenarios и automationNotes для каждой цели покрытия.', 'DOMAIN_RULE', '{"requires":["coverageItems.target","coverageItems.coverageTypes","coverageItems.priority"]}'::jsonb, '{"patchFields":["coverageItems.testFocus","coverageItems.positiveScenarios","coverageItems.negativeScenarios","coverageItems.boundaryScenarios","coverageItems.automationNotes","coverageItems.coverageGaps","coverageSummary"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('coverage-markdown-writer', 'Markdown-страница покрытия', 'Формирует markdown-страницу с матрицей покрытия, детализацией сценариев, пробелами, открытыми вопросами и источниками.', 'FORMATTING', '{"requires":["documentTitle","coverageItems"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('coverage-planner', 'Покрытие', 'Строит standalone матрицу тестового покрытия по требованиям, правилам, процессам, API, данным, интеграциям, регрессии и рискам без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["coverageItems","coverageSummary","openQuestions"]}'::jsonb, '{"patchFields":["coverageItems","coverageSummary","openQuestions"]}'::jsonb, 'STABLE'),
        ('coverage-normalizer', 'Нормализация покрытия', 'Нормализует targetType, coverageTypes, priority, riskLevel, confidence и идентификаторы coverageItems.', 'FORMATION', '{"requires":["coverageItems.target","coverageItems.coverageTypes"]}'::jsonb, '{"patchFields":["coverageItems.id","coverageItems.targetType","coverageItems.coverageTypes","coverageItems.priority","coverageItems.riskLevel","coverageItems.confidence"]}'::jsonb, 'STABLE'),
        ('coverage-gap-analyzer', 'Анализ пробелов покрытия', 'Выявляет coverageGaps, testFocus, positive/negative/boundary scenarios и automationNotes для каждой цели покрытия.', 'DOMAIN_RULE', '{"requires":["coverageItems.target","coverageItems.coverageTypes","coverageItems.priority"]}'::jsonb, '{"patchFields":["coverageItems.testFocus","coverageItems.positiveScenarios","coverageItems.negativeScenarios","coverageItems.boundaryScenarios","coverageItems.automationNotes","coverageItems.coverageGaps","coverageSummary"]}'::jsonb, 'STABLE'),
        ('coverage-markdown-writer', 'Markdown-страница покрытия', 'Формирует markdown-страницу с матрицей покрытия, детализацией сценариев, пробелами, открытыми вопросами и источниками.', 'FORMATTING', '{"requires":["documentTitle","coverageItems"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '3.7.0',
            $$Разбери исходную страницу как источник для standalone артефакта "Покрытие". Сохраняй заголовки, требования, бизнес-правила, workflow, API, контракты данных, конфигурации, события, риски, регрессионные сигналы, явные пробелы покрытия, positive/negative/boundary scenarios, automation notes, sourcePath и sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для COVERAGE_PAGE.$$,
            $$[{"input":{"title":"Payment Requirements","content":"Rollback must preserve audit trail. Coverage: regression, negative, data."},"output":{"sourceSignals":["rollback","audit trail","regression","negative","data coverage"]}}]$$::jsonb,
            $$[{"name":"сохраняет сигналы покрытия","assertions":["coverage signal не теряется","sourcePath/sourceSnippet сохраняются","requirements и risks доступны для coverageItems"]}]$$::jsonb,
            'Standalone document structure skill version for coverage artifacts.',
            'STABLE'
        ),
        (
            'coverage-planner',
            '1.0.0',
            $$Построй COVERAGE_PAGE: coverageItems[] и coverageSummary[]. Для каждой цели покрытия зафиксируй target, targetType, coverageTypes[], priority, riskLevel, testFocus, positiveScenarios[], negativeScenarios[], boundaryScenarios[], automationNotes[], coverageGaps[], sourcePath и sourceSnippet. Не придумывай покрытие без опоры на источник; неясные места выноси в openQuestions.$$,
            $$[{"input":{"content":"Rollback must preserve audit trail. Coverage: regression, negative, data."},"output":{"coverageItems":[{"target":"Rollback must preserve audit trail","targetType":"REQUIREMENT","coverageTypes":["REGRESSION","NEGATIVE","DATA"],"priority":"HIGH"}]}}]$$::jsonb,
            $$[{"name":"строит матрицу покрытия","assertions":["coverageItems[] заполнены","coverageTypes нормализованы","priority основан на риске источника"]}]$$::jsonb,
            'Initial standalone coverage planner skill.',
            'STABLE'
        ),
        (
            'coverage-normalizer',
            '1.0.0',
            $$Нормализуй coverageItems: id должен идти как COV-001, COV-002; targetType выбирай из REQUIREMENT, BUSINESS_RULE, WORKFLOW, API, INTEGRATION, DATA, CONFIGURATION, EVENT, RISK, UI, OTHER; coverageTypes выбирай из FUNCTIONAL, POSITIVE, NEGATIVE, BOUNDARY, API, INTEGRATION, REGRESSION, SECURITY, DATA, PERFORMANCE, USABILITY, OTHER; priority из CRITICAL, HIGH, MEDIUM, LOW, OPTIONAL; riskLevel из CRITICAL, HIGH, MEDIUM, LOW, NONE; confidence держи в диапазоне 0..1.$$,
            $$[{"input":{"coverageItems":[{"target":"Rollback audit","targetType":"requirement","coverageTypes":["regression","data"],"priority":"p1"}]},"output":{"coverageItems":[{"id":"COV-001","targetType":"REQUIREMENT","coverageTypes":["REGRESSION","DATA"],"priority":"HIGH"}]}}]$$::jsonb,
            $$[{"name":"нормализует coverageItems","assertions":["id заполнен","coverageTypes из enum","priority из enum","confidence 0..1"]}]$$::jsonb,
            'Initial standalone coverage normalizer skill.',
            'STABLE'
        ),
        (
            'coverage-gap-analyzer',
            '1.0.0',
            $$Для каждого coverageItems[] опиши testFocus, positiveScenarios[], negativeScenarios[], boundaryScenarios[], automationNotes[] и coverageGaps[]. Высокорисковые требования, API, данные, безопасность и интеграции должны получать HIGH/CRITICAL priority и явный фокус регрессионного/негативного покрытия. Пробелы должны быть короткими, проверяемыми и связанными с sourceSnippet.$$,
            $$[{"input":{"coverageItems":[{"target":"Rollback audit","coverageTypes":["REGRESSION","DATA"],"priority":"HIGH"}]},"output":{"coverageItems":[{"testFocus":"Verify audit trail after rollback.","coverageGaps":[]}]}}]$$::jsonb,
            $$[{"name":"выявляет пробелы покрытия","assertions":["testFocus заполнен","coverageGaps привязаны к источнику","high risk получает приоритетный фокус"]}]$$::jsonb,
            'Initial standalone coverage gap analyzer skill.',
            'STABLE'
        ),
        (
            'coverage-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу покрытия. Используй заголовок "# Покрытие: {documentTitle}", разделы "## Сводка", "## Матрица покрытия", детализацию по каждому COV-*, "## Сводка покрытия", "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload и включать каждый coverageItems[] пункт.$$,
            $$[{"input":{"documentTitle":"Payment Requirements","coverageItems":[{"id":"COV-001","target":"Rollback audit","targetType":"REQUIREMENT","coverageTypes":["REGRESSION","DATA"],"priority":"HIGH","riskLevel":"HIGH"}]},"output":"# Покрытие: Payment Requirements\n\n## Матрица покрытия\n\n| ID | Цель | Тип цели | Типы покрытия |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть матрица покрытия","каждый coverageItems[] выведен","есть источники"]}]$$::jsonb,
            'Initial standalone coverage markdown writer skill.',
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
        ('coverage-required-fields-validator', 'Обязательные поля покрытия', 'Проверяет documentTitle, coverageItems, target, coverageTypes, priority, sourcePath и sourceSnippet.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","coverageItems","coverageItems[].target","coverageItems[].coverageTypes","coverageItems[].priority","coverageItems[].sourcePath","coverageItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"COVERAGE_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('coverage-contract-validator', 'Контракт покрытия', 'Проверяет уникальность target, enum targetType/coverageTypes/priority/riskLevel и confidence 0..1.', 'CONSISTENCY', 'HIGH', TRUE, '{"targetTypes":["REQUIREMENT","BUSINESS_RULE","WORKFLOW","API","INTEGRATION","DATA","CONFIGURATION","EVENT","RISK","UI","OTHER"],"coverageTypes":["FUNCTIONAL","POSITIVE","NEGATIVE","BOUNDARY","API","INTEGRATION","REGRESSION","SECURITY","DATA","PERFORMANCE","USABILITY","OTHER"],"priorities":["CRITICAL","HIGH","MEDIUM","LOW","OPTIONAL"],"riskLevels":["CRITICAL","HIGH","MEDIUM","LOW","NONE"],"confidenceRange":[0,1]}'::jsonb, '{"artifactType":"COVERAGE_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('coverage-source-coverage-validator', 'Покрытие исходных сигналов', 'Проверяет, что явные coverage/gap/scenario/regression/security/API/integration/data сигналы источника перенесены в coverageItems.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["coverage","gap","scenario","positive","negative","boundary","api","integration","regression","security","data","performance"],"requiredPayloadPath":"coverageItems"}'::jsonb, '{"artifactType":"COVERAGE_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('coverage-citation-coverage-validator', 'Покрытие источниками', 'Проверяет field-level citations для documentTitle, target, targetType, coverageTypes, priority, riskLevel, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","coverageItems[].target","coverageItems[].targetType","coverageItems[].coverageTypes","coverageItems[].priority","coverageItems[].riskLevel","coverageItems[].sourcePath","coverageItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"COVERAGE_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('coverage-format-contract-validator', 'Markdown-контракт покрытия', 'Проверяет итоговый markdown: заголовок, матрицу покрытия, каждый coverageItems пункт, открытые вопросы и источники.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Матрица покрытия","Сводка покрытия","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"COVERAGE_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('coverage-required-fields-validator', 'Обязательные поля покрытия', 'Проверяет documentTitle, coverageItems, target, coverageTypes, priority, sourcePath и sourceSnippet.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","coverageItems","coverageItems[].target","coverageItems[].coverageTypes","coverageItems[].priority","coverageItems[].sourcePath","coverageItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"COVERAGE_PAGE"}'::jsonb, 'STABLE'),
        ('coverage-contract-validator', 'Контракт покрытия', 'Проверяет уникальность target, enum targetType/coverageTypes/priority/riskLevel и confidence 0..1.', 'CONSISTENCY', 'HIGH', TRUE, '{"targetTypes":["REQUIREMENT","BUSINESS_RULE","WORKFLOW","API","INTEGRATION","DATA","CONFIGURATION","EVENT","RISK","UI","OTHER"],"coverageTypes":["FUNCTIONAL","POSITIVE","NEGATIVE","BOUNDARY","API","INTEGRATION","REGRESSION","SECURITY","DATA","PERFORMANCE","USABILITY","OTHER"],"priorities":["CRITICAL","HIGH","MEDIUM","LOW","OPTIONAL"],"riskLevels":["CRITICAL","HIGH","MEDIUM","LOW","NONE"],"confidenceRange":[0,1]}'::jsonb, '{"artifactType":"COVERAGE_PAGE"}'::jsonb, 'STABLE'),
        ('coverage-source-coverage-validator', 'Покрытие исходных сигналов', 'Проверяет, что явные coverage/gap/scenario/regression/security/API/integration/data сигналы источника перенесены в coverageItems.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["coverage","gap","scenario","positive","negative","boundary","api","integration","regression","security","data","performance"],"requiredPayloadPath":"coverageItems"}'::jsonb, '{"artifactType":"COVERAGE_PAGE"}'::jsonb, 'STABLE'),
        ('coverage-citation-coverage-validator', 'Покрытие источниками', 'Проверяет field-level citations для documentTitle, target, targetType, coverageTypes, priority, riskLevel, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","coverageItems[].target","coverageItems[].targetType","coverageItems[].coverageTypes","coverageItems[].priority","coverageItems[].riskLevel","coverageItems[].sourcePath","coverageItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"COVERAGE_PAGE"}'::jsonb, 'STABLE'),
        ('coverage-format-contract-validator', 'Markdown-контракт покрытия', 'Проверяет итоговый markdown: заголовок, матрицу покрытия, каждый coverageItems пункт, открытые вопросы и источники.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Матрица покрытия","Сводка покрытия","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"COVERAGE_PAGE"}'::jsonb, 'STABLE')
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
    'coverage-page',
    'Покрытие',
    'Самостоятельный artifact-agent шаблон: строит матрицу тестового покрытия, сценарии, пробелы и источники без зависимости от окна "Декомпозиция".',
    'COVERAGE_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "EVENT", "TEST_DATA", "RISK"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectCoverageTargets": true,
        "preserveCoverageSignals": true,
        "preserveCoverageGaps": true,
        "preserveTestScenarios": true,
        "primaryArtifact": "COVERAGE_PAGE"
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
WHERE contract.artifact_type = 'COVERAGE_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'COVERAGE_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Покрытие',
    description = 'Самостоятельный artifact-agent шаблон: строит матрицу тестового покрытия, сценарии, пробелы и источники без зависимости от окна "Декомпозиция".',
    artifact_type = 'COVERAGE_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "EVENT", "TEST_DATA", "RISK"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectCoverageTargets": true,
        "preserveCoverageSignals": true,
        "preserveCoverageGaps": true,
        "preserveTestScenarios": true,
        "primaryArtifact": "COVERAGE_PAGE"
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
WHERE template.key = 'coverage-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '3.7.0', 0),
        ('coverage-planner', '1.0.0', 10),
        ('coverage-normalizer', '1.0.0', 20),
        ('coverage-gap-analyzer', '1.0.0', 30),
        ('source-citation-builder', '1.0.0', 40),
        ('coverage-markdown-writer', '1.0.0', 50)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'coverage-page'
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
        ('coverage-required-fields-validator', 10),
        ('coverage-contract-validator', 20),
        ('coverage-source-coverage-validator', 30),
        ('coverage-citation-coverage-validator', 40),
        ('coverage-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'coverage-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
