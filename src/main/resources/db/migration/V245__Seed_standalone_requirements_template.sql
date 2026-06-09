-- Moves the "Требования" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'REQUIREMENTS_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "requirements", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "requirements": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "title", "statement", "requirementType", "priority"],
            "properties": {
              "id": { "type": "string" },
              "title": { "type": "string" },
              "statement": { "type": "string" },
              "requirementType": { "type": "string" },
              "priority": { "type": "string" },
              "fragmentType": { "type": "string" },
              "acceptanceCriteria": { "type": "array" },
              "businessRules": { "type": "array" },
              "constraints": { "type": "array" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "testabilityScore": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Требования: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Checkout Rules",
        "summary": "Тестируемые требования и бизнес-условия checkout-процесса.",
        "requirements": [
          {
            "id": "REQ-001",
            "title": "Сохранение заказа",
            "statement": "Система должна сохранять заказ после подтверждения оплаты.",
            "requirementType": "FUNCTIONAL",
            "priority": "MEDIUM",
            "fragmentType": "REQUIREMENT",
            "acceptanceCriteria": [],
            "businessRules": [],
            "constraints": [],
            "sourcePath": "Checkout Rules",
            "sourceSnippet": "Система должна сохранять заказ после подтверждения оплаты.",
            "testabilityScore": 0.86,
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
            'requirement-extraction-specialist',
            'Требования',
            'Извлекает тестируемые требования, ограничения и бизнес-условия из страницы или файла без запуска окна "Декомпозиция".',
            'EXTRACTION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["REQUIREMENT","BUSINESS_RULE","CONSTRAINT","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["requirements","openQuestions"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'requirement-normalizer',
            'Нормализация требований',
            'Нормализует id, requirementType, priority, fragmentType и testabilityScore для извлеченных требований.',
            'FORMATION',
            '{"requires":["requirements.title","requirements.statement"]}'::jsonb,
            '{"patchFields":["requirements.id","requirements.requirementType","requirements.priority","requirements.testabilityScore"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'requirements-markdown-writer',
            'Markdown-страница требований',
            'Формирует итоговую markdown-страницу требований с таблицей, открытыми вопросами и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","requirements"]}'::jsonb,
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
        ('requirement-extraction-specialist', 'Требования', 'Извлекает тестируемые требования, ограничения и бизнес-условия из страницы или файла без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["REQUIREMENT","BUSINESS_RULE","CONSTRAINT","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["requirements","openQuestions"]}'::jsonb, 'STABLE'),
        ('requirement-normalizer', 'Нормализация требований', 'Нормализует id, requirementType, priority, fragmentType и testabilityScore для извлеченных требований.', 'FORMATION', '{"requires":["requirements.title","requirements.statement"]}'::jsonb, '{"patchFields":["requirements.id","requirements.requirementType","requirements.priority","requirements.testabilityScore"]}'::jsonb, 'STABLE'),
        ('requirements-markdown-writer', 'Markdown-страница требований', 'Формирует итоговую markdown-страницу требований с таблицей, открытыми вопросами и источниками.', 'FORMATTING', '{"requires":["documentTitle","requirements"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '1.3.0',
            $$Разбери исходную страницу как структурный источник для артефакта "Требования". Сохраняй заголовки, порядок требований, sourcePath и короткий sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для извлечения REQUIREMENT и BUSINESS_RULE.$$,
            $$[{"input":{"title":"Checkout Rules","content":"# Checkout Rules\nСистема должна сохранять заказ после оплаты."},"output":{"sourceSignals":["Checkout Rules","Система должна сохранять заказ после оплаты."]}}]$$::jsonb,
            $$[{"name":"сохраняет порядок источника","assertions":["sourceSnippet содержит исходную строку требования","заголовок документа не теряется"]}]$$::jsonb,
            'Standalone document structure skill version for requirements artifact generation.',
            'STABLE'
        ),
        (
            'requirement-extraction-specialist',
            '1.0.0',
            $$Извлекай тестируемые требования, ограничения и бизнес-условия как элементы requirements. Для каждого элемента верни title, statement, requirementType, priority, fragmentType, sourcePath, sourceSnippet и testabilityScore. Не придумывай требования без явной опоры в источнике; спорные места выноси в openQuestions.$$,
            $$[{"input":{"content":"Система должна сохранять заказ после подтверждения оплаты."},"output":{"requirements":[{"title":"Сохранение заказа","statement":"Система должна сохранять заказ после подтверждения оплаты.","requirementType":"FUNCTIONAL"}]}}]$$::jsonb,
            $$[{"name":"извлекает проверяемые формулировки","assertions":["statement содержит ожидаемый результат","sourceSnippet ссылается на исходную строку","нет требований без источника"]}]$$::jsonb,
            'Initial standalone requirement extraction specialist skill.',
            'STABLE'
        ),
        (
            'requirement-normalizer',
            '1.0.0',
            $$Нормализуй requirements: id должен идти как REQ-001, REQ-002; requirementType используй из FUNCTIONAL, NON_FUNCTIONAL, BUSINESS_RULE, CONSTRAINT, SECURITY, PERFORMANCE, USABILITY; priority используй из CRITICAL, HIGH, MEDIUM, LOW, OPTIONAL. testabilityScore держи в диапазоне 0..1.$$,
            $$[{"input":{"requirements":[{"statement":"Если платеж отклонен, система должна показать причину отказа.","requirementType":"BUSINESS_RULE"}]},"output":{"requirements":[{"id":"REQ-001","priority":"MEDIUM","fragmentType":"BUSINESS_RULE"}]}}]$$::jsonb,
            $$[{"name":"нормализует контракт requirements","assertions":["id заполнен","priority из допустимого списка","testabilityScore в диапазоне 0..1"]}]$$::jsonb,
            'Initial standalone requirement normalizer skill.',
            'STABLE'
        ),
        (
            'requirements-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу требований. Используй заголовок "# Требования: {documentTitle}", раздел "## Сводка", раздел "## Требования" с таблицей ID/Название/Тип/Приоритет/Требование/Критерии приемки/Источник, затем "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Checkout Rules","requirements":[{"id":"REQ-001","title":"Сохранение заказа","statement":"Система должна сохранять заказ после подтверждения оплаты."}]},"output":"# Требования: Checkout Rules\n\n## Требования\n\n| ID | Название | Тип | Приоритет | Требование |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Требования","каждое statement выведено в таблице","открытые вопросы не теряются"]}]$$::jsonb,
            'Initial standalone requirements markdown writer skill.',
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
        ('requirements-required-fields-validator', 'Обязательные поля требований', 'Проверяет documentTitle, requirements[].title и requirements[].statement.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","requirements","requirements[].title","requirements[].statement"]}'::jsonb, '{"artifactType":"REQUIREMENTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('requirement-citation-coverage-validator', 'Покрытие источниками требований', 'Проверяет field-level citations для documentTitle, requirements[].title и requirements[].statement.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","requirements[].title","requirements[].statement"]}'::jsonb, '{"artifactType":"REQUIREMENTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('requirement-testability-validator', 'Проверяемость требований', 'Проверяет, что statement сформулирован как тестируемое утверждение и имеет достаточный testabilityScore.', 'CONSISTENCY', 'HIGH', TRUE, '{"minTestabilityScore":0.5,"minSignificantTokens":3}'::jsonb, '{"artifactType":"REQUIREMENTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('requirement-source-coverage-validator', 'Покрытие исходных требований', 'Проверяет, что явные требования и бизнес-условия источника перенесены в requirements.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["requirementMarkers","businessRuleMarkers"],"requiredPayloadPath":"requirements"}'::jsonb, '{"artifactType":"REQUIREMENTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('requirement-format-contract-validator', 'Markdown-контракт требований', 'Проверяет итоговый markdown: заголовок, разделы и таблицу требований.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Требования","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"REQUIREMENTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('requirements-required-fields-validator', 'Обязательные поля требований', 'Проверяет documentTitle, requirements[].title и requirements[].statement.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","requirements","requirements[].title","requirements[].statement"]}'::jsonb, '{"artifactType":"REQUIREMENTS_PAGE"}'::jsonb, 'STABLE'),
        ('requirement-citation-coverage-validator', 'Покрытие источниками требований', 'Проверяет field-level citations для documentTitle, requirements[].title и requirements[].statement.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","requirements[].title","requirements[].statement"]}'::jsonb, '{"artifactType":"REQUIREMENTS_PAGE"}'::jsonb, 'STABLE'),
        ('requirement-testability-validator', 'Проверяемость требований', 'Проверяет, что statement сформулирован как тестируемое утверждение и имеет достаточный testabilityScore.', 'CONSISTENCY', 'HIGH', TRUE, '{"minTestabilityScore":0.5,"minSignificantTokens":3}'::jsonb, '{"artifactType":"REQUIREMENTS_PAGE"}'::jsonb, 'STABLE'),
        ('requirement-source-coverage-validator', 'Покрытие исходных требований', 'Проверяет, что явные требования и бизнес-условия источника перенесены в requirements.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["requirementMarkers","businessRuleMarkers"],"requiredPayloadPath":"requirements"}'::jsonb, '{"artifactType":"REQUIREMENTS_PAGE"}'::jsonb, 'STABLE'),
        ('requirement-format-contract-validator', 'Markdown-контракт требований', 'Проверяет итоговый markdown: заголовок, разделы и таблицу требований.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Требования","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"REQUIREMENTS_PAGE"}'::jsonb, 'STABLE')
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
    'requirements-page',
    'Требования',
    'Самостоятельный artifact-agent шаблон: извлекает тестируемые требования, ограничения и бизнес-условия, формирует markdown-страницу и проверяет покрытие без зависимости от окна "Декомпозиция".',
    'REQUIREMENTS_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractTestableRequirements": true,
        "preserveBusinessRules": true,
        "primaryArtifact": "REQUIREMENTS_PAGE"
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
WHERE contract.artifact_type = 'REQUIREMENTS_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'REQUIREMENTS_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Требования',
    description = 'Самостоятельный artifact-agent шаблон: извлекает тестируемые требования, ограничения и бизнес-условия, формирует markdown-страницу и проверяет покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'REQUIREMENTS_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractTestableRequirements": true,
        "preserveBusinessRules": true,
        "primaryArtifact": "REQUIREMENTS_PAGE"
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
WHERE template.key = 'requirements-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '1.3.0', 0),
        ('requirement-extraction-specialist', '1.0.0', 10),
        ('requirement-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('requirements-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'requirements-page'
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
        ('requirements-required-fields-validator', 10),
        ('requirement-testability-validator', 20),
        ('requirement-source-coverage-validator', 30),
        ('requirement-citation-coverage-validator', 40),
        ('requirement-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'requirements-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
