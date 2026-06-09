-- Moves the "Открытые вопросы" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'OPEN_QUESTIONS_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "openQuestions": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "question", "missingDecision", "impact", "priority", "status"],
            "properties": {
              "id": { "type": "string" },
              "question": { "type": "string" },
              "missingDecision": { "type": "string" },
              "impact": { "type": "string" },
              "ownerRole": { "type": "string" },
              "priority": { "type": "string" },
              "status": { "type": "string" },
              "rationale": { "type": "string" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "confidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Открытые вопросы: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Cancellation Flow",
        "summary": "The source contains unresolved ownership and decision gaps for refunds.",
        "openQuestions": [
          {
            "id": "OQ-001",
            "question": "Who approves refunds after cancellation?",
            "missingDecision": "Refund approver is not specified",
            "impact": "Blocks cancellation flow test design",
            "ownerRole": "Product owner",
            "priority": "HIGH",
            "status": "OPEN",
            "rationale": "The source marks the refund approval owner as unresolved.",
            "sourcePath": "Cancellation/Refunds",
            "sourceSnippet": "Open question: Who approves refunds after cancellation?; missingDecision Refund approver is not specified; impact Blocks cancellation flow test design; priority HIGH.",
            "confidence": 0.87,
            "sourceCitationIds": []
          }
        ],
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
            'open-question-extractor',
            'Извлечение открытых вопросов',
            'Находит явные unresolved/TBD/unclear места, недостающие решения, владельцев, правила и значения, не превращая готовые требования в вопросы.',
            'EXTRACTION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["OPEN_QUESTION","question","missingDecision","impact","ownerRole","priority","status","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["openQuestions"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'open-question-normalizer',
            'Нормализация открытых вопросов',
            'Нормализует OQ-id, priority, status, ownerRole, missingDecision и impact для страницы открытых вопросов.',
            'FORMATION',
            '{"requires":["openQuestions.question","openQuestions.missingDecision"]}'::jsonb,
            '{"patchFields":["openQuestions.id","openQuestions.priority","openQuestions.status","openQuestions.impact"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'open-questions-markdown-writer',
            'Markdown-страница открытых вопросов',
            'Формирует markdown-страницу открытых вопросов с таблицей question, missingDecision, impact, priority, status, ownerRole и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","openQuestions"]}'::jsonb,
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
        ('open-question-extractor', 'Извлечение открытых вопросов', 'Находит явные unresolved/TBD/unclear места, недостающие решения, владельцев, правила и значения, не превращая готовые требования в вопросы.', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["OPEN_QUESTION","question","missingDecision","impact","ownerRole","priority","status","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["openQuestions"]}'::jsonb, 'STABLE'),
        ('open-question-normalizer', 'Нормализация открытых вопросов', 'Нормализует OQ-id, priority, status, ownerRole, missingDecision и impact для страницы открытых вопросов.', 'FORMATION', '{"requires":["openQuestions.question","openQuestions.missingDecision"]}'::jsonb, '{"patchFields":["openQuestions.id","openQuestions.priority","openQuestions.status","openQuestions.impact"]}'::jsonb, 'STABLE'),
        ('open-questions-markdown-writer', 'Markdown-страница открытых вопросов', 'Формирует markdown-страницу открытых вопросов с таблицей question, missingDecision, impact, priority, status, ownerRole и источниками.', 'FORMATTING', '{"requires":["documentTitle","openQuestions"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '2.8.0',
            $$Разбери исходную страницу как структурный источник для артефакта "Открытые вопросы". Сохраняй заголовки, строки с open question, question, unclear, missing decision, missing owner, not specified, TBD, TODO, needs clarification, "вопрос", "неясно", "уточнить", sourcePath и sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для извлечения OPEN_QUESTIONS_PAGE.$$,
            $$[{"input":{"title":"Cancellation Flow","content":"Open question: Who approves refunds after cancellation?; missingDecision Refund approver is not specified; impact Blocks cancellation flow test design; priority HIGH."},"output":{"sourceSignals":["Who approves refunds","Refund approver is not specified","HIGH"]}}]$$::jsonb,
            $$[{"name":"сохраняет признаки открытых вопросов","assertions":["question не теряется","missingDecision не теряется","impact не теряется"]}]$$::jsonb,
            'Standalone document structure skill version for open questions generation.',
            'STABLE'
        ),
        (
            'open-question-extractor',
            '1.1.0',
            $$Извлекай только явные открытые вопросы, неопределенности и missing decision места. Для каждого вопроса верни id, question, missingDecision, impact, ownerRole, priority, status, rationale, sourcePath, sourceSnippet и confidence. Не превращай готовые требования и правила в вопросы: если решение уже есть, вопрос не создавай.$$,
            $$[{"input":{"content":"Open question: Who approves refunds after cancellation?; missingDecision Refund approver is not specified; impact Blocks cancellation flow test design; priority HIGH."},"output":{"openQuestions":[{"question":"Who approves refunds after cancellation?","missingDecision":"Refund approver is not specified","impact":"Blocks cancellation flow test design","priority":"HIGH","status":"OPEN"}]}}]$$::jsonb,
            $$[{"name":"извлекает missing decision","assertions":["openQuestions[].question заполнен","missingDecision заполнен","impact заполнен"]}]$$::jsonb,
            'Standalone open question extractor version.',
            'STABLE'
        ),
        (
            'open-question-normalizer',
            '1.0.0',
            $$Нормализуй openQuestions: id должен идти как OQ-001, OQ-002; priority используй из CRITICAL, HIGH, MEDIUM, LOW; status используй из OPEN, NEEDS_TRIAGE, DEFERRED, ANSWERED; confidence держи в диапазоне 0..1. missingDecision и impact не должны быть пустыми.$$,
            $$[{"input":{"openQuestions":[{"question":"Who approves refunds?","missingDecision":"Approver is missing","impact":"Blocks test design","priority":"high"}]},"output":{"openQuestions":[{"id":"OQ-001","priority":"HIGH","status":"OPEN"}]}}]$$::jsonb,
            $$[{"name":"нормализует открытые вопросы","assertions":["id заполнен","priority нормализован","status нормализован"]}]$$::jsonb,
            'Initial standalone open question normalizer skill.',
            'STABLE'
        ),
        (
            'open-questions-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу открытых вопросов. Используй заголовок "# Открытые вопросы: {documentTitle}", раздел "## Сводка", раздел "## Вопросы" с таблицей ID/Вопрос/Недостающее решение/Влияние/Приоритет/Статус/Владелец/Источник, затем детали каждого вопроса и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Cancellation Flow","openQuestions":[{"id":"OQ-001","question":"Who approves refunds?","missingDecision":"Approver is missing","impact":"Blocks test design","priority":"HIGH","status":"OPEN"}]},"output":"# Открытые вопросы: Cancellation Flow\n\n## Вопросы\n\n| ID | Вопрос |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Вопросы","каждый вопрос выведен","missingDecision и impact видны"]}]$$::jsonb,
            'Initial standalone open questions markdown writer skill.',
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
        ('open-questions-required-fields-validator', 'Обязательные поля открытых вопросов', 'Проверяет documentTitle, openQuestions, question, missingDecision и impact.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","openQuestions","openQuestions[].question","openQuestions[].missingDecision","openQuestions[].impact"]}'::jsonb, '{"artifactType":"OPEN_QUESTIONS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('open-questions-contract-validator', 'Контракт открытых вопросов', 'Проверяет уникальность question, допустимые priority/status и диапазон confidence.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueQuestions":true,"priority":["CRITICAL","HIGH","MEDIUM","LOW"],"status":["OPEN","NEEDS_TRIAGE","DEFERRED","ANSWERED"],"confidenceRange":[0,1]}'::jsonb, '{"artifactType":"OPEN_QUESTIONS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('open-questions-source-coverage-validator', 'Покрытие исходных открытых вопросов', 'Проверяет, что явные unresolved/TBD/missing decision signals источника перенесены в openQuestions.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["open question","question","unclear","missing decision","tbd","todo","needs clarification"],"requiredPayloadPath":"openQuestions"}'::jsonb, '{"artifactType":"OPEN_QUESTIONS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('open-questions-citation-coverage-validator', 'Покрытие источниками открытых вопросов', 'Проверяет field-level citations для documentTitle, question, missingDecision, impact, priority, status, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","openQuestions[].question","openQuestions[].missingDecision","openQuestions[].impact","openQuestions[].priority","openQuestions[].status","openQuestions[].sourcePath","openQuestions[].sourceSnippet"]}'::jsonb, '{"artifactType":"OPEN_QUESTIONS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('open-questions-format-contract-validator', 'Markdown-контракт открытых вопросов', 'Проверяет итоговый markdown: заголовок, раздел Вопросы и таблицу открытых вопросов.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Вопросы","Источники"]}'::jsonb, '{"artifactType":"OPEN_QUESTIONS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('open-questions-required-fields-validator', 'Обязательные поля открытых вопросов', 'Проверяет documentTitle, openQuestions, question, missingDecision и impact.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","openQuestions","openQuestions[].question","openQuestions[].missingDecision","openQuestions[].impact"]}'::jsonb, '{"artifactType":"OPEN_QUESTIONS_PAGE"}'::jsonb, 'STABLE'),
        ('open-questions-contract-validator', 'Контракт открытых вопросов', 'Проверяет уникальность question, допустимые priority/status и диапазон confidence.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueQuestions":true,"priority":["CRITICAL","HIGH","MEDIUM","LOW"],"status":["OPEN","NEEDS_TRIAGE","DEFERRED","ANSWERED"],"confidenceRange":[0,1]}'::jsonb, '{"artifactType":"OPEN_QUESTIONS_PAGE"}'::jsonb, 'STABLE'),
        ('open-questions-source-coverage-validator', 'Покрытие исходных открытых вопросов', 'Проверяет, что явные unresolved/TBD/missing decision signals источника перенесены в openQuestions.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["open question","question","unclear","missing decision","tbd","todo","needs clarification"],"requiredPayloadPath":"openQuestions"}'::jsonb, '{"artifactType":"OPEN_QUESTIONS_PAGE"}'::jsonb, 'STABLE'),
        ('open-questions-citation-coverage-validator', 'Покрытие источниками открытых вопросов', 'Проверяет field-level citations для documentTitle, question, missingDecision, impact, priority, status, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","openQuestions[].question","openQuestions[].missingDecision","openQuestions[].impact","openQuestions[].priority","openQuestions[].status","openQuestions[].sourcePath","openQuestions[].sourceSnippet"]}'::jsonb, '{"artifactType":"OPEN_QUESTIONS_PAGE"}'::jsonb, 'STABLE'),
        ('open-questions-format-contract-validator', 'Markdown-контракт открытых вопросов', 'Проверяет итоговый markdown: заголовок, раздел Вопросы и таблицу открытых вопросов.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Вопросы","Источники"]}'::jsonb, '{"artifactType":"OPEN_QUESTIONS_PAGE"}'::jsonb, 'STABLE')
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
    'open-questions-page',
    'Открытые вопросы',
    'Самостоятельный artifact-agent шаблон: извлекает unresolved/TBD/unclear вопросы, недостающие решения, владельцев и риски, формирует markdown и валидирует покрытие без зависимости от окна "Декомпозиция".',
    'OPEN_QUESTIONS_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "OPEN_QUESTION", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "DEPENDENCY"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectOpenQuestions": true,
        "preserveAmbiguityContext": true,
        "requireMissingDecision": true,
        "primaryArtifact": "OPEN_QUESTIONS_PAGE"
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
WHERE contract.artifact_type = 'OPEN_QUESTIONS_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'OPEN_QUESTIONS_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Открытые вопросы',
    description = 'Самостоятельный artifact-agent шаблон: извлекает unresolved/TBD/unclear вопросы, недостающие решения, владельцев и риски, формирует markdown и валидирует покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'OPEN_QUESTIONS_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "OPEN_QUESTION", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "DEPENDENCY"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectOpenQuestions": true,
        "preserveAmbiguityContext": true,
        "requireMissingDecision": true,
        "primaryArtifact": "OPEN_QUESTIONS_PAGE"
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
WHERE template.key = 'open-questions-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '2.8.0', 0),
        ('open-question-extractor', '1.1.0', 10),
        ('open-question-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('open-questions-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'open-questions-page'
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
        ('open-questions-required-fields-validator', 10),
        ('open-questions-contract-validator', 20),
        ('open-questions-source-coverage-validator', 30),
        ('open-questions-citation-coverage-validator', 40),
        ('open-questions-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'open-questions-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
