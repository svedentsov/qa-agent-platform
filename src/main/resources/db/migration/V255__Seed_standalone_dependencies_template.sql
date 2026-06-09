-- Moves the "Зависимости" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'DEPENDENCIES_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "dependencies", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "dependencies": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "source", "target", "dependencyType"],
            "properties": {
              "id": { "type": "string" },
              "source": { "type": "string" },
              "target": { "type": "string" },
              "dependencyType": { "type": "string" },
              "direction": { "type": "string" },
              "channel": { "type": "string" },
              "protocol": { "type": "string" },
              "endpointOrTopic": { "type": "string" },
              "purpose": { "type": "string" },
              "criticality": { "type": "string" },
              "riskLevel": { "type": "string" },
              "failureMode": { "type": "string" },
              "fallback": { "type": "string" },
              "dataObjects": { "type": "array" },
              "usageScenarios": { "type": "array" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "dependencyConfidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Зависимости: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Dependencies",
        "summary": "Payment service dependencies for fraud checks and event publishing.",
        "dependencies": [
          {
            "id": "DEP-001",
            "source": "PaymentService",
            "target": "Fraud API",
            "dependencyType": "API",
            "direction": "OUTBOUND",
            "channel": "REST /fraud/check",
            "protocol": "REST",
            "endpointOrTopic": "/fraud/check",
            "purpose": "Checks payment fraud risk before authorization.",
            "criticality": "HIGH",
            "riskLevel": "HIGH",
            "failureMode": "Payments require manual review when Fraud API is unavailable.",
            "fallback": "Manual review queue",
            "dataObjects": ["PaymentRiskRequest"],
            "usageScenarios": ["payment authorization"],
            "sourcePath": "Payment Dependencies",
            "sourceSnippet": "PaymentService depends on Fraud API via REST /fraud/check.",
            "dependencyConfidence": 0.9,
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
            'dependency-mapper',
            'Зависимости',
            'Находит зависимости между системами, сервисами, API, топиками, feature flags и хранилищами данных без запуска окна "Декомпозиция".',
            'EXTRACTION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["DEPENDENCY","source","target","dependencyType","channel","protocol","endpointOrTopic","criticality","riskLevel","failureMode","fallback","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["dependencies","openQuestions"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'dependency-normalizer',
            'Нормализация зависимостей',
            'Нормализует DEP-id, dependencyType, direction, criticality, riskLevel, channel и endpointOrTopic.',
            'FORMATION',
            '{"requires":["dependencies.source","dependencies.target","dependencies.dependencyType"]}'::jsonb,
            '{"patchFields":["dependencies.id","dependencies.dependencyType","dependencies.direction","dependencies.channel","dependencies.criticality","dependencies.riskLevel","dependencies.dependencyConfidence"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'dependency-markdown-writer',
            'Markdown-страница зависимостей',
            'Формирует итоговую markdown-страницу зависимостей с таблицей source, target, dependencyType, channel, criticality, riskLevel, purpose и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","dependencies"]}'::jsonb,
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
        ('dependency-mapper', 'Зависимости', 'Находит зависимости между системами, сервисами, API, топиками, feature flags и хранилищами данных без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["DEPENDENCY","source","target","dependencyType","channel","protocol","endpointOrTopic","criticality","riskLevel","failureMode","fallback","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["dependencies","openQuestions"]}'::jsonb, 'STABLE'),
        ('dependency-normalizer', 'Нормализация зависимостей', 'Нормализует DEP-id, dependencyType, direction, criticality, riskLevel, channel и endpointOrTopic.', 'FORMATION', '{"requires":["dependencies.source","dependencies.target","dependencies.dependencyType"]}'::jsonb, '{"patchFields":["dependencies.id","dependencies.dependencyType","dependencies.direction","dependencies.channel","dependencies.criticality","dependencies.riskLevel","dependencies.dependencyConfidence"]}'::jsonb, 'STABLE'),
        ('dependency-markdown-writer', 'Markdown-страница зависимостей', 'Формирует итоговую markdown-страницу зависимостей с таблицей source, target, dependencyType, channel, criticality, riskLevel, purpose и источниками.', 'FORMATTING', '{"requires":["documentTitle","dependencies"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '2.3.0',
            $$Разбери исходную страницу как структурный источник для артефакта "Зависимости". Сохраняй заголовки, строки с dependency, depends on, uses, calls, consumes, publishes, API, endpoint, topic, queue, service, system, storage, database, feature flag, sourcePath и короткий sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для извлечения DEPENDENCIES_PAGE.$$,
            $$[{"input":{"title":"Payment Dependencies","content":"PaymentService depends on Fraud API via REST /fraud/check."},"output":{"sourceSignals":["PaymentService","Fraud API","/fraud/check"]}}]$$::jsonb,
            $$[{"name":"сохраняет зависимости","assertions":["source не теряется","target не теряется","channel/endpoint не теряется"]}]$$::jsonb,
            'Standalone document structure skill version for dependencies artifact generation.',
            'STABLE'
        ),
        (
            'dependency-mapper',
            '1.0.0',
            $$Извлекай зависимости между системами, сервисами, API, топиками, очередями, feature flags, конфигурациями и хранилищами данных как dependencies. Для каждой зависимости верни id, source, target, dependencyType, direction, channel, protocol, endpointOrTopic, purpose, criticality, riskLevel, failureMode, fallback, dataObjects, usageScenarios, sourcePath, sourceSnippet и dependencyConfidence. Не придумывай зависимости без источника; спорные места выноси в openQuestions.$$,
            $$[{"input":{"content":"PaymentService depends on Fraud API via REST /fraud/check; criticality HIGH; fallback manual review."},"output":{"dependencies":[{"source":"PaymentService","target":"Fraud API","dependencyType":"API","channel":"REST /fraud/check","criticality":"HIGH","fallback":"manual review"}]}}]$$::jsonb,
            $$[{"name":"извлекает source target и channel","assertions":["dependencies[].source заполнен","dependencies[].target заполнен","channel подтвержден источником"]}]$$::jsonb,
            'Initial standalone dependency mapper skill.',
            'STABLE'
        ),
        (
            'dependency-normalizer',
            '1.0.0',
            $$Нормализуй dependencies: id должен идти как DEP-001, DEP-002; dependencyType используй из SERVICE, API, MESSAGE, DATA_STORE, FEATURE_FLAG, CONFIGURATION, FILE, SYSTEM; direction используй OUTBOUND, INBOUND или BIDIRECTIONAL; criticality и riskLevel используй CRITICAL, HIGH, MEDIUM, LOW; dependencyConfidence держи в диапазоне 0..1.$$,
            $$[{"input":{"dependencies":[{"source":"PaymentService","target":"Fraud API","type":"rest","criticality":"high"}]},"output":{"dependencies":[{"id":"DEP-001","dependencyType":"API","direction":"OUTBOUND","criticality":"HIGH","riskLevel":"MEDIUM","dependencyConfidence":0.75}]}}]$$::jsonb,
            $$[{"name":"нормализует зависимость","assertions":["id заполнен","dependencyType нормализован","criticality и riskLevel нормализованы"]}]$$::jsonb,
            'Initial standalone dependency normalizer skill.',
            'STABLE'
        ),
        (
            'dependency-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу зависимостей. Используй заголовок "# Зависимости: {documentTitle}", раздел "## Сводка", раздел "## Зависимости" с таблицей ID/Источник/Цель/Тип/Канал/Критичность/Риск/Назначение/Источник, затем детали каждой зависимости, "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payment Dependencies","dependencies":[{"id":"DEP-001","source":"PaymentService","target":"Fraud API","dependencyType":"API","channel":"REST /fraud/check"}]},"output":"# Зависимости: Payment Dependencies\n\n## Зависимости\n\n| ID | Источник | Цель | Тип | Канал |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Зависимости","каждая dependency выведена","source target и channel видны в таблице"]}]$$::jsonb,
            'Initial standalone dependency markdown writer skill.',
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
        ('dependencies-required-fields-validator', 'Обязательные поля зависимостей', 'Проверяет documentTitle, dependencies, source, target и dependencyType.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","dependencies","dependencies[].source","dependencies[].target","dependencies[].dependencyType"]}'::jsonb, '{"artifactType":"DEPENDENCIES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('dependency-contract-validator', 'Контракт зависимостей', 'Проверяет уникальность source-target-channel, отсутствие self-dependency и заполнение dependencyType.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueDependencies":true,"noSelfDependency":true,"dependencyTypeRequired":true,"minDependencyConfidence":0.5}'::jsonb, '{"artifactType":"DEPENDENCIES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('dependency-source-coverage-validator', 'Покрытие исходных зависимостей', 'Проверяет, что явные source, target, channel, endpoint/topic и risk signals источника перенесены в dependencies.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["dependency","source","target","channel","endpointOrTopic"],"requiredPayloadPath":"dependencies"}'::jsonb, '{"artifactType":"DEPENDENCIES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('dependency-citation-coverage-validator', 'Покрытие источниками зависимостей', 'Проверяет field-level citations для documentTitle, dependencies[].source, dependencies[].target, dependencies[].dependencyType и channel.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","dependencies[].source","dependencies[].target","dependencies[].dependencyType","dependencies[].channel"]}'::jsonb, '{"artifactType":"DEPENDENCIES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('dependency-format-contract-validator', 'Markdown-контракт зависимостей', 'Проверяет итоговый markdown: заголовок, раздел Зависимости и таблицу связей.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Зависимости","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"DEPENDENCIES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('dependencies-required-fields-validator', 'Обязательные поля зависимостей', 'Проверяет documentTitle, dependencies, source, target и dependencyType.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","dependencies","dependencies[].source","dependencies[].target","dependencies[].dependencyType"]}'::jsonb, '{"artifactType":"DEPENDENCIES_PAGE"}'::jsonb, 'STABLE'),
        ('dependency-contract-validator', 'Контракт зависимостей', 'Проверяет уникальность source-target-channel, отсутствие self-dependency и заполнение dependencyType.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueDependencies":true,"noSelfDependency":true,"dependencyTypeRequired":true,"minDependencyConfidence":0.5}'::jsonb, '{"artifactType":"DEPENDENCIES_PAGE"}'::jsonb, 'STABLE'),
        ('dependency-source-coverage-validator', 'Покрытие исходных зависимостей', 'Проверяет, что явные source, target, channel, endpoint/topic и risk signals источника перенесены в dependencies.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["dependency","source","target","channel","endpointOrTopic"],"requiredPayloadPath":"dependencies"}'::jsonb, '{"artifactType":"DEPENDENCIES_PAGE"}'::jsonb, 'STABLE'),
        ('dependency-citation-coverage-validator', 'Покрытие источниками зависимостей', 'Проверяет field-level citations для documentTitle, dependencies[].source, dependencies[].target, dependencies[].dependencyType и channel.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","dependencies[].source","dependencies[].target","dependencies[].dependencyType","dependencies[].channel"]}'::jsonb, '{"artifactType":"DEPENDENCIES_PAGE"}'::jsonb, 'STABLE'),
        ('dependency-format-contract-validator', 'Markdown-контракт зависимостей', 'Проверяет итоговый markdown: заголовок, раздел Зависимости и таблицу связей.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Зависимости","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"DEPENDENCIES_PAGE"}'::jsonb, 'STABLE')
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
    'dependencies-page',
    'Зависимости',
    'Самостоятельный artifact-agent шаблон: выявляет зависимости между системами, сервисами, API, топиками, feature flags и хранилищами, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    'DEPENDENCIES_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "DEPENDENCY", "API_CONTRACT", "INTEGRATION_FLOW", "INTEGRATION_EVENT", "CONFIGURATION", "DATA_CONTRACT", "WORKFLOW", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractDependencies": true,
        "preserveSourceTarget": true,
        "preserveChannels": true,
        "preserveCriticalityRisk": true,
        "primaryArtifact": "DEPENDENCIES_PAGE"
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
WHERE contract.artifact_type = 'DEPENDENCIES_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'DEPENDENCIES_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Зависимости',
    description = 'Самостоятельный artifact-agent шаблон: выявляет зависимости между системами, сервисами, API, топиками, feature flags и хранилищами, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'DEPENDENCIES_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "DEPENDENCY", "API_CONTRACT", "INTEGRATION_FLOW", "INTEGRATION_EVENT", "CONFIGURATION", "DATA_CONTRACT", "WORKFLOW", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractDependencies": true,
        "preserveSourceTarget": true,
        "preserveChannels": true,
        "preserveCriticalityRisk": true,
        "primaryArtifact": "DEPENDENCIES_PAGE"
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
WHERE template.key = 'dependencies-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '2.3.0', 0),
        ('dependency-mapper', '1.0.0', 10),
        ('dependency-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('dependency-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'dependencies-page'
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
        ('dependencies-required-fields-validator', 10),
        ('dependency-contract-validator', 20),
        ('dependency-source-coverage-validator', 30),
        ('dependency-citation-coverage-validator', 40),
        ('dependency-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'dependencies-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
