-- Moves the "Интеграционные потоки" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'INTEGRATION_FLOWS_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "integrationFlows", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "integrationFlows": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "title", "sourceSystem", "targetSystem", "trigger"],
            "properties": {
              "id": { "type": "string" },
              "title": { "type": "string" },
              "sourceSystem": { "type": "string" },
              "targetSystem": { "type": "string" },
              "trigger": { "type": "string" },
              "transport": { "type": "string" },
              "payloadSummary": { "type": "string" },
              "producer": { "type": "string" },
              "consumer": { "type": "string" },
              "orchestrationBoundary": { "type": "string" },
              "retryPolicy": { "type": "string" },
              "failureHandling": { "type": "string" },
              "idempotencyKey": { "type": "string" },
              "steps": {
                "type": "array",
                "items": {
                  "type": "object",
                  "required": ["order", "source", "target", "action"],
                  "properties": {
                    "order": { "type": "integer", "minimum": 1 },
                    "source": { "type": "string" },
                    "target": { "type": "string" },
                    "action": { "type": "string" },
                    "payload": { "type": "string" },
                    "expectedResult": { "type": "string" },
                    "sourcePath": { "type": "string" },
                    "sourceSnippet": { "type": "string" },
                    "sourceCitationIds": { "type": "array" }
                  }
                }
              },
              "risks": { "type": "array" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "flowConfidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Интеграционные потоки: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Integration",
        "summary": "Потоки между Order Service и Payment Gateway.",
        "integrationFlows": [
          {
            "id": "IFLOW-001",
            "title": "Payment request",
            "sourceSystem": "Order Service",
            "targetSystem": "Payment Gateway",
            "trigger": "подтверждение корзины",
            "transport": "HTTP",
            "payloadSummary": "payment request",
            "producer": "Order Service",
            "consumer": "Payment Gateway",
            "orchestrationBoundary": "Payment Integration",
            "retryPolicy": "3 попытки при timeout",
            "failureHandling": "timeout фиксируется как ошибка интеграции",
            "idempotencyKey": "",
            "steps": [
              {
                "order": 1,
                "source": "Order Service",
                "target": "Payment Gateway",
                "action": "отправляет payment request после подтверждения корзины.",
                "payload": "payment request",
                "expectedResult": "Payment Gateway принимает запрос.",
                "sourcePath": "Payment Integration",
                "sourceSnippet": "Order Service -> Payment Gateway: отправляет payment request после подтверждения корзины.",
                "sourceCitationIds": []
              }
            ],
            "risks": [],
            "sourcePath": "Payment Integration",
            "sourceSnippet": "Order Service -> Payment Gateway: отправляет payment request после подтверждения корзины.",
            "flowConfidence": 0.88,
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
            'integration-flow-specialist',
            'Интеграционные потоки',
            'Извлекает межсистемные потоки, производителей, потребителей, повторы и границы оркестрации без запуска окна "Декомпозиция".',
            'EXTRACTION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["INTEGRATION_FLOW","sourceSystem","targetSystem","trigger","payload","producer","consumer","retryPolicy","failureHandling","orchestrationBoundary","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["integrationFlows","openQuestions"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'integration-flow-normalizer',
            'Нормализация интеграционных потоков',
            'Нормализует IFLOW-id, endpoints, transport, steps, producer/consumer и confidence.',
            'FORMATION',
            '{"requires":["integrationFlows.title","integrationFlows.sourceSystem","integrationFlows.targetSystem","integrationFlows.trigger"]}'::jsonb,
            '{"patchFields":["integrationFlows.id","integrationFlows.transport","integrationFlows.steps.order","integrationFlows.flowConfidence"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'integration-flow-markdown-writer',
            'Markdown-страница интеграционных потоков',
            'Формирует итоговую markdown-страницу интеграционных потоков с endpoints, payload, retry/error handling, рисками и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","integrationFlows"]}'::jsonb,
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
        ('integration-flow-specialist', 'Интеграционные потоки', 'Извлекает межсистемные потоки, производителей, потребителей, повторы и границы оркестрации без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["INTEGRATION_FLOW","sourceSystem","targetSystem","trigger","payload","producer","consumer","retryPolicy","failureHandling","orchestrationBoundary","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["integrationFlows","openQuestions"]}'::jsonb, 'STABLE'),
        ('integration-flow-normalizer', 'Нормализация интеграционных потоков', 'Нормализует IFLOW-id, endpoints, transport, steps, producer/consumer и confidence.', 'FORMATION', '{"requires":["integrationFlows.title","integrationFlows.sourceSystem","integrationFlows.targetSystem","integrationFlows.trigger"]}'::jsonb, '{"patchFields":["integrationFlows.id","integrationFlows.transport","integrationFlows.steps.order","integrationFlows.flowConfidence"]}'::jsonb, 'STABLE'),
        ('integration-flow-markdown-writer', 'Markdown-страница интеграционных потоков', 'Формирует итоговую markdown-страницу интеграционных потоков с endpoints, payload, retry/error handling, рисками и источниками.', 'FORMATTING', '{"requires":["documentTitle","integrationFlows"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '1.5.0',
            $$Разбери исходную страницу как структурный источник для артефакта "Интеграционные потоки". Сохраняй заголовки, строки вида "A -> B: действие", sourcePath и короткий sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для извлечения INTEGRATION_FLOW.$$,
            $$[{"input":{"title":"Payment Integration","content":"Order Service -> Payment Gateway: отправляет request."},"output":{"sourceSignals":["Order Service","Payment Gateway","отправляет request"]}}]$$::jsonb,
            $$[{"name":"сохраняет endpoints","assertions":["sourceSystem не теряется","targetSystem не теряется","sourceSnippet содержит исходную строку"]}]$$::jsonb,
            'Standalone document structure skill version for integration flows artifact generation.',
            'STABLE'
        ),
        (
            'integration-flow-specialist',
            '1.0.0',
            $$Извлекай межсистемные потоки как integrationFlows. Для каждого потока верни title, sourceSystem, targetSystem, trigger, transport, payloadSummary, producer, consumer, orchestrationBoundary, retryPolicy, failureHandling, idempotencyKey, steps, risks, sourcePath, sourceSnippet и flowConfidence. Не придумывай endpoints, retry/error handling и границы оркестрации без источника; спорные места выноси в openQuestions.$$,
            $$[{"input":{"content":"Order Service -> Payment Gateway: отправляет payment request после подтверждения корзины."},"output":{"integrationFlows":[{"title":"Payment request","sourceSystem":"Order Service","targetSystem":"Payment Gateway","trigger":"подтверждение корзины"}]}}]$$::jsonb,
            $$[{"name":"извлекает межсистемный поток","assertions":["sourceSystem и targetSystem различаются","trigger подтвержден источником","payload не придуман"]}]$$::jsonb,
            'Initial standalone integration flow specialist skill.',
            'STABLE'
        ),
        (
            'integration-flow-normalizer',
            '1.0.0',
            $$Нормализуй integrationFlows: id должен идти как IFLOW-001, IFLOW-002; sourceSystem и targetSystem не должны совпадать; transport приводи к HTTP, REST, Kafka, Queue, Webhook, gRPC, File, DB или Unknown; steps[].order должен быть монотонным внутри потока; flowConfidence держи в диапазоне 0..1.$$,
            $$[{"input":{"integrationFlows":[{"sourceSystem":"A","targetSystem":"B","trigger":"event","steps":[{"action":"A sends event to B"}]}]},"output":{"integrationFlows":[{"id":"IFLOW-001","transport":"Unknown","steps":[{"order":1}],"flowConfidence":0.75}]}}]$$::jsonb,
            $$[{"name":"нормализует контракт integrationFlows","assertions":["id заполнен","transport нормализован","steps.order монотонный"]}]$$::jsonb,
            'Initial standalone integration flow normalizer skill.',
            'STABLE'
        ),
        (
            'integration-flow-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу интеграционных потоков. Используй заголовок "# Интеграционные потоки: {documentTitle}", раздел "## Сводка", раздел "## Потоки" с endpoints, trigger, payload, retryPolicy, failureHandling, orchestrationBoundary и таблицами source/target/action/payload/expectedResult/sourcePath, затем "## Риски", "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payment Integration","integrationFlows":[{"id":"IFLOW-001","title":"Payment request","sourceSystem":"Order Service","targetSystem":"Payment Gateway","trigger":"подтверждение корзины"}]},"output":"# Интеграционные потоки: Payment Integration\n\n## Потоки\n\n### IFLOW-001 — Payment request"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Потоки","каждый endpoint выведен","каждый action выведен в таблице"]}]$$::jsonb,
            'Initial standalone integration flow markdown writer skill.',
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
        ('integration-flows-required-fields-validator', 'Обязательные поля интеграционных потоков', 'Проверяет documentTitle, integrationFlows[].title, sourceSystem, targetSystem и trigger.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","integrationFlows","integrationFlows[].title","integrationFlows[].sourceSystem","integrationFlows[].targetSystem","integrationFlows[].trigger"]}'::jsonb, '{"artifactType":"INTEGRATION_FLOWS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('integration-flow-endpoint-validator', 'Endpoints интеграционных потоков', 'Проверяет, что sourceSystem и targetSystem заполнены, различаются, а steps[].action не пустой.', 'CONSISTENCY', 'HIGH', TRUE, '{"sourceTargetMustDiffer":true,"requiredStepAction":true}'::jsonb, '{"artifactType":"INTEGRATION_FLOWS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('integration-flow-source-coverage-validator', 'Покрытие исходных интеграций', 'Проверяет, что явные межсистемные потоки источника перенесены в integrationFlows.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["arrowFlows","integrationMarkers"],"requiredPayloadPath":"integrationFlows"}'::jsonb, '{"artifactType":"INTEGRATION_FLOWS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('integration-flow-citation-coverage-validator', 'Покрытие источниками интеграционных потоков', 'Проверяет field-level citations для documentTitle, title, sourceSystem, targetSystem и trigger.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","integrationFlows[].title","integrationFlows[].sourceSystem","integrationFlows[].targetSystem","integrationFlows[].trigger"]}'::jsonb, '{"artifactType":"INTEGRATION_FLOWS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('integration-flow-format-contract-validator', 'Markdown-контракт интеграционных потоков', 'Проверяет итоговый markdown: заголовок, разделы, endpoints и таблицы шагов.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Потоки","Риски","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"INTEGRATION_FLOWS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('integration-flows-required-fields-validator', 'Обязательные поля интеграционных потоков', 'Проверяет documentTitle, integrationFlows[].title, sourceSystem, targetSystem и trigger.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","integrationFlows","integrationFlows[].title","integrationFlows[].sourceSystem","integrationFlows[].targetSystem","integrationFlows[].trigger"]}'::jsonb, '{"artifactType":"INTEGRATION_FLOWS_PAGE"}'::jsonb, 'STABLE'),
        ('integration-flow-endpoint-validator', 'Endpoints интеграционных потоков', 'Проверяет, что sourceSystem и targetSystem заполнены, различаются, а steps[].action не пустой.', 'CONSISTENCY', 'HIGH', TRUE, '{"sourceTargetMustDiffer":true,"requiredStepAction":true}'::jsonb, '{"artifactType":"INTEGRATION_FLOWS_PAGE"}'::jsonb, 'STABLE'),
        ('integration-flow-source-coverage-validator', 'Покрытие исходных интеграций', 'Проверяет, что явные межсистемные потоки источника перенесены в integrationFlows.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["arrowFlows","integrationMarkers"],"requiredPayloadPath":"integrationFlows"}'::jsonb, '{"artifactType":"INTEGRATION_FLOWS_PAGE"}'::jsonb, 'STABLE'),
        ('integration-flow-citation-coverage-validator', 'Покрытие источниками интеграционных потоков', 'Проверяет field-level citations для documentTitle, title, sourceSystem, targetSystem и trigger.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","integrationFlows[].title","integrationFlows[].sourceSystem","integrationFlows[].targetSystem","integrationFlows[].trigger"]}'::jsonb, '{"artifactType":"INTEGRATION_FLOWS_PAGE"}'::jsonb, 'STABLE'),
        ('integration-flow-format-contract-validator', 'Markdown-контракт интеграционных потоков', 'Проверяет итоговый markdown: заголовок, разделы, endpoints и таблицы шагов.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Потоки","Риски","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"INTEGRATION_FLOWS_PAGE"}'::jsonb, 'STABLE')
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
    'integration-flows-page',
    'Интеграционные потоки',
    'Самостоятельный artifact-agent шаблон: извлекает межсистемные потоки, производителей, потребителей, повторы, обработку ошибок и границы оркестрации, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    'INTEGRATION_FLOWS_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "INTEGRATION_FLOW", "INTEGRATION_EVENT", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "REQUIREMENT", "BUSINESS_RULE", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractIntegrationFlows": true,
        "preserveProducersConsumers": true,
        "preserveRetryPolicy": true,
        "preserveOrchestrationBoundaries": true,
        "primaryArtifact": "INTEGRATION_FLOWS_PAGE"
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
WHERE contract.artifact_type = 'INTEGRATION_FLOWS_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'INTEGRATION_FLOWS_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Интеграционные потоки',
    description = 'Самостоятельный artifact-agent шаблон: извлекает межсистемные потоки, производителей, потребителей, повторы, обработку ошибок и границы оркестрации, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'INTEGRATION_FLOWS_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "INTEGRATION_FLOW", "INTEGRATION_EVENT", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "REQUIREMENT", "BUSINESS_RULE", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractIntegrationFlows": true,
        "preserveProducersConsumers": true,
        "preserveRetryPolicy": true,
        "preserveOrchestrationBoundaries": true,
        "primaryArtifact": "INTEGRATION_FLOWS_PAGE"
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
WHERE template.key = 'integration-flows-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '1.5.0', 0),
        ('integration-flow-specialist', '1.0.0', 10),
        ('integration-flow-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('integration-flow-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'integration-flows-page'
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
        ('integration-flows-required-fields-validator', 10),
        ('integration-flow-endpoint-validator', 20),
        ('integration-flow-source-coverage-validator', 30),
        ('integration-flow-citation-coverage-validator', 40),
        ('integration-flow-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'integration-flows-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
