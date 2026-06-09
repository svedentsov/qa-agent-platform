-- Moves the "Конфигурации" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'CONFIGURATIONS_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "configurations", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "configurations": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "parameter", "defaultValue", "allowedValues", "impact"],
            "properties": {
              "id": { "type": "string" },
              "parameter": { "type": "string" },
              "displayName": { "type": "string" },
              "configurationType": { "type": "string" },
              "environment": { "type": "string" },
              "scope": { "type": "string" },
              "defaultValue": { "type": "string" },
              "allowedValues": { "type": "array" },
              "valueType": { "type": "string" },
              "impact": { "type": "string" },
              "limits": { "type": "array" },
              "rolloutRules": { "type": "array" },
              "risks": { "type": "array" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "configurationConfidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Конфигурации: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Configuration",
        "summary": "Feature flag for retry behavior.",
        "configurations": [
          {
            "id": "CFG-001",
            "parameter": "payment.retry.enabled",
            "displayName": "Payment retry",
            "configurationType": "FEATURE_FLAG",
            "environment": "prod",
            "scope": "Payment Service",
            "defaultValue": "true",
            "allowedValues": ["true", "false"],
            "valueType": "BOOLEAN",
            "impact": "Enables retry attempts for payment timeout.",
            "limits": [],
            "rolloutRules": [],
            "risks": [],
            "sourcePath": "Payment Configuration",
            "sourceSnippet": "Feature flag payment.retry.enabled default true allowed true,false.",
            "configurationConfidence": 0.88,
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
            'configuration-specialist',
            'Конфигурации',
            'Извлекает feature flags, параметры окружений, значения по умолчанию, допустимые значения, лимиты, переключатели и поведение, зависящее от конфигурации, без запуска окна "Декомпозиция".',
            'EXTRACTION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["CONFIGURATION","parameter","defaultValue","allowedValues","impact","limits","rolloutRules","risks","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["configurations","openQuestions"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'configuration-normalizer',
            'Нормализация конфигураций',
            'Нормализует CFG-id, parameter, configurationType, allowedValues, valueType и confidence.',
            'FORMATION',
            '{"requires":["configurations.parameter","configurations.defaultValue","configurations.impact"]}'::jsonb,
            '{"patchFields":["configurations.id","configurations.configurationType","configurations.allowedValues","configurations.valueType","configurations.configurationConfidence"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'configuration-markdown-writer',
            'Markdown-страница конфигураций',
            'Формирует итоговую markdown-страницу конфигураций с параметрами, дефолтами, allowed values, impact, лимитами, rollout rules, рисками и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","configurations"]}'::jsonb,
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
        ('configuration-specialist', 'Конфигурации', 'Извлекает feature flags, параметры окружений, значения по умолчанию, допустимые значения, лимиты, переключатели и поведение, зависящее от конфигурации, без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["CONFIGURATION","parameter","defaultValue","allowedValues","impact","limits","rolloutRules","risks","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["configurations","openQuestions"]}'::jsonb, 'STABLE'),
        ('configuration-normalizer', 'Нормализация конфигураций', 'Нормализует CFG-id, parameter, configurationType, allowedValues, valueType и confidence.', 'FORMATION', '{"requires":["configurations.parameter","configurations.defaultValue","configurations.impact"]}'::jsonb, '{"patchFields":["configurations.id","configurations.configurationType","configurations.allowedValues","configurations.valueType","configurations.configurationConfidence"]}'::jsonb, 'STABLE'),
        ('configuration-markdown-writer', 'Markdown-страница конфигураций', 'Формирует итоговую markdown-страницу конфигураций с параметрами, дефолтами, allowed values, impact, лимитами, rollout rules, рисками и источниками.', 'FORMATTING', '{"requires":["documentTitle","configurations"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '1.8.0',
            $$Разбери исходную страницу как структурный источник для артефакта "Конфигурации". Сохраняй заголовки, строки с config/setting/parameter/feature flag/default/allowed/limit/impact, sourcePath и короткий sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для извлечения CONFIGURATION.$$,
            $$[{"input":{"title":"Payment Configuration","content":"Feature flag payment.retry.enabled default true allowed true,false."},"output":{"sourceSignals":["payment.retry.enabled","true","false"]}}]$$::jsonb,
            $$[{"name":"сохраняет configuration contract","assertions":["parameter не теряется","defaultValue не теряется","impact остается в sourceSnippet"]}]$$::jsonb,
            'Standalone document structure skill version for configurations artifact generation.',
            'STABLE'
        ),
        (
            'configuration-specialist',
            '1.0.0',
            $$Извлекай feature flags, параметры окружений, значения по умолчанию, допустимые значения, лимиты, переключатели и поведение, зависящее от конфигурации, как configurations. Для каждой настройки верни id, parameter, displayName, configurationType, environment, scope, defaultValue, allowedValues, valueType, impact, limits, rolloutRules, risks, sourcePath, sourceSnippet и configurationConfidence. Не придумывай значения, лимиты и impact без источника; спорные места выноси в openQuestions.$$,
            $$[{"input":{"content":"Feature flag payment.retry.enabled: default true; allowed true,false; impact enables retry attempts."},"output":{"configurations":[{"parameter":"payment.retry.enabled","configurationType":"FEATURE_FLAG","defaultValue":"true","allowedValues":["true","false"],"impact":"enables retry attempts"}]}}]$$::jsonb,
            $$[{"name":"извлекает feature flag и контракт значений","assertions":["parameter заполнен","defaultValue и allowedValues подтверждены источником","impact подтвержден источником"]}]$$::jsonb,
            'Initial standalone configuration specialist skill.',
            'STABLE'
        ),
        (
            'configuration-normalizer',
            '1.0.0',
            $$Нормализуй configurations: id должен идти как CFG-001, CFG-002; configurationType приводи к FEATURE_FLAG, PARAMETER, LIMIT, ENVIRONMENT или TOGGLE; valueType приводи к BOOLEAN, NUMBER, STRING, JSON, DURATION, ENUM или UNKNOWN; allowedValues не должны дублироваться; configurationConfidence держи в диапазоне 0..1.$$,
            $$[{"input":{"configurations":[{"parameter":"payment.retry.enabled","defaultValue":"true","allowedValues":["true","false"]}]},"output":{"configurations":[{"id":"CFG-001","configurationType":"FEATURE_FLAG","valueType":"BOOLEAN","configurationConfidence":0.75}]}}]$$::jsonb,
            $$[{"name":"нормализует configuration contract","assertions":["id заполнен","allowedValues без дублей","valueType нормализован"]}]$$::jsonb,
            'Initial standalone configuration normalizer skill.',
            'STABLE'
        ),
        (
            'configuration-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу конфигураций. Используй заголовок "# Конфигурации: {documentTitle}", раздел "## Сводка", раздел "## Параметры" с parameter, type, defaultValue, allowedValues, environment, scope, impact и sourcePath, затем "## Лимиты", "## Правила rollout", "## Риски", "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payment Configuration","configurations":[{"id":"CFG-001","parameter":"payment.retry.enabled","defaultValue":"true","allowedValues":["true","false"],"impact":"enables retry attempts"}]},"output":"# Конфигурации: Payment Configuration\n\n## Параметры\n\n| CFG-001 | payment.retry.enabled |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Параметры","каждый parameter выведен","defaultValue и impact выведены таблицей"]}]$$::jsonb,
            'Initial standalone configuration markdown writer skill.',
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
        ('configurations-required-fields-validator', 'Обязательные поля конфигураций', 'Проверяет documentTitle, configurations, parameter, defaultValue/allowedValues и impact.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","configurations","configurations[].parameter","configurations[].defaultValue","configurations[].allowedValues","configurations[].impact"]}'::jsonb, '{"artifactType":"CONFIGURATIONS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('configuration-value-contract-validator', 'Контракт значений конфигураций', 'Проверяет уникальность parameter, allowedValues и согласованность defaultValue с allowedValues.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueParameters":true,"uniqueAllowedValues":true,"defaultMustBeAllowed":true}'::jsonb, '{"artifactType":"CONFIGURATIONS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('configuration-source-coverage-validator', 'Покрытие исходных конфигураций', 'Проверяет, что явные feature flags, параметры, defaults, allowed values и impact источника перенесены в configurations.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["parameter","defaultValue","allowedValues","impact"],"requiredPayloadPath":"configurations"}'::jsonb, '{"artifactType":"CONFIGURATIONS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('configuration-citation-coverage-validator', 'Покрытие источниками конфигураций', 'Проверяет field-level citations для documentTitle, configurations[].parameter, configurations[].defaultValue и configurations[].impact.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","configurations[].parameter","configurations[].defaultValue","configurations[].impact"]}'::jsonb, '{"artifactType":"CONFIGURATIONS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('configuration-format-contract-validator', 'Markdown-контракт конфигураций', 'Проверяет итоговый markdown: заголовок, раздел Параметры и таблицу конфигураций.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Параметры","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"CONFIGURATIONS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('configurations-required-fields-validator', 'Обязательные поля конфигураций', 'Проверяет documentTitle, configurations, parameter, defaultValue/allowedValues и impact.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","configurations","configurations[].parameter","configurations[].defaultValue","configurations[].allowedValues","configurations[].impact"]}'::jsonb, '{"artifactType":"CONFIGURATIONS_PAGE"}'::jsonb, 'STABLE'),
        ('configuration-value-contract-validator', 'Контракт значений конфигураций', 'Проверяет уникальность parameter, allowedValues и согласованность defaultValue с allowedValues.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueParameters":true,"uniqueAllowedValues":true,"defaultMustBeAllowed":true}'::jsonb, '{"artifactType":"CONFIGURATIONS_PAGE"}'::jsonb, 'STABLE'),
        ('configuration-source-coverage-validator', 'Покрытие исходных конфигураций', 'Проверяет, что явные feature flags, параметры, defaults, allowed values и impact источника перенесены в configurations.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["parameter","defaultValue","allowedValues","impact"],"requiredPayloadPath":"configurations"}'::jsonb, '{"artifactType":"CONFIGURATIONS_PAGE"}'::jsonb, 'STABLE'),
        ('configuration-citation-coverage-validator', 'Покрытие источниками конфигураций', 'Проверяет field-level citations для documentTitle, configurations[].parameter, configurations[].defaultValue и configurations[].impact.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","configurations[].parameter","configurations[].defaultValue","configurations[].impact"]}'::jsonb, '{"artifactType":"CONFIGURATIONS_PAGE"}'::jsonb, 'STABLE'),
        ('configuration-format-contract-validator', 'Markdown-контракт конфигураций', 'Проверяет итоговый markdown: заголовок, раздел Параметры и таблицу конфигураций.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Параметры","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"CONFIGURATIONS_PAGE"}'::jsonb, 'STABLE')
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
    'configurations-page',
    'Конфигурации',
    'Самостоятельный artifact-agent шаблон: извлекает feature flags, параметры окружений, значения по умолчанию, допустимые значения, лимиты, переключатели и поведение от конфигурации, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    'CONFIGURATIONS_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "CONFIGURATION", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "INTEGRATION_FLOW", "INTEGRATION_EVENT", "DATA_CONTRACT", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractConfigurations": true,
        "preserveDefaultValues": true,
        "preserveAllowedValues": true,
        "preserveConfigurationImpact": true,
        "primaryArtifact": "CONFIGURATIONS_PAGE"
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
WHERE contract.artifact_type = 'CONFIGURATIONS_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'CONFIGURATIONS_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Конфигурации',
    description = 'Самостоятельный artifact-agent шаблон: извлекает feature flags, параметры окружений, значения по умолчанию, допустимые значения, лимиты, переключатели и поведение от конфигурации, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'CONFIGURATIONS_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "CONFIGURATION", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "INTEGRATION_FLOW", "INTEGRATION_EVENT", "DATA_CONTRACT", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractConfigurations": true,
        "preserveDefaultValues": true,
        "preserveAllowedValues": true,
        "preserveConfigurationImpact": true,
        "primaryArtifact": "CONFIGURATIONS_PAGE"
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
WHERE template.key = 'configurations-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '1.8.0', 0),
        ('configuration-specialist', '1.0.0', 10),
        ('configuration-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('configuration-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'configurations-page'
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
        ('configurations-required-fields-validator', 10),
        ('configuration-value-contract-validator', 20),
        ('configuration-source-coverage-validator', 30),
        ('configuration-citation-coverage-validator', 40),
        ('configuration-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'configurations-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
