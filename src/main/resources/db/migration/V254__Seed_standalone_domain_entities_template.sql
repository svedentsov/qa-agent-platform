-- Moves the "Доменные сущности" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'DOMAIN_ENTITIES_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "domainEntities", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "domainEntities": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "entity", "attributes", "relationships"],
            "properties": {
              "id": { "type": "string" },
              "entity": { "type": "string" },
              "displayName": { "type": "string" },
              "entityType": { "type": "string" },
              "identifiers": { "type": "array" },
              "attributes": {
                "type": "array",
                "items": {
                  "type": "object",
                  "required": ["name"],
                  "properties": {
                    "name": { "type": "string" },
                    "type": { "type": "string" },
                    "required": { "type": "boolean" },
                    "description": { "type": "string" },
                    "sourcePath": { "type": "string" },
                    "sourceSnippet": { "type": "string" },
                    "sourceCitationIds": { "type": "array" }
                  }
                }
              },
              "relationships": {
                "type": "array",
                "items": {
                  "type": "object",
                  "required": ["target"],
                  "properties": {
                    "target": { "type": "string" },
                    "relationshipType": { "type": "string" },
                    "description": { "type": "string" },
                    "cardinality": { "type": "string" },
                    "sourcePath": { "type": "string" },
                    "sourceSnippet": { "type": "string" },
                    "sourceCitationIds": { "type": "array" }
                  }
                }
              },
              "responsibilities": { "type": "array" },
              "lifecycleStates": { "type": "array" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "entityConfidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Доменные сущности: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Domain Model",
        "summary": "Domain entities for payment processing.",
        "domainEntities": [
          {
            "id": "ENT-001",
            "entity": "Payment",
            "displayName": "Payment",
            "entityType": "ENTITY",
            "identifiers": ["paymentId"],
            "attributes": [
              {
                "name": "paymentId",
                "type": "UUID",
                "required": true,
                "description": "Payment identifier.",
                "sourcePath": "Payment Domain Model",
                "sourceSnippet": "Entity Payment: identifier paymentId; attributes paymentId UUID required.",
                "sourceCitationIds": []
              }
            ],
            "relationships": [
              {
                "target": "Order",
                "relationshipType": "REFERENCES",
                "description": "Payment relates to Order by orderId.",
                "cardinality": "",
                "sourcePath": "Payment Domain Model",
                "sourceSnippet": "Payment relates to Order by orderId.",
                "sourceCitationIds": []
              }
            ],
            "responsibilities": ["tracks payment amount and status"],
            "lifecycleStates": ["CREATED", "CONFIRMED"],
            "sourcePath": "Payment Domain Model",
            "sourceSnippet": "Entity Payment: identifier paymentId; attributes paymentId UUID required.",
            "entityConfidence": 0.9,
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
            'domain-entity-mapper',
            'Доменные сущности',
            'Выделяет доменные сущности, идентификаторы, атрибуты и связи сущностей без запуска окна "Декомпозиция".',
            'EXTRACTION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["DOMAIN_ENTITY","entity","identifiers","attributes","relationships","responsibilities","lifecycleStates","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["domainEntities","openQuestions"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'domain-entity-normalizer',
            'Нормализация доменных сущностей',
            'Нормализует ENT-id, entityType, identifiers, attributes, relationships и entityConfidence.',
            'FORMATION',
            '{"requires":["domainEntities.entity"]}'::jsonb,
            '{"patchFields":["domainEntities.id","domainEntities.entityType","domainEntities.identifiers","domainEntities.attributes","domainEntities.relationships","domainEntities.entityConfidence"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'domain-entity-markdown-writer',
            'Markdown-страница доменных сущностей',
            'Формирует итоговую markdown-страницу доменных сущностей с идентификаторами, атрибутами, связями, ответственностями и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","domainEntities"]}'::jsonb,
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
        ('domain-entity-mapper', 'Доменные сущности', 'Выделяет доменные сущности, идентификаторы, атрибуты и связи сущностей без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["DOMAIN_ENTITY","entity","identifiers","attributes","relationships","responsibilities","lifecycleStates","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["domainEntities","openQuestions"]}'::jsonb, 'STABLE'),
        ('domain-entity-normalizer', 'Нормализация доменных сущностей', 'Нормализует ENT-id, entityType, identifiers, attributes, relationships и entityConfidence.', 'FORMATION', '{"requires":["domainEntities.entity"]}'::jsonb, '{"patchFields":["domainEntities.id","domainEntities.entityType","domainEntities.identifiers","domainEntities.attributes","domainEntities.relationships","domainEntities.entityConfidence"]}'::jsonb, 'STABLE'),
        ('domain-entity-markdown-writer', 'Markdown-страница доменных сущностей', 'Формирует итоговую markdown-страницу доменных сущностей с идентификаторами, атрибутами, связями, ответственностями и источниками.', 'FORMATTING', '{"requires":["documentTitle","domainEntities"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '2.2.0',
            $$Разбери исходную страницу как структурный источник для артефакта "Доменные сущности". Сохраняй заголовки, строки с domain entity, entity, aggregate, value object, identifier, attribute, relationship, responsibilities, lifecycle states, sourcePath и короткий sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для извлечения доменной модели.$$,
            $$[{"input":{"title":"Payment Domain Model","content":"Entity Payment: identifier paymentId; attributes paymentId UUID required; relates to Order."},"output":{"sourceSignals":["Payment","paymentId","Order"]}}]$$::jsonb,
            $$[{"name":"сохраняет доменную модель","assertions":["entity не теряется","identifier не теряется","relationship target не теряется"]}]$$::jsonb,
            'Standalone document structure skill version for domain entities artifact generation.',
            'STABLE'
        ),
        (
            'domain-entity-mapper',
            '1.0.0',
            $$Извлекай доменные сущности, роли, агрегаты, value objects, сервисы и системы как domainEntities. Для каждой сущности верни id, entity, displayName, entityType, identifiers, attributes, relationships, responsibilities, lifecycleStates, sourcePath, sourceSnippet и entityConfidence. Не придумывай сущности, атрибуты и связи без источника; спорные места выноси в openQuestions.$$,
            $$[{"input":{"content":"Entity Payment: identifier paymentId; attributes paymentId UUID required, amount DECIMAL; relates to Order by orderId."},"output":{"domainEntities":[{"entity":"Payment","identifiers":["paymentId"],"attributes":[{"name":"paymentId","type":"UUID","required":true},{"name":"amount","type":"DECIMAL"}],"relationships":[{"target":"Order","relationshipType":"REFERENCES"}]}]}}]$$::jsonb,
            $$[{"name":"извлекает entity и связи","assertions":["domainEntities[].entity заполнена","attributes[].name подтверждены источником","relationships[].target подтвержден источником"]}]$$::jsonb,
            'Initial standalone domain entity mapper skill.',
            'STABLE'
        ),
        (
            'domain-entity-normalizer',
            '1.0.0',
            $$Нормализуй domainEntities: id должен идти как ENT-001, ENT-002; entityType используй из ENTITY, AGGREGATE, VALUE_OBJECT, ACTOR, ROLE, SERVICE, SYSTEM, PROCESS, DOCUMENT, UNKNOWN; relationshipType используй из ASSOCIATION, OWNS, BELONGS_TO, REFERENCES, USES, CREATES, UPDATES; identifiers должны ссылаться на явные идентификаторы или id-like attributes; entityConfidence держи в диапазоне 0..1.$$,
            $$[{"input":{"domainEntities":[{"entity":"Payment","attributes":[{"name":"paymentId","type":"UUID"}],"relationships":[{"target":"Order","type":"reference"}]}]},"output":{"domainEntities":[{"id":"ENT-001","entityType":"ENTITY","identifiers":["paymentId"],"relationships":[{"relationshipType":"REFERENCES"}],"entityConfidence":0.75}]}}]$$::jsonb,
            $$[{"name":"нормализует доменную сущность","assertions":["id заполнен","entityType нормализован","relationshipType нормализован"]}]$$::jsonb,
            'Initial standalone domain entity normalizer skill.',
            'STABLE'
        ),
        (
            'domain-entity-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу доменных сущностей. Используй заголовок "# Доменные сущности: {documentTitle}", раздел "## Сводка", раздел "## Сущности" с каждой entity, таблицу "Атрибуты" с name, type, required, description и sourcePath, таблицу "Связи" с target, relationshipType, description, cardinality и sourcePath, затем "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payment Domain Model","domainEntities":[{"id":"ENT-001","entity":"Payment","attributes":[{"name":"paymentId","type":"UUID"}],"relationships":[{"target":"Order","relationshipType":"REFERENCES"}]}]},"output":"# Доменные сущности: Payment Domain Model\n\n## Сущности\n\n### ENT-001 - Payment"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Сущности","каждая entity выведена","attributes и relationships выведены таблицами"]}]$$::jsonb,
            'Initial standalone domain entity markdown writer skill.',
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
        ('domain-entities-required-fields-validator', 'Обязательные поля доменных сущностей', 'Проверяет documentTitle, domainEntities, entity, attributes[].name и relationships[].target.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","domainEntities","domainEntities[].entity"]}'::jsonb, '{"artifactType":"DOMAIN_ENTITIES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('domain-entity-contract-validator', 'Контракт доменных сущностей', 'Проверяет уникальность entity, уникальность attributes и согласованность identifiers.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueEntities":true,"uniqueAttributes":true,"identifiersShouldBeDeclared":true,"minEntityConfidence":0.5}'::jsonb, '{"artifactType":"DOMAIN_ENTITIES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('domain-entity-source-coverage-validator', 'Покрытие исходных доменных сущностей', 'Проверяет, что явные сущности, идентификаторы, атрибуты и связи источника перенесены в domainEntities.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["entity","identifiers","attributes","relationships"],"requiredPayloadPath":"domainEntities"}'::jsonb, '{"artifactType":"DOMAIN_ENTITIES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('domain-entity-citation-coverage-validator', 'Покрытие источниками доменных сущностей', 'Проверяет field-level citations для documentTitle, domainEntities[].entity, attributes[].name и relationships[].target.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","domainEntities[].entity","domainEntities[].attributes[].name","domainEntities[].relationships[].target"]}'::jsonb, '{"artifactType":"DOMAIN_ENTITIES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('domain-entity-format-contract-validator', 'Markdown-контракт доменных сущностей', 'Проверяет итоговый markdown: заголовок, раздел Сущности и таблицы атрибутов/связей.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Сущности","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"DOMAIN_ENTITIES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('domain-entities-required-fields-validator', 'Обязательные поля доменных сущностей', 'Проверяет documentTitle, domainEntities, entity, attributes[].name и relationships[].target.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","domainEntities","domainEntities[].entity"]}'::jsonb, '{"artifactType":"DOMAIN_ENTITIES_PAGE"}'::jsonb, 'STABLE'),
        ('domain-entity-contract-validator', 'Контракт доменных сущностей', 'Проверяет уникальность entity, уникальность attributes и согласованность identifiers.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueEntities":true,"uniqueAttributes":true,"identifiersShouldBeDeclared":true,"minEntityConfidence":0.5}'::jsonb, '{"artifactType":"DOMAIN_ENTITIES_PAGE"}'::jsonb, 'STABLE'),
        ('domain-entity-source-coverage-validator', 'Покрытие исходных доменных сущностей', 'Проверяет, что явные сущности, идентификаторы, атрибуты и связи источника перенесены в domainEntities.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["entity","identifiers","attributes","relationships"],"requiredPayloadPath":"domainEntities"}'::jsonb, '{"artifactType":"DOMAIN_ENTITIES_PAGE"}'::jsonb, 'STABLE'),
        ('domain-entity-citation-coverage-validator', 'Покрытие источниками доменных сущностей', 'Проверяет field-level citations для documentTitle, domainEntities[].entity, attributes[].name и relationships[].target.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","domainEntities[].entity","domainEntities[].attributes[].name","domainEntities[].relationships[].target"]}'::jsonb, '{"artifactType":"DOMAIN_ENTITIES_PAGE"}'::jsonb, 'STABLE'),
        ('domain-entity-format-contract-validator', 'Markdown-контракт доменных сущностей', 'Проверяет итоговый markdown: заголовок, раздел Сущности и таблицы атрибутов/связей.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Сущности","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"DOMAIN_ENTITIES_PAGE"}'::jsonb, 'STABLE')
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
    'domain-entities-page',
    'Доменные сущности',
    'Самостоятельный artifact-agent шаблон: выделяет доменные сущности, идентификаторы, атрибуты и связи, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    'DOMAIN_ENTITIES_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "DATA_CONTRACT", "API_CONTRACT", "INTEGRATION_EVENT", "INTEGRATION_FLOW", "WORKFLOW", "BUSINESS_RULE", "REQUIREMENT", "CONFIGURATION", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractDomainEntities": true,
        "preserveIdentifiers": true,
        "preserveAttributes": true,
        "preserveRelationships": true,
        "primaryArtifact": "DOMAIN_ENTITIES_PAGE"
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
WHERE contract.artifact_type = 'DOMAIN_ENTITIES_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'DOMAIN_ENTITIES_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Доменные сущности',
    description = 'Самостоятельный artifact-agent шаблон: выделяет доменные сущности, идентификаторы, атрибуты и связи, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'DOMAIN_ENTITIES_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "DATA_CONTRACT", "API_CONTRACT", "INTEGRATION_EVENT", "INTEGRATION_FLOW", "WORKFLOW", "BUSINESS_RULE", "REQUIREMENT", "CONFIGURATION", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractDomainEntities": true,
        "preserveIdentifiers": true,
        "preserveAttributes": true,
        "preserveRelationships": true,
        "primaryArtifact": "DOMAIN_ENTITIES_PAGE"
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
WHERE template.key = 'domain-entities-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '2.2.0', 0),
        ('domain-entity-mapper', '1.0.0', 10),
        ('domain-entity-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('domain-entity-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'domain-entities-page'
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
        ('domain-entities-required-fields-validator', 10),
        ('domain-entity-contract-validator', 20),
        ('domain-entity-source-coverage-validator', 30),
        ('domain-entity-citation-coverage-validator', 40),
        ('domain-entity-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'domain-entities-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
