-- Moves the "Risk and priority" decomposition specialist into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'RISK_PRIORITY_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "riskPriorityItems", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "riskPriorityItems": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "statement", "riskArea", "riskLevel", "riskScore", "priority", "sourcePath", "sourceSnippet"],
            "properties": {
              "id": { "type": "string" },
              "subject": { "type": "string" },
              "statement": { "type": "string" },
              "riskArea": {
                "type": "string",
                "enum": ["USER_IMPACT", "INTEGRATION", "DATA_LOSS", "SECURITY", "OPERATIONS", "REGRESSION", "COMPLIANCE", "PERFORMANCE", "OTHER"]
              },
              "riskLevel": {
                "type": "string",
                "enum": ["CRITICAL", "HIGH", "MEDIUM", "LOW"]
              },
              "probability": {
                "type": "string",
                "enum": ["HIGH", "MEDIUM", "LOW", "UNKNOWN"]
              },
              "riskScore": { "type": "number", "minimum": 0, "maximum": 1 },
              "priority": {
                "type": "string",
                "enum": ["CRITICAL", "HIGH", "MEDIUM", "LOW", "OPTIONAL"]
              },
              "riskDrivers": { "type": "array" },
              "recommendedTestFocus": { "type": "array" },
              "priorityRationale": { "type": "string" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "confidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Risk and priority: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Requirements",
        "summary": "Risk and test priority assessment for payment requirements.",
        "riskPriorityItems": [
          {
            "id": "RISK-001",
            "subject": "Payment rollback",
            "statement": "Payment rollback must preserve the audit trail.",
            "riskArea": "DATA_LOSS",
            "riskLevel": "HIGH",
            "probability": "MEDIUM",
            "riskScore": 0.78,
            "priority": "HIGH",
            "riskDrivers": ["Audit data can be lost during rollback."],
            "recommendedTestFocus": ["Regression test for rollback audit trail preservation."],
            "priorityRationale": "Data loss risk makes this a high-priority test target.",
            "sourcePath": "Payment Requirements / Rollback",
            "sourceSnippet": "Risk: data loss during rollback; priority HIGH; audit trail must be preserved.",
            "confidence": 0.9,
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
        ('risk-priority-scorer', 'Риск и приоритет', 'Оценивает требования, правила и процессные риски по влиянию, вероятности и тестовому приоритету без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["riskPriorityItems","openQuestions"]}'::jsonb, '{"patchFields":["riskPriorityItems","openQuestions"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('risk-priority-normalizer', 'Нормализация риска и приоритета', 'Нормализует riskArea, riskLevel, probability, riskScore, priority и confidence для riskPriorityItems.', 'FORMATION', '{"requires":["riskPriorityItems.statement","riskPriorityItems.riskArea","riskPriorityItems.priority"]}'::jsonb, '{"patchFields":["riskPriorityItems.id","riskPriorityItems.riskArea","riskPriorityItems.riskLevel","riskPriorityItems.riskScore","riskPriorityItems.priority","riskPriorityItems.confidence"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('risk-priority-test-focus-planner', 'Фокус тестирования по рискам', 'Определяет recommendedTestFocus и priorityRationale для каждого рискованного требования, правила или процесса.', 'DOMAIN_RULE', '{"requires":["riskPriorityItems.riskArea","riskPriorityItems.riskLevel","riskPriorityItems.priority"]}'::jsonb, '{"patchFields":["riskPriorityItems.recommendedTestFocus","riskPriorityItems.priorityRationale","riskPriorityItems.riskDrivers"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('risk-priority-markdown-writer', 'Markdown-страница риска и приоритета', 'Формирует markdown-страницу с матрицей риска и приоритета, деталями по каждому пункту, открытыми вопросами и источниками.', 'FORMATTING', '{"requires":["documentTitle","riskPriorityItems"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('risk-priority-scorer', 'Риск и приоритет', 'Оценивает требования, правила и процессные риски по влиянию, вероятности и тестовому приоритету без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["riskPriorityItems","openQuestions"]}'::jsonb, '{"patchFields":["riskPriorityItems","openQuestions"]}'::jsonb, 'STABLE'),
        ('risk-priority-normalizer', 'Нормализация риска и приоритета', 'Нормализует riskArea, riskLevel, probability, riskScore, priority и confidence для riskPriorityItems.', 'FORMATION', '{"requires":["riskPriorityItems.statement","riskPriorityItems.riskArea","riskPriorityItems.priority"]}'::jsonb, '{"patchFields":["riskPriorityItems.id","riskPriorityItems.riskArea","riskPriorityItems.riskLevel","riskPriorityItems.riskScore","riskPriorityItems.priority","riskPriorityItems.confidence"]}'::jsonb, 'STABLE'),
        ('risk-priority-test-focus-planner', 'Фокус тестирования по рискам', 'Определяет recommendedTestFocus и priorityRationale для каждого рискованного требования, правила или процесса.', 'DOMAIN_RULE', '{"requires":["riskPriorityItems.riskArea","riskPriorityItems.riskLevel","riskPriorityItems.priority"]}'::jsonb, '{"patchFields":["riskPriorityItems.recommendedTestFocus","riskPriorityItems.priorityRationale","riskPriorityItems.riskDrivers"]}'::jsonb, 'STABLE'),
        ('risk-priority-markdown-writer', 'Markdown-страница риска и приоритета', 'Формирует markdown-страницу с матрицей риска и приоритета, деталями по каждому пункту, открытыми вопросами и источниками.', 'FORMATTING', '{"requires":["documentTitle","riskPriorityItems"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '3.6.0',
            $$Разбери исходную страницу как источник для standalone артефакта "Риск и приоритет". Сохраняй заголовки, требования, правила, процессы, API/данные/интеграции, явные упоминания риска, вероятности, влияния, приоритета, регрессии, безопасности, потери данных и sourcePath/sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для RISK_PRIORITY_PAGE.$$,
            $$[{"input":{"title":"Payment Requirements","content":"Risk: data loss during rollback; priority HIGH; audit trail must be preserved."},"output":{"sourceSignals":["data loss","rollback","priority HIGH","audit trail"]}}]$$::jsonb,
            $$[{"name":"сохраняет сигналы риска и приоритета","assertions":["risk signal не теряется","priority signal не теряется","sourcePath/sourceSnippet сохраняются"]}]$$::jsonb,
            'Standalone document structure skill version for risk priority artifacts.',
            'STABLE'
        ),
        (
            'risk-priority-scorer',
            '1.0.0',
            $$Оцени источник и верни RISK_PRIORITY_PAGE: riskPriorityItems[] и openQuestions[]. Для каждого пункта зафиксируй statement, subject, riskArea, riskLevel, probability, riskScore 0..1, priority, riskDrivers[], recommendedTestFocus[], priorityRationale, sourcePath и sourceSnippet. Не придумывай риски без явных сигналов источника; неясные места выноси в openQuestions.$$,
            $$[{"input":{"content":"Risk: data loss during rollback; priority HIGH; audit trail must be preserved."},"output":{"riskPriorityItems":[{"statement":"Audit trail must be preserved during rollback.","riskArea":"DATA_LOSS","riskLevel":"HIGH","priority":"HIGH"}]}}]$$::jsonb,
            $$[{"name":"строит матрицу риска и приоритета","assertions":["riskPriorityItems[] заполнены","riskArea нормализован","priority основан на источнике"]}]$$::jsonb,
            'Initial standalone risk priority scorer skill.',
            'STABLE'
        ),
        (
            'risk-priority-normalizer',
            '1.0.0',
            $$Нормализуй riskPriorityItems: id должен идти как RISK-001, RISK-002; riskArea выбирай из USER_IMPACT, INTEGRATION, DATA_LOSS, SECURITY, OPERATIONS, REGRESSION, COMPLIANCE, PERFORMANCE, OTHER; riskLevel из CRITICAL, HIGH, MEDIUM, LOW; probability из HIGH, MEDIUM, LOW, UNKNOWN; priority из CRITICAL, HIGH, MEDIUM, LOW, OPTIONAL; riskScore и confidence держи в диапазоне 0..1.$$,
            $$[{"input":{"riskPriorityItems":[{"statement":"Audit trail can be lost","riskArea":"data","riskLevel":"high","priority":"p1"}]},"output":{"riskPriorityItems":[{"id":"RISK-001","riskArea":"DATA_LOSS","riskLevel":"HIGH","priority":"HIGH"}]}}]$$::jsonb,
            $$[{"name":"нормализует риск и приоритет","assertions":["id заполнен","riskArea из enum","priority из enum","riskScore 0..1"]}]$$::jsonb,
            'Initial standalone risk priority normalizer skill.',
            'STABLE'
        ),
        (
            'risk-priority-test-focus-planner',
            '1.0.0',
            $$Для каждого riskPriorityItems[] опиши riskDrivers[], recommendedTestFocus[] и priorityRationale. HIGH/CRITICAL используй для пользовательского влияния, интеграций, потери данных, безопасности, эксплуатации, комплаенса, производительности и регрессионного риска. Рекомендации должны быть короткими, тестируемыми и привязанными к statement/sourceSnippet.$$,
            $$[{"input":{"riskPriorityItems":[{"statement":"Audit trail can be lost during rollback.","riskArea":"DATA_LOSS","riskLevel":"HIGH","priority":"HIGH"}]},"output":{"riskPriorityItems":[{"riskDrivers":["Rollback can lose audit data."],"recommendedTestFocus":["Regression test for rollback audit trail preservation."],"priorityRationale":"Data loss risk requires high-priority coverage."}]}}]$$::jsonb,
            $$[{"name":"планирует тестовый фокус по риску","assertions":["recommendedTestFocus заполнен","priorityRationale объясняет приоритет","riskDrivers связаны с источником"]}]$$::jsonb,
            'Initial standalone risk priority test focus planner skill.',
            'STABLE'
        ),
        (
            'risk-priority-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу риска и приоритета. Используй заголовок "# Риск и приоритет: {documentTitle}", разделы "## Сводка", "## Матрица риска и приоритета", детализацию по каждому RISK-*, "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload и включать каждый riskPriorityItems[] пункт.$$,
            $$[{"input":{"documentTitle":"Payment Requirements","riskPriorityItems":[{"id":"RISK-001","subject":"Payment rollback","statement":"Audit trail must be preserved.","riskArea":"DATA_LOSS","riskLevel":"HIGH","probability":"MEDIUM","riskScore":0.78,"priority":"HIGH"}]},"output":"# Риск и приоритет: Payment Requirements\n\n## Матрица риска и приоритета\n\n| ID | Объект | Утверждение | Область риска |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть матрица риска и приоритета","каждый riskPriorityItems[] выведен","есть источники"]}]$$::jsonb,
            'Initial standalone risk priority markdown writer skill.',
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
        ('risk-priority-required-fields-validator', 'Обязательные поля риска и приоритета', 'Проверяет documentTitle, riskPriorityItems, statement, riskArea, riskLevel и priority.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","riskPriorityItems","riskPriorityItems[].statement","riskPriorityItems[].riskArea","riskPriorityItems[].riskLevel","riskPriorityItems[].priority"]}'::jsonb, '{"artifactType":"RISK_PRIORITY_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('risk-priority-contract-validator', 'Контракт риска и приоритета', 'Проверяет уникальность statement, enum riskArea/riskLevel/probability/priority, riskScore и confidence 0..1.', 'CONSISTENCY', 'HIGH', TRUE, '{"riskAreas":["USER_IMPACT","INTEGRATION","DATA_LOSS","SECURITY","OPERATIONS","REGRESSION","COMPLIANCE","PERFORMANCE","OTHER"],"riskLevels":["CRITICAL","HIGH","MEDIUM","LOW"],"probabilities":["HIGH","MEDIUM","LOW","UNKNOWN"],"priorities":["CRITICAL","HIGH","MEDIUM","LOW","OPTIONAL"],"scoreRange":[0,1]}'::jsonb, '{"artifactType":"RISK_PRIORITY_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('risk-priority-source-coverage-validator', 'Покрытие исходного риска и приоритета', 'Проверяет, что явные risk/priority/impact/probability/security/data loss/regression сигналы источника перенесены в riskPriorityItems.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["risk","priority","impact","probability","likelihood","data loss","security","regression","operational","compliance","performance"],"requiredPayloadPath":"riskPriorityItems"}'::jsonb, '{"artifactType":"RISK_PRIORITY_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('risk-priority-citation-coverage-validator', 'Покрытие источниками риска и приоритета', 'Проверяет field-level citations для documentTitle, statement, riskArea, riskLevel, riskScore, priority, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","riskPriorityItems[].statement","riskPriorityItems[].riskArea","riskPriorityItems[].riskLevel","riskPriorityItems[].riskScore","riskPriorityItems[].priority","riskPriorityItems[].sourcePath","riskPriorityItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"RISK_PRIORITY_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('risk-priority-format-contract-validator', 'Markdown-контракт риска и приоритета', 'Проверяет итоговый markdown: заголовок, матрицу риска и приоритета, каждый пункт riskPriorityItems, открытые вопросы и источники.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Матрица риска и приоритета","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"RISK_PRIORITY_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('risk-priority-required-fields-validator', 'Обязательные поля риска и приоритета', 'Проверяет documentTitle, riskPriorityItems, statement, riskArea, riskLevel и priority.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","riskPriorityItems","riskPriorityItems[].statement","riskPriorityItems[].riskArea","riskPriorityItems[].riskLevel","riskPriorityItems[].priority"]}'::jsonb, '{"artifactType":"RISK_PRIORITY_PAGE"}'::jsonb, 'STABLE'),
        ('risk-priority-contract-validator', 'Контракт риска и приоритета', 'Проверяет уникальность statement, enum riskArea/riskLevel/probability/priority, riskScore и confidence 0..1.', 'CONSISTENCY', 'HIGH', TRUE, '{"riskAreas":["USER_IMPACT","INTEGRATION","DATA_LOSS","SECURITY","OPERATIONS","REGRESSION","COMPLIANCE","PERFORMANCE","OTHER"],"riskLevels":["CRITICAL","HIGH","MEDIUM","LOW"],"probabilities":["HIGH","MEDIUM","LOW","UNKNOWN"],"priorities":["CRITICAL","HIGH","MEDIUM","LOW","OPTIONAL"],"scoreRange":[0,1]}'::jsonb, '{"artifactType":"RISK_PRIORITY_PAGE"}'::jsonb, 'STABLE'),
        ('risk-priority-source-coverage-validator', 'Покрытие исходного риска и приоритета', 'Проверяет, что явные risk/priority/impact/probability/security/data loss/regression сигналы источника перенесены в riskPriorityItems.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["risk","priority","impact","probability","likelihood","data loss","security","regression","operational","compliance","performance"],"requiredPayloadPath":"riskPriorityItems"}'::jsonb, '{"artifactType":"RISK_PRIORITY_PAGE"}'::jsonb, 'STABLE'),
        ('risk-priority-citation-coverage-validator', 'Покрытие источниками риска и приоритета', 'Проверяет field-level citations для documentTitle, statement, riskArea, riskLevel, riskScore, priority, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","riskPriorityItems[].statement","riskPriorityItems[].riskArea","riskPriorityItems[].riskLevel","riskPriorityItems[].riskScore","riskPriorityItems[].priority","riskPriorityItems[].sourcePath","riskPriorityItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"RISK_PRIORITY_PAGE"}'::jsonb, 'STABLE'),
        ('risk-priority-format-contract-validator', 'Markdown-контракт риска и приоритета', 'Проверяет итоговый markdown: заголовок, матрицу риска и приоритета, каждый пункт riskPriorityItems, открытые вопросы и источники.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Матрица риска и приоритета","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"RISK_PRIORITY_PAGE"}'::jsonb, 'STABLE')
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
    'risk-priority-page',
    'Риск и приоритет',
    'Самостоятельный artifact-agent шаблон: оценивает риски, вероятность, приоритет и фокус тестирования без зависимости от окна "Декомпозиция".',
    'RISK_PRIORITY_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "TEST_DATA", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectRiskPriority": true,
        "preserveRiskSignals": true,
        "preservePrioritySignals": true,
        "preserveTestFocus": true,
        "primaryArtifact": "RISK_PRIORITY_PAGE"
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
WHERE contract.artifact_type = 'RISK_PRIORITY_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'RISK_PRIORITY_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Риск и приоритет',
    description = 'Самостоятельный artifact-agent шаблон: оценивает риски, вероятность, приоритет и фокус тестирования без зависимости от окна "Декомпозиция".',
    artifact_type = 'RISK_PRIORITY_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "TEST_DATA", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectRiskPriority": true,
        "preserveRiskSignals": true,
        "preservePrioritySignals": true,
        "preserveTestFocus": true,
        "primaryArtifact": "RISK_PRIORITY_PAGE"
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
WHERE template.key = 'risk-priority-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '3.6.0', 0),
        ('risk-priority-scorer', '1.0.0', 10),
        ('risk-priority-normalizer', '1.0.0', 20),
        ('risk-priority-test-focus-planner', '1.0.0', 30),
        ('source-citation-builder', '1.0.0', 40),
        ('risk-priority-markdown-writer', '1.0.0', 50)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'risk-priority-page'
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
        ('risk-priority-required-fields-validator', 10),
        ('risk-priority-contract-validator', 20),
        ('risk-priority-source-coverage-validator', 30),
        ('risk-priority-citation-coverage-validator', 40),
        ('risk-priority-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'risk-priority-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
