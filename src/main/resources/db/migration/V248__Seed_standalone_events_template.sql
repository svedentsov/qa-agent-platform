-- Moves the "События" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'EVENTS_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "events", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "events": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "eventName", "topic", "producer", "consumers", "payloadFields"],
            "properties": {
              "id": { "type": "string" },
              "eventName": { "type": "string" },
              "topic": { "type": "string" },
              "producer": { "type": "string" },
              "consumers": { "type": "array" },
              "trigger": { "type": "string" },
              "eventType": { "type": "string" },
              "delivery": { "type": "string" },
              "payloadFields": {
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
              "orderingRules": { "type": "array" },
              "retryPolicy": { "type": "string" },
              "idempotencyKey": { "type": "string" },
              "failureHandling": { "type": "string" },
              "schemaVersion": { "type": "string" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "eventConfidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# События: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Events",
        "summary": "Контракт события payment.created.",
        "events": [
          {
            "id": "EVT-001",
            "eventName": "payment.created",
            "topic": "payment.created",
            "producer": "Payment Service",
            "consumers": ["Order Service"],
            "trigger": "payment approved",
            "eventType": "CREATED",
            "delivery": "Kafka",
            "payloadFields": [
              {
                "name": "paymentId",
                "type": "UUID",
                "required": true,
                "description": "Идентификатор платежа.",
                "sourcePath": "Payment Events",
                "sourceSnippet": "payload paymentId UUID, status STRING",
                "sourceCitationIds": []
              }
            ],
            "orderingRules": [],
            "retryPolicy": "3 attempts on timeout",
            "idempotencyKey": "paymentId",
            "failureHandling": "timeout handled as retry",
            "schemaVersion": "v1",
            "sourcePath": "Payment Events",
            "sourceSnippet": "Topic payment.created: Payment Service publishes event payment.created.",
            "eventConfidence": 0.88,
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
            'event-contract-specialist',
            'События',
            'Извлекает события, топики, очереди, payload, producer/consumer, порядок обработки, повторы и идемпотентность без запуска окна "Декомпозиция".',
            'EXTRACTION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["INTEGRATION_EVENT","eventName","topic","producer","consumers","payloadFields","orderingRules","retryPolicy","idempotencyKey","failureHandling","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["events","openQuestions"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'event-contract-normalizer',
            'Нормализация событий',
            'Нормализует EVT-id, eventName/topic, delivery, payloadFields, consumer list и confidence.',
            'FORMATION',
            '{"requires":["events.eventName","events.topic","events.payloadFields.name"]}'::jsonb,
            '{"patchFields":["events.id","events.eventType","events.delivery","events.payloadFields","events.eventConfidence"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'event-markdown-writer',
            'Markdown-страница событий',
            'Формирует итоговую markdown-страницу событий с topic, producer/consumer, payload contract, retry, idempotency, ordering и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","events"]}'::jsonb,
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
        ('event-contract-specialist', 'События', 'Извлекает события, топики, очереди, payload, producer/consumer, порядок обработки, повторы и идемпотентность без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["INTEGRATION_EVENT","eventName","topic","producer","consumers","payloadFields","orderingRules","retryPolicy","idempotencyKey","failureHandling","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["events","openQuestions"]}'::jsonb, 'STABLE'),
        ('event-contract-normalizer', 'Нормализация событий', 'Нормализует EVT-id, eventName/topic, delivery, payloadFields, consumer list и confidence.', 'FORMATION', '{"requires":["events.eventName","events.topic","events.payloadFields.name"]}'::jsonb, '{"patchFields":["events.id","events.eventType","events.delivery","events.payloadFields","events.eventConfidence"]}'::jsonb, 'STABLE'),
        ('event-markdown-writer', 'Markdown-страница событий', 'Формирует итоговую markdown-страницу событий с topic, producer/consumer, payload contract, retry, idempotency, ordering и источниками.', 'FORMATTING', '{"requires":["documentTitle","events"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '1.6.0',
            $$Разбери исходную страницу как структурный источник для артефакта "События". Сохраняй заголовки, строки с topic/queue/event/payload/producer/consumer, sourcePath и короткий sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для извлечения INTEGRATION_EVENT.$$,
            $$[{"input":{"title":"Payment Events","content":"Topic payment.created: Payment Service publishes event payment.created payload paymentId UUID."},"output":{"sourceSignals":["payment.created","Payment Service","paymentId"]}}]$$::jsonb,
            $$[{"name":"сохраняет event contract","assertions":["topic не теряется","producer не теряется","payload field остается в sourceSnippet"]}]$$::jsonb,
            'Standalone document structure skill version for events artifact generation.',
            'STABLE'
        ),
        (
            'event-contract-specialist',
            '1.0.0',
            $$Извлекай события, топики и очереди как events. Для каждого события верни eventName, topic, producer, consumers, trigger, eventType, delivery, payloadFields, orderingRules, retryPolicy, idempotencyKey, failureHandling, schemaVersion, sourcePath, sourceSnippet и eventConfidence. Не придумывай producer/consumer, payload поля, retry и идемпотентность без источника; спорные места выноси в openQuestions.$$,
            $$[{"input":{"content":"Topic payment.created: Payment Service publishes event payment.created with payload paymentId UUID, status STRING. Consumer: Order Service."},"output":{"events":[{"eventName":"payment.created","topic":"payment.created","producer":"Payment Service","consumers":["Order Service"],"payloadFields":[{"name":"paymentId","type":"UUID"},{"name":"status","type":"STRING"}]}]}}]$$::jsonb,
            $$[{"name":"извлекает событие и payload","assertions":["eventName/topic заполнены","producer и consumer подтверждены источником","payloadFields содержат sourceSnippet"]}]$$::jsonb,
            'Initial standalone event contract specialist skill.',
            'STABLE'
        ),
        (
            'event-contract-normalizer',
            '1.0.0',
            $$Нормализуй events: id должен идти как EVT-001, EVT-002; eventType приводи к CREATED, UPDATED, DELETED, DOMAIN, INTEGRATION, COMMAND или UNKNOWN; delivery приводи к Kafka, RabbitMQ, Queue, Topic, Webhook или Unknown; payloadFields[].name не должны дублироваться; eventConfidence держи в диапазоне 0..1.$$,
            $$[{"input":{"events":[{"eventName":"payment.created","topic":"payment.created","payloadFields":[{"name":"paymentId"}]}]},"output":{"events":[{"id":"EVT-001","eventType":"CREATED","delivery":"Topic","eventConfidence":0.75}]}}]$$::jsonb,
            $$[{"name":"нормализует контракт events","assertions":["id заполнен","payloadFields без дублей","delivery нормализован"]}]$$::jsonb,
            'Initial standalone event contract normalizer skill.',
            'STABLE'
        ),
        (
            'event-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу событий. Используй заголовок "# События: {documentTitle}", раздел "## Сводка", раздел "## События" с topic, producer, consumers, trigger, delivery, retryPolicy, idempotencyKey, failureHandling и таблицами payloadFields, затем "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payment Events","events":[{"id":"EVT-001","eventName":"payment.created","topic":"payment.created","producer":"Payment Service","payloadFields":[{"name":"paymentId","type":"UUID"}]}]},"output":"# События: Payment Events\n\n## События\n\n### EVT-001 — payment.created"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел События","каждый eventName выведен","payloadFields выведены таблицей"]}]$$::jsonb,
            'Initial standalone event markdown writer skill.',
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
        ('events-required-fields-validator', 'Обязательные поля событий', 'Проверяет documentTitle, events, eventName/topic, producer, consumers и payloadFields.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","events","events[].eventName","events[].topic","events[].producer","events[].consumers","events[].payloadFields"]}'::jsonb, '{"artifactType":"EVENTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('event-payload-contract-validator', 'Контракт payload событий', 'Проверяет payloadFields[].name/type и отсутствие дублей внутри события.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniquePayloadFields":true,"requiredPayloadFieldType":true}'::jsonb, '{"artifactType":"EVENTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('event-source-coverage-validator', 'Покрытие исходных событий', 'Проверяет, что явные topic/event/payload сигналы источника перенесены в events.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["eventMarkers","topicMarkers","payloadFields"],"requiredPayloadPath":"events"}'::jsonb, '{"artifactType":"EVENTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('event-citation-coverage-validator', 'Покрытие источниками событий', 'Проверяет field-level citations для documentTitle, eventName, topic, producer и payloadFields[].name.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","events[].eventName","events[].topic","events[].producer","events[].payloadFields[].name"]}'::jsonb, '{"artifactType":"EVENTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('event-format-contract-validator', 'Markdown-контракт событий', 'Проверяет итоговый markdown: заголовок, разделы и таблицы payload fields.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","События","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"EVENTS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('events-required-fields-validator', 'Обязательные поля событий', 'Проверяет documentTitle, events, eventName/topic, producer, consumers и payloadFields.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","events","events[].eventName","events[].topic","events[].producer","events[].consumers","events[].payloadFields"]}'::jsonb, '{"artifactType":"EVENTS_PAGE"}'::jsonb, 'STABLE'),
        ('event-payload-contract-validator', 'Контракт payload событий', 'Проверяет payloadFields[].name/type и отсутствие дублей внутри события.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniquePayloadFields":true,"requiredPayloadFieldType":true}'::jsonb, '{"artifactType":"EVENTS_PAGE"}'::jsonb, 'STABLE'),
        ('event-source-coverage-validator', 'Покрытие исходных событий', 'Проверяет, что явные topic/event/payload сигналы источника перенесены в events.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["eventMarkers","topicMarkers","payloadFields"],"requiredPayloadPath":"events"}'::jsonb, '{"artifactType":"EVENTS_PAGE"}'::jsonb, 'STABLE'),
        ('event-citation-coverage-validator', 'Покрытие источниками событий', 'Проверяет field-level citations для documentTitle, eventName, topic, producer и payloadFields[].name.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","events[].eventName","events[].topic","events[].producer","events[].payloadFields[].name"]}'::jsonb, '{"artifactType":"EVENTS_PAGE"}'::jsonb, 'STABLE'),
        ('event-format-contract-validator', 'Markdown-контракт событий', 'Проверяет итоговый markdown: заголовок, разделы и таблицы payload fields.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","События","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"EVENTS_PAGE"}'::jsonb, 'STABLE')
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
    'events-page',
    'События',
    'Самостоятельный artifact-agent шаблон: извлекает события, топики, очереди, payload contract, producer/consumer, порядок обработки, повторы и идемпотентность, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    'EVENTS_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "INTEGRATION_EVENT", "INTEGRATION_FLOW", "API_CONTRACT", "DATA_CONTRACT", "WORKFLOW", "REQUIREMENT", "BUSINESS_RULE", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractEvents": true,
        "preserveTopics": true,
        "preservePayloadContract": true,
        "preserveProducerConsumer": true,
        "preserveIdempotencyRules": true,
        "primaryArtifact": "EVENTS_PAGE"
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
WHERE contract.artifact_type = 'EVENTS_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'EVENTS_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'События',
    description = 'Самостоятельный artifact-agent шаблон: извлекает события, топики, очереди, payload contract, producer/consumer, порядок обработки, повторы и идемпотентность, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'EVENTS_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "INTEGRATION_EVENT", "INTEGRATION_FLOW", "API_CONTRACT", "DATA_CONTRACT", "WORKFLOW", "REQUIREMENT", "BUSINESS_RULE", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractEvents": true,
        "preserveTopics": true,
        "preservePayloadContract": true,
        "preserveProducerConsumer": true,
        "preserveIdempotencyRules": true,
        "primaryArtifact": "EVENTS_PAGE"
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
WHERE template.key = 'events-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '1.6.0', 0),
        ('event-contract-specialist', '1.0.0', 10),
        ('event-contract-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('event-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'events-page'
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
        ('events-required-fields-validator', 10),
        ('event-payload-contract-validator', 20),
        ('event-source-coverage-validator', 30),
        ('event-citation-coverage-validator', 40),
        ('event-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'events-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
