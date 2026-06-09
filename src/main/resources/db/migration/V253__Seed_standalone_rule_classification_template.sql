-- Moves the "Классификация правил" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'RULE_CLASSIFICATION_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "classifiedRules", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "classifiedRules": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "title", "statement", "ruleType", "priority", "riskLevel", "testDesignApproach"],
            "properties": {
              "id": { "type": "string" },
              "title": { "type": "string" },
              "statement": { "type": "string" },
              "ruleType": { "type": "string" },
              "priority": { "type": "string" },
              "riskLevel": { "type": "string" },
              "testDesignApproach": { "type": "string" },
              "rationale": { "type": "string" },
              "conditions": { "type": "array" },
              "actions": { "type": "array" },
              "exceptions": { "type": "array" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "classificationConfidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Классификация правил: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Business Rules",
        "summary": "Payment rules classified by risk and test design approach.",
        "classifiedRules": [
          {
            "id": "RULE-001",
            "title": "Payment limit approval",
            "statement": "If amount is greater than 5000, payment requires manager approval.",
            "ruleType": "BUSINESS_RULE",
            "priority": "HIGH",
            "riskLevel": "HIGH",
            "testDesignApproach": "BOUNDARY",
            "rationale": "Amount limit affects approval flow and boundary coverage.",
            "conditions": ["amount is greater than 5000"],
            "actions": ["payment requires manager approval"],
            "exceptions": [],
            "sourcePath": "Payment Business Rules",
            "sourceSnippet": "Rule payment-limit: If amount is greater than 5000, payment requires manager approval.",
            "classificationConfidence": 0.9,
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
            'business-rule-classifier',
            'Классификация правил',
            'Классифицирует правила по типу, приоритету, риску и ожидаемому подходу к тест-дизайну без запуска окна "Декомпозиция".',
            'FORMATION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["BUSINESS_RULE","RULE","condition","action","exceptions","priority","riskLevel","testDesignApproach","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["classifiedRules","openQuestions"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'rule-classification-normalizer',
            'Нормализация классификации правил',
            'Нормализует RULE-id, ruleType, priority, riskLevel, testDesignApproach и classificationConfidence.',
            'FORMATION',
            '{"requires":["classifiedRules.title","classifiedRules.statement","classifiedRules.ruleType"]}'::jsonb,
            '{"patchFields":["classifiedRules.id","classifiedRules.ruleType","classifiedRules.priority","classifiedRules.riskLevel","classifiedRules.testDesignApproach","classifiedRules.classificationConfidence"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'rule-classification-markdown-writer',
            'Markdown-страница классификации правил',
            'Формирует итоговую markdown-страницу классификации правил с типами, приоритетами, рисками, подходами к тест-дизайну и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","classifiedRules"]}'::jsonb,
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
        ('business-rule-classifier', 'Классификация правил', 'Классифицирует правила по типу, приоритету, риску и ожидаемому подходу к тест-дизайну без запуска окна "Декомпозиция".', 'FORMATION', '{"sourceTypes":["PAGE","FILE"],"extracts":["BUSINESS_RULE","RULE","condition","action","exceptions","priority","riskLevel","testDesignApproach","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["classifiedRules","openQuestions"]}'::jsonb, 'STABLE'),
        ('rule-classification-normalizer', 'Нормализация классификации правил', 'Нормализует RULE-id, ruleType, priority, riskLevel, testDesignApproach и classificationConfidence.', 'FORMATION', '{"requires":["classifiedRules.title","classifiedRules.statement","classifiedRules.ruleType"]}'::jsonb, '{"patchFields":["classifiedRules.id","classifiedRules.ruleType","classifiedRules.priority","classifiedRules.riskLevel","classifiedRules.testDesignApproach","classifiedRules.classificationConfidence"]}'::jsonb, 'STABLE'),
        ('rule-classification-markdown-writer', 'Markdown-страница классификации правил', 'Формирует итоговую markdown-страницу классификации правил с типами, приоритетами, рисками, подходами к тест-дизайну и источниками.', 'FORMATTING', '{"requires":["documentTitle","classifiedRules"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '2.1.0',
            $$Разбери исходную страницу как структурный источник для артефакта "Классификация правил". Сохраняй заголовки, строки с business rule, rule, condition, validation, limit, policy, priority, risk, test design, sourcePath и короткий sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для классификации правил.$$,
            $$[{"input":{"title":"Payment Business Rules","content":"Rule payment-limit: If amount is greater than 5000, payment requires manager approval."},"output":{"sourceSignals":["payment-limit","amount is greater than 5000","manager approval"]}}]$$::jsonb,
            $$[{"name":"сохраняет правила","assertions":["условие правила не теряется","действие правила не теряется","sourceSnippet содержит исходную строку"]}]$$::jsonb,
            'Standalone document structure skill version for rule classification artifact generation.',
            'STABLE'
        ),
        (
            'business-rule-classifier',
            '1.0.0',
            $$Классифицируй правила по типу, приоритету, риску и ожидаемому подходу к тест-дизайну. Для каждого правила верни id, title, statement, ruleType, priority, riskLevel, testDesignApproach, rationale, conditions, actions, exceptions, sourcePath, sourceSnippet и classificationConfidence. Не придумывай правила без источника; спорные места выноси в openQuestions.$$,
            $$[{"input":{"content":"Rule payment-limit: If amount is greater than 5000, payment requires manager approval; priority HIGH; risk HIGH; test design boundary."},"output":{"classifiedRules":[{"title":"payment-limit","statement":"If amount is greater than 5000, payment requires manager approval.","ruleType":"BUSINESS_RULE","priority":"HIGH","riskLevel":"HIGH","testDesignApproach":"BOUNDARY"}]}}]$$::jsonb,
            $$[{"name":"классифицирует правило","assertions":["ruleType заполнен","priority и riskLevel заполнены","testDesignApproach связан с правилом"]}]$$::jsonb,
            'Initial standalone business rule classifier skill.',
            'STABLE'
        ),
        (
            'rule-classification-normalizer',
            '1.0.0',
            $$Нормализуй classifiedRules: id должен идти как RULE-001, RULE-002; ruleType используй из BUSINESS_RULE, VALIDATION_RULE, CONSTRAINT, ELIGIBILITY_RULE, CALCULATION_RULE, SECURITY_RULE, COMPLIANCE_RULE, CONFIGURATION_RULE, DATA_RULE, WORKFLOW_RULE; priority используй из CRITICAL, HIGH, MEDIUM, LOW, OPTIONAL; riskLevel используй из CRITICAL, HIGH, MEDIUM, LOW; testDesignApproach используй из POSITIVE_NEGATIVE, BOUNDARY, DECISION_TABLE, EQUIVALENCE_PARTITIONING, STATE_TRANSITION, COMBINATORIAL, SECURITY, CONTRACT, EXPLORATORY. classificationConfidence держи в диапазоне 0..1.$$,
            $$[{"input":{"classifiedRules":[{"statement":"If amount is greater than 5000, payment requires approval.","ruleType":"business","priority":"high"}]},"output":{"classifiedRules":[{"id":"RULE-001","ruleType":"BUSINESS_RULE","priority":"HIGH","riskLevel":"HIGH","testDesignApproach":"BOUNDARY","classificationConfidence":0.75}]}}]$$::jsonb,
            $$[{"name":"нормализует классификацию","assertions":["id заполнен","словари классификации соблюдены","classificationConfidence в диапазоне"]}]$$::jsonb,
            'Initial standalone rule classification normalizer skill.',
            'STABLE'
        ),
        (
            'rule-classification-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу классификации правил. Используй заголовок "# Классификация правил: {documentTitle}", раздел "## Сводка", раздел "## Правила" с таблицей ID/Название/Тип/Приоритет/Риск/Тест-дизайн/Правило/Источник, затем детали условий, действий и исключений, "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payment Business Rules","classifiedRules":[{"id":"RULE-001","title":"Payment limit approval","statement":"If amount is greater than 5000, payment requires manager approval.","ruleType":"BUSINESS_RULE","priority":"HIGH","riskLevel":"HIGH","testDesignApproach":"BOUNDARY"}]},"output":"# Классификация правил: Payment Business Rules\n\n## Правила\n\n| ID | Название | Тип | Приоритет | Риск | Тест-дизайн | Правило | Источник |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Правила","каждое правило выведено","тип, риск и тест-дизайн видны в таблице"]}]$$::jsonb,
            'Initial standalone rule classification markdown writer skill.',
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
        ('rule-classification-required-fields-validator', 'Обязательные поля классификации правил', 'Проверяет documentTitle, classifiedRules, title, statement, ruleType, priority, riskLevel и testDesignApproach.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","classifiedRules","classifiedRules[].title","classifiedRules[].statement","classifiedRules[].ruleType","classifiedRules[].priority","classifiedRules[].riskLevel","classifiedRules[].testDesignApproach"]}'::jsonb, '{"artifactType":"RULE_CLASSIFICATION_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('rule-classification-contract-validator', 'Контракт классификации правил', 'Проверяет уникальность правил и полноту классификации по типу, приоритету, риску и тест-дизайну.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueStatements":true,"classificationRequired":["ruleType","priority","riskLevel","testDesignApproach"],"minClassificationConfidence":0.5}'::jsonb, '{"artifactType":"RULE_CLASSIFICATION_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('rule-classification-source-coverage-validator', 'Покрытие исходных правил', 'Проверяет, что явные правила, условия, приоритеты, риски и подходы к тест-дизайну источника перенесены в classifiedRules.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["rule","condition","priority","risk","testDesignApproach"],"requiredPayloadPath":"classifiedRules"}'::jsonb, '{"artifactType":"RULE_CLASSIFICATION_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('rule-classification-citation-coverage-validator', 'Покрытие источниками классификации правил', 'Проверяет field-level citations для documentTitle, classifiedRules[].title и classifiedRules[].statement.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","classifiedRules[].title","classifiedRules[].statement"]}'::jsonb, '{"artifactType":"RULE_CLASSIFICATION_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('rule-classification-format-contract-validator', 'Markdown-контракт классификации правил', 'Проверяет итоговый markdown: заголовок, раздел Правила и таблицу классификации.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Правила","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"RULE_CLASSIFICATION_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('rule-classification-required-fields-validator', 'Обязательные поля классификации правил', 'Проверяет documentTitle, classifiedRules, title, statement, ruleType, priority, riskLevel и testDesignApproach.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","classifiedRules","classifiedRules[].title","classifiedRules[].statement","classifiedRules[].ruleType","classifiedRules[].priority","classifiedRules[].riskLevel","classifiedRules[].testDesignApproach"]}'::jsonb, '{"artifactType":"RULE_CLASSIFICATION_PAGE"}'::jsonb, 'STABLE'),
        ('rule-classification-contract-validator', 'Контракт классификации правил', 'Проверяет уникальность правил и полноту классификации по типу, приоритету, риску и тест-дизайну.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueStatements":true,"classificationRequired":["ruleType","priority","riskLevel","testDesignApproach"],"minClassificationConfidence":0.5}'::jsonb, '{"artifactType":"RULE_CLASSIFICATION_PAGE"}'::jsonb, 'STABLE'),
        ('rule-classification-source-coverage-validator', 'Покрытие исходных правил', 'Проверяет, что явные правила, условия, приоритеты, риски и подходы к тест-дизайну источника перенесены в classifiedRules.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["rule","condition","priority","risk","testDesignApproach"],"requiredPayloadPath":"classifiedRules"}'::jsonb, '{"artifactType":"RULE_CLASSIFICATION_PAGE"}'::jsonb, 'STABLE'),
        ('rule-classification-citation-coverage-validator', 'Покрытие источниками классификации правил', 'Проверяет field-level citations для documentTitle, classifiedRules[].title и classifiedRules[].statement.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","classifiedRules[].title","classifiedRules[].statement"]}'::jsonb, '{"artifactType":"RULE_CLASSIFICATION_PAGE"}'::jsonb, 'STABLE'),
        ('rule-classification-format-contract-validator', 'Markdown-контракт классификации правил', 'Проверяет итоговый markdown: заголовок, раздел Правила и таблицу классификации.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Правила","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"RULE_CLASSIFICATION_PAGE"}'::jsonb, 'STABLE')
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
    'rule-classification-page',
    'Классификация правил',
    'Самостоятельный artifact-agent шаблон: классифицирует правила по типу, приоритету, риску и подходу к тест-дизайну, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    'RULE_CLASSIFICATION_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "BUSINESS_RULE", "REQUIREMENT", "CONFIGURATION", "DATA_CONTRACT", "API_CONTRACT", "WORKFLOW", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "classifyBusinessRules": true,
        "preserveConditions": true,
        "preserveActions": true,
        "preserveExceptions": true,
        "preservePriorityRisk": true,
        "primaryArtifact": "RULE_CLASSIFICATION_PAGE"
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
WHERE contract.artifact_type = 'RULE_CLASSIFICATION_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'RULE_CLASSIFICATION_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Классификация правил',
    description = 'Самостоятельный artifact-agent шаблон: классифицирует правила по типу, приоритету, риску и подходу к тест-дизайну, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'RULE_CLASSIFICATION_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "BUSINESS_RULE", "REQUIREMENT", "CONFIGURATION", "DATA_CONTRACT", "API_CONTRACT", "WORKFLOW", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "classifyBusinessRules": true,
        "preserveConditions": true,
        "preserveActions": true,
        "preserveExceptions": true,
        "preservePriorityRisk": true,
        "primaryArtifact": "RULE_CLASSIFICATION_PAGE"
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
WHERE template.key = 'rule-classification-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '2.1.0', 0),
        ('business-rule-classifier', '1.0.0', 10),
        ('rule-classification-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('rule-classification-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'rule-classification-page'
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
        ('rule-classification-required-fields-validator', 10),
        ('rule-classification-contract-validator', 20),
        ('rule-classification-source-coverage-validator', 30),
        ('rule-classification-citation-coverage-validator', 40),
        ('rule-classification-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'rule-classification-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
