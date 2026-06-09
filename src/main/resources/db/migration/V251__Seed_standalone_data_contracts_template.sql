-- Moves the "Контракты данных" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'DATA_CONTRACTS_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "dataContracts", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "dataContracts": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "entity", "fields"],
            "properties": {
              "id": { "type": "string" },
              "entity": { "type": "string" },
              "displayName": { "type": "string" },
              "schemaType": { "type": "string" },
              "version": { "type": "string" },
              "fields": {
                "type": "array",
                "items": {
                  "type": "object",
                  "required": ["name", "type"],
                  "properties": {
                    "name": { "type": "string" },
                    "type": { "type": "string" },
                    "required": { "type": "boolean" },
                    "description": { "type": "string" },
                    "constraints": { "type": "array" },
                    "defaultValue": { "type": "string" },
                    "example": { "type": "string" },
                    "sourcePath": { "type": "string" },
                    "sourceSnippet": { "type": "string" },
                    "sourceCitationIds": { "type": "array" }
                  }
                }
              },
              "requiredFields": { "type": "array" },
              "constraints": { "type": "array" },
              "validationRules": { "type": "array" },
              "compatibilityNotes": { "type": "string" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "contractConfidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Контракты данных: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Data Contracts",
        "summary": "DTO schema for payment creation.",
        "dataContracts": [
          {
            "id": "DC-001",
            "entity": "PaymentDto",
            "displayName": "Payment DTO",
            "schemaType": "DTO",
            "version": "1.0",
            "fields": [
              {
                "name": "paymentId",
                "type": "UUID",
                "required": true,
                "description": "Payment identifier.",
                "constraints": [],
                "defaultValue": "",
                "example": "",
                "sourcePath": "Payment Data Contracts",
                "sourceSnippet": "PaymentDto fields: paymentId UUID required.",
                "sourceCitationIds": []
              }
            ],
            "requiredFields": ["paymentId"],
            "constraints": [],
            "validationRules": [],
            "compatibilityNotes": "paymentId must remain stable.",
            "sourcePath": "Payment Data Contracts",
            "sourceSnippet": "PaymentDto fields: paymentId UUID required.",
            "contractConfidence": 0.88,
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
            'data-contract-specialist',
            'Контракты данных',
            'Извлекает DTO, JSON/XML-схемы, payload-контракты, поля, обязательность, ограничения, правила валидации и риски совместимости без запуска окна "Декомпозиция".',
            'EXTRACTION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["DATA_CONTRACT","entity","fields","requiredFields","constraints","validationRules","compatibilityNotes","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["dataContracts","openQuestions"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'data-contract-normalizer',
            'Нормализация контрактов данных',
            'Нормализует DC-id, entity, schemaType, fields, requiredFields и contractConfidence.',
            'FORMATION',
            '{"requires":["dataContracts.entity","dataContracts.fields.name","dataContracts.fields.type"]}'::jsonb,
            '{"patchFields":["dataContracts.id","dataContracts.schemaType","dataContracts.fields","dataContracts.requiredFields","dataContracts.contractConfidence"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'data-contract-markdown-writer',
            'Markdown-страница контрактов данных',
            'Формирует итоговую markdown-страницу контрактов данных с сущностями, полями, обязательностью, ограничениями, совместимостью и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","dataContracts"]}'::jsonb,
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
        ('data-contract-specialist', 'Контракты данных', 'Извлекает DTO, JSON/XML-схемы, payload-контракты, поля, обязательность, ограничения, правила валидации и риски совместимости без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["DATA_CONTRACT","entity","fields","requiredFields","constraints","validationRules","compatibilityNotes","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["dataContracts","openQuestions"]}'::jsonb, 'STABLE'),
        ('data-contract-normalizer', 'Нормализация контрактов данных', 'Нормализует DC-id, entity, schemaType, fields, requiredFields и contractConfidence.', 'FORMATION', '{"requires":["dataContracts.entity","dataContracts.fields.name","dataContracts.fields.type"]}'::jsonb, '{"patchFields":["dataContracts.id","dataContracts.schemaType","dataContracts.fields","dataContracts.requiredFields","dataContracts.contractConfidence"]}'::jsonb, 'STABLE'),
        ('data-contract-markdown-writer', 'Markdown-страница контрактов данных', 'Формирует итоговую markdown-страницу контрактов данных с сущностями, полями, обязательностью, ограничениями, совместимостью и источниками.', 'FORMATTING', '{"requires":["documentTitle","dataContracts"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '1.9.0',
            $$Разбери исходную страницу как структурный источник для артефакта "Контракты данных". Сохраняй заголовки, строки с DTO/schema/payload/entity/model, поля, обязательность, ограничения, validation rules, compatibility notes, sourcePath и короткий sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для извлечения DATA_CONTRACT.$$,
            $$[{"input":{"title":"Payment Data Contracts","content":"PaymentDto fields: paymentId UUID required, amount DECIMAL required."},"output":{"sourceSignals":["PaymentDto","paymentId","amount"]}}]$$::jsonb,
            $$[{"name":"сохраняет data contract","assertions":["entity не теряется","field name/type не теряются","required marker остается в sourceSnippet"]}]$$::jsonb,
            'Standalone document structure skill version for data contracts artifact generation.',
            'STABLE'
        ),
        (
            'data-contract-specialist',
            '1.0.0',
            $$Извлекай DTO, JSON/XML-схемы, payload-контракты, таблицы, модели данных, поля, обязательность, ограничения, правила валидации и риски совместимости как dataContracts. Для каждой сущности верни id, entity, displayName, schemaType, version, fields, requiredFields, constraints, validationRules, compatibilityNotes, sourcePath, sourceSnippet и contractConfidence. Не придумывай поля, типы, requiredFields, ограничения и compatibilityNotes без источника; спорные места выноси в openQuestions.$$,
            $$[{"input":{"content":"PaymentDto fields: paymentId UUID required, amount DECIMAL required; compatibility: amount must remain decimal."},"output":{"dataContracts":[{"entity":"PaymentDto","fields":[{"name":"paymentId","type":"UUID","required":true},{"name":"amount","type":"DECIMAL","required":true}],"requiredFields":["paymentId","amount"],"compatibilityNotes":"amount must remain decimal"}]}}]$$::jsonb,
            $$[{"name":"извлекает DTO и поля","assertions":["entity заполнена","fields[].name/type подтверждены источником","requiredFields согласованы с fields"]}]$$::jsonb,
            'Initial standalone data contract specialist skill.',
            'STABLE'
        ),
        (
            'data-contract-normalizer',
            '1.0.0',
            $$Нормализуй dataContracts: id должен идти как DC-001, DC-002; schemaType приводи к DTO, JSON_SCHEMA, XML_SCHEMA, PAYLOAD, TABLE или DATA_MODEL; fields должны иметь name, type, required, description, constraints, defaultValue, example; requiredFields должны ссылаться только на существующие fields; contractConfidence держи в диапазоне 0..1.$$,
            $$[{"input":{"dataContracts":[{"entity":"PaymentDto","fields":[{"name":"paymentId","type":"UUID","required":true}]}]},"output":{"dataContracts":[{"id":"DC-001","schemaType":"DTO","requiredFields":["paymentId"],"contractConfidence":0.75}]}}]$$::jsonb,
            $$[{"name":"нормализует data contract","assertions":["id заполнен","field names уникальны","requiredFields согласованы"]}]$$::jsonb,
            'Initial standalone data contract normalizer skill.',
            'STABLE'
        ),
        (
            'data-contract-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу контрактов данных. Используй заголовок "# Контракты данных: {documentTitle}", раздел "## Сводка", раздел "## Сущности" с каждой entity, таблицы "Поля" с name, type, required, description, constraints, default, example и sourcePath, затем "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payment Data Contracts","dataContracts":[{"id":"DC-001","entity":"PaymentDto","fields":[{"name":"paymentId","type":"UUID","required":true}]}]},"output":"# Контракты данных: Payment Data Contracts\n\n## Сущности\n\n### DC-001 - PaymentDto"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Сущности","каждая entity выведена","каждое field name/type выведено таблицей"]}]$$::jsonb,
            'Initial standalone data contract markdown writer skill.',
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
        ('data-contracts-required-fields-validator', 'Обязательные поля контрактов данных', 'Проверяет documentTitle, dataContracts, entity и fields[].name/type.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","dataContracts","dataContracts[].entity","dataContracts[].fields","dataContracts[].fields[].name","dataContracts[].fields[].type"]}'::jsonb, '{"artifactType":"DATA_CONTRACTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('data-contract-field-schema-validator', 'Схема полей контрактов данных', 'Проверяет уникальность entity, fields[].name/type и согласованность requiredFields с fields.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueEntities":true,"uniqueFields":true,"requiredFieldsMustExist":true}'::jsonb, '{"artifactType":"DATA_CONTRACTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('data-contract-source-coverage-validator', 'Покрытие исходных контрактов данных', 'Проверяет, что явные DTO, схемы, поля, requiredFields и compatibility notes источника перенесены в dataContracts.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["entity","fields","requiredFields","compatibilityNotes"],"requiredPayloadPath":"dataContracts"}'::jsonb, '{"artifactType":"DATA_CONTRACTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('data-contract-citation-coverage-validator', 'Покрытие источниками контрактов данных', 'Проверяет field-level citations для documentTitle, dataContracts[].entity, dataContracts[].fields[].name и dataContracts[].fields[].type.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","dataContracts[].entity","dataContracts[].fields[].name","dataContracts[].fields[].type"]}'::jsonb, '{"artifactType":"DATA_CONTRACTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('data-contract-format-contract-validator', 'Markdown-контракт контрактов данных', 'Проверяет итоговый markdown: заголовок, раздел Сущности и таблицы полей.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Сущности","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"DATA_CONTRACTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('data-contracts-required-fields-validator', 'Обязательные поля контрактов данных', 'Проверяет documentTitle, dataContracts, entity и fields[].name/type.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","dataContracts","dataContracts[].entity","dataContracts[].fields","dataContracts[].fields[].name","dataContracts[].fields[].type"]}'::jsonb, '{"artifactType":"DATA_CONTRACTS_PAGE"}'::jsonb, 'STABLE'),
        ('data-contract-field-schema-validator', 'Схема полей контрактов данных', 'Проверяет уникальность entity, fields[].name/type и согласованность requiredFields с fields.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueEntities":true,"uniqueFields":true,"requiredFieldsMustExist":true}'::jsonb, '{"artifactType":"DATA_CONTRACTS_PAGE"}'::jsonb, 'STABLE'),
        ('data-contract-source-coverage-validator', 'Покрытие исходных контрактов данных', 'Проверяет, что явные DTO, схемы, поля, requiredFields и compatibility notes источника перенесены в dataContracts.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["entity","fields","requiredFields","compatibilityNotes"],"requiredPayloadPath":"dataContracts"}'::jsonb, '{"artifactType":"DATA_CONTRACTS_PAGE"}'::jsonb, 'STABLE'),
        ('data-contract-citation-coverage-validator', 'Покрытие источниками контрактов данных', 'Проверяет field-level citations для documentTitle, dataContracts[].entity, dataContracts[].fields[].name и dataContracts[].fields[].type.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","dataContracts[].entity","dataContracts[].fields[].name","dataContracts[].fields[].type"]}'::jsonb, '{"artifactType":"DATA_CONTRACTS_PAGE"}'::jsonb, 'STABLE'),
        ('data-contract-format-contract-validator', 'Markdown-контракт контрактов данных', 'Проверяет итоговый markdown: заголовок, раздел Сущности и таблицы полей.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Сущности","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"DATA_CONTRACTS_PAGE"}'::jsonb, 'STABLE')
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
    'data-contracts-page',
    'Контракты данных',
    'Самостоятельный artifact-agent шаблон: извлекает DTO, JSON/XML-схемы, payload-контракты, поля, обязательность, ограничения и совместимость, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    'DATA_CONTRACTS_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "DATA_CONTRACT", "API_CONTRACT", "INTEGRATION_EVENT", "INTEGRATION_FLOW", "REQUIREMENT", "BUSINESS_RULE", "CONFIGURATION", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractDataContracts": true,
        "preserveFields": true,
        "preserveRequiredFields": true,
        "preserveCompatibilityNotes": true,
        "primaryArtifact": "DATA_CONTRACTS_PAGE"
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
WHERE contract.artifact_type = 'DATA_CONTRACTS_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'DATA_CONTRACTS_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Контракты данных',
    description = 'Самостоятельный artifact-agent шаблон: извлекает DTO, JSON/XML-схемы, payload-контракты, поля, обязательность, ограничения и совместимость, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'DATA_CONTRACTS_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "DATA_CONTRACT", "API_CONTRACT", "INTEGRATION_EVENT", "INTEGRATION_FLOW", "REQUIREMENT", "BUSINESS_RULE", "CONFIGURATION", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractDataContracts": true,
        "preserveFields": true,
        "preserveRequiredFields": true,
        "preserveCompatibilityNotes": true,
        "primaryArtifact": "DATA_CONTRACTS_PAGE"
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
WHERE template.key = 'data-contracts-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '1.9.0', 0),
        ('data-contract-specialist', '1.0.0', 10),
        ('data-contract-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('data-contract-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'data-contracts-page'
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
        ('data-contracts-required-fields-validator', 10),
        ('data-contract-field-schema-validator', 20),
        ('data-contract-source-coverage-validator', 30),
        ('data-contract-citation-coverage-validator', 40),
        ('data-contract-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'data-contracts-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
