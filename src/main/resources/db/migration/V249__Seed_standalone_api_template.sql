-- Moves the "API" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'API_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "endpoints", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "endpoints": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "method", "path", "responseFields"],
            "properties": {
              "id": { "type": "string" },
              "title": { "type": "string" },
              "method": { "type": "string" },
              "path": { "type": "string" },
              "description": { "type": "string" },
              "auth": { "type": "string" },
              "requestFields": {
                "type": "array",
                "items": {
                  "type": "object",
                  "required": ["name", "type"],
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
              "responseFields": {
                "type": "array",
                "items": {
                  "type": "object",
                  "required": ["name", "type"],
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
              "statusCodes": { "type": "array" },
              "validationRules": { "type": "array" },
              "examples": { "type": "array" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "apiConfidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# API: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payments API",
        "summary": "Endpoint for payment creation.",
        "endpoints": [
          {
            "id": "API-001",
            "title": "Create payment",
            "method": "POST",
            "path": "/payments",
            "description": "Creates a payment.",
            "auth": "Bearer token",
            "requestFields": [
              {
                "name": "amount",
                "type": "DECIMAL",
                "required": true,
                "description": "Payment amount.",
                "sourcePath": "Payments API",
                "sourceSnippet": "Request: amount DECIMAL",
                "sourceCitationIds": []
              }
            ],
            "responseFields": [
              {
                "name": "paymentId",
                "type": "UUID",
                "required": true,
                "description": "Payment identifier.",
                "sourcePath": "Payments API",
                "sourceSnippet": "Response 201: paymentId UUID",
                "sourceCitationIds": []
              }
            ],
            "statusCodes": [
              {
                "code": "201",
                "description": "Payment created.",
                "sourcePath": "Payments API",
                "sourceSnippet": "Response 201",
                "sourceCitationIds": []
              }
            ],
            "validationRules": ["amount is required"],
            "examples": [],
            "sourcePath": "Payments API",
            "sourceSnippet": "POST /payments: creates payment.",
            "apiConfidence": 0.88,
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
            'api-contract-specialist',
            'API',
            'Извлекает API endpoints, HTTP methods, request/response contracts, status codes, validation rules и examples без запуска окна "Декомпозиция".',
            'EXTRACTION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["API_CONTRACT","method","path","requestFields","responseFields","statusCodes","validationRules","examples","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["endpoints","openQuestions"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'api-contract-normalizer',
            'Нормализация API',
            'Нормализует API-id, HTTP method, path, requestFields, responseFields, statusCodes и confidence.',
            'FORMATION',
            '{"requires":["endpoints.method","endpoints.path","endpoints.responseFields.name"]}'::jsonb,
            '{"patchFields":["endpoints.id","endpoints.method","endpoints.path","endpoints.requestFields","endpoints.responseFields","endpoints.statusCodes","endpoints.apiConfidence"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'api-markdown-writer',
            'Markdown-страница API',
            'Формирует итоговую markdown-страницу API с endpoints, request/response fields, status codes, validation rules, examples и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","endpoints"]}'::jsonb,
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
        ('api-contract-specialist', 'API', 'Извлекает API endpoints, HTTP methods, request/response contracts, status codes, validation rules и examples без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["API_CONTRACT","method","path","requestFields","responseFields","statusCodes","validationRules","examples","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["endpoints","openQuestions"]}'::jsonb, 'STABLE'),
        ('api-contract-normalizer', 'Нормализация API', 'Нормализует API-id, HTTP method, path, requestFields, responseFields, statusCodes и confidence.', 'FORMATION', '{"requires":["endpoints.method","endpoints.path","endpoints.responseFields.name"]}'::jsonb, '{"patchFields":["endpoints.id","endpoints.method","endpoints.path","endpoints.requestFields","endpoints.responseFields","endpoints.statusCodes","endpoints.apiConfidence"]}'::jsonb, 'STABLE'),
        ('api-markdown-writer', 'Markdown-страница API', 'Формирует итоговую markdown-страницу API с endpoints, request/response fields, status codes, validation rules, examples и источниками.', 'FORMATTING', '{"requires":["documentTitle","endpoints"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '1.7.0',
            $$Разбери исходную страницу как структурный источник для артефакта "API". Сохраняй заголовки, строки с method/path/request/response/status, sourcePath и короткий sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для извлечения API_CONTRACT.$$,
            $$[{"input":{"title":"Payments API","content":"POST /payments: Request amount DECIMAL. Response 201 paymentId UUID."},"output":{"sourceSignals":["POST","/payments","amount","paymentId"]}}]$$::jsonb,
            $$[{"name":"сохраняет API contract","assertions":["method не теряется","path не теряется","response field остается в sourceSnippet"]}]$$::jsonb,
            'Standalone document structure skill version for API artifact generation.',
            'STABLE'
        ),
        (
            'api-contract-specialist',
            '1.0.0',
            $$Извлекай API endpoints как endpoints. Для каждого endpoint верни id, title, method, path, description, auth, requestFields, responseFields, statusCodes, validationRules, examples, sourcePath, sourceSnippet и apiConfidence. Не придумывай request/response fields, status codes, auth и validation rules без источника; спорные места выноси в openQuestions.$$,
            $$[{"input":{"content":"POST /payments: Request amount DECIMAL. Response 201: paymentId UUID, status STRING."},"output":{"endpoints":[{"method":"POST","path":"/payments","requestFields":[{"name":"amount","type":"DECIMAL"}],"responseFields":[{"name":"paymentId","type":"UUID"},{"name":"status","type":"STRING"}],"statusCodes":[{"code":"201"}]}]}}]$$::jsonb,
            $$[{"name":"извлекает endpoint и response contract","assertions":["method/path заполнены","responseFields подтверждены источником","statusCodes содержат HTTP-код"]}]$$::jsonb,
            'Initial standalone API contract specialist skill.',
            'STABLE'
        ),
        (
            'api-contract-normalizer',
            '1.0.0',
            $$Нормализуй endpoints: id должен идти как API-001, API-002; method приводи к GET, POST, PUT, PATCH, DELETE, HEAD или OPTIONS; path должен начинаться с "/"; requestFields[].name и responseFields[].name не должны дублироваться; statusCodes[].code должен быть HTTP-кодом; apiConfidence держи в диапазоне 0..1.$$,
            $$[{"input":{"endpoints":[{"method":"post","path":"/payments","responseFields":[{"name":"paymentId"}]}]},"output":{"endpoints":[{"id":"API-001","method":"POST","apiConfidence":0.75}]}}]$$::jsonb,
            $$[{"name":"нормализует API contract","assertions":["id заполнен","method нормализован","responseFields без дублей"]}]$$::jsonb,
            'Initial standalone API contract normalizer skill.',
            'STABLE'
        ),
        (
            'api-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу API. Используй заголовок "# API: {documentTitle}", раздел "## Сводка", раздел "## Endpoints" с method, path, auth, requestFields, responseFields, statusCodes, validationRules и examples, затем "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payments API","endpoints":[{"id":"API-001","method":"POST","path":"/payments","responseFields":[{"name":"paymentId","type":"UUID"}]}]},"output":"# API: Payments API\n\n## Endpoints\n\n### API-001 — POST /payments"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Endpoints","каждый method/path выведен","responseFields выведены таблицей"]}]$$::jsonb,
            'Initial standalone API markdown writer skill.',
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
        ('api-required-fields-validator', 'Обязательные поля API', 'Проверяет documentTitle, endpoints, method, path и response contract.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","endpoints","endpoints[].method","endpoints[].path","endpoints[].responseFields"]}'::jsonb, '{"artifactType":"API_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('api-request-response-contract-validator', 'Контракт request/response API', 'Проверяет requestFields/responseFields name/type, отсутствие дублей и корректность statusCodes.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueFields":true,"requiredFieldType":true,"validStatusCodes":true}'::jsonb, '{"artifactType":"API_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('api-source-coverage-validator', 'Покрытие исходных API', 'Проверяет, что явные method/path endpoints источника перенесены в endpoints.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["method","path","request","response"],"requiredPayloadPath":"endpoints"}'::jsonb, '{"artifactType":"API_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('api-citation-coverage-validator', 'Покрытие источниками API', 'Проверяет field-level citations для documentTitle, endpoints[].method, endpoints[].path и endpoints[].responseFields[].name.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","endpoints[].method","endpoints[].path","endpoints[].responseFields[].name"]}'::jsonb, '{"artifactType":"API_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('api-format-contract-validator', 'Markdown-контракт API', 'Проверяет итоговый markdown: заголовок, раздел Endpoints и таблицы request/response fields.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Endpoints","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"API_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('api-required-fields-validator', 'Обязательные поля API', 'Проверяет documentTitle, endpoints, method, path и response contract.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","endpoints","endpoints[].method","endpoints[].path","endpoints[].responseFields"]}'::jsonb, '{"artifactType":"API_PAGE"}'::jsonb, 'STABLE'),
        ('api-request-response-contract-validator', 'Контракт request/response API', 'Проверяет requestFields/responseFields name/type, отсутствие дублей и корректность statusCodes.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueFields":true,"requiredFieldType":true,"validStatusCodes":true}'::jsonb, '{"artifactType":"API_PAGE"}'::jsonb, 'STABLE'),
        ('api-source-coverage-validator', 'Покрытие исходных API', 'Проверяет, что явные method/path endpoints источника перенесены в endpoints.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["method","path","request","response"],"requiredPayloadPath":"endpoints"}'::jsonb, '{"artifactType":"API_PAGE"}'::jsonb, 'STABLE'),
        ('api-citation-coverage-validator', 'Покрытие источниками API', 'Проверяет field-level citations для documentTitle, endpoints[].method, endpoints[].path и endpoints[].responseFields[].name.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","endpoints[].method","endpoints[].path","endpoints[].responseFields[].name"]}'::jsonb, '{"artifactType":"API_PAGE"}'::jsonb, 'STABLE'),
        ('api-format-contract-validator', 'Markdown-контракт API', 'Проверяет итоговый markdown: заголовок, раздел Endpoints и таблицы request/response fields.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Endpoints","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"API_PAGE"}'::jsonb, 'STABLE')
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
    'api-page',
    'API',
    'Самостоятельный artifact-agent шаблон: извлекает endpoints, методы, request/response contracts, status codes, правила валидации и примеры, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    'API_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "API_CONTRACT", "DATA_CONTRACT", "INTEGRATION_FLOW", "INTEGRATION_EVENT", "WORKFLOW", "REQUIREMENT", "BUSINESS_RULE", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractApiContracts": true,
        "preserveRequestResponse": true,
        "preserveStatusCodes": true,
        "preserveValidationRules": true,
        "primaryArtifact": "API_PAGE"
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
WHERE contract.artifact_type = 'API_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'API_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'API',
    description = 'Самостоятельный artifact-agent шаблон: извлекает endpoints, методы, request/response contracts, status codes, правила валидации и примеры, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'API_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "API_CONTRACT", "DATA_CONTRACT", "INTEGRATION_FLOW", "INTEGRATION_EVENT", "WORKFLOW", "REQUIREMENT", "BUSINESS_RULE", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractApiContracts": true,
        "preserveRequestResponse": true,
        "preserveStatusCodes": true,
        "preserveValidationRules": true,
        "primaryArtifact": "API_PAGE"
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
WHERE template.key = 'api-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '1.7.0', 0),
        ('api-contract-specialist', '1.0.0', 10),
        ('api-contract-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('api-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'api-page'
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
        ('api-required-fields-validator', 10),
        ('api-request-response-contract-validator', 20),
        ('api-source-coverage-validator', 30),
        ('api-citation-coverage-validator', 40),
        ('api-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'api-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
