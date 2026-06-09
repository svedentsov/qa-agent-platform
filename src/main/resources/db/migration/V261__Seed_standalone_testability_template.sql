-- Moves the "Тестируемость" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'TESTABILITY_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "testabilityItems", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "testabilityItems": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "subject", "statement", "observableBehavior", "expectedResults", "testabilityScore", "testabilityStatus", "recommendation"],
            "properties": {
              "id": { "type": "string" },
              "subject": { "type": "string" },
              "statement": { "type": "string" },
              "observableBehavior": { "type": "string" },
              "inputs": { "type": "array" },
              "expectedResults": { "type": "array" },
              "acceptanceCriteria": { "type": "array" },
              "testabilityScore": { "type": "number", "minimum": 0, "maximum": 1 },
              "testabilityStatus": { "type": "string", "enum": ["TESTABLE", "PARTIAL", "LOW", "NOT_TESTABLE"] },
              "gaps": { "type": "array" },
              "recommendation": { "type": "string" },
              "rationale": { "type": "string" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "confidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Тестируемость: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Login Requirements",
        "summary": "The login requirement is ready for test design.",
        "testabilityItems": [
          {
            "id": "TST-001",
            "subject": "Login requirement",
            "statement": "User can login with valid credentials",
            "observableBehavior": "Login success is visible",
            "inputs": ["valid username and password"],
            "expectedResults": ["dashboard opens"],
            "acceptanceCriteria": ["user session is created"],
            "testabilityScore": 0.88,
            "testabilityStatus": "TESTABLE",
            "gaps": [],
            "recommendation": "READY_FOR_TEST_DESIGN",
            "rationale": "The source includes behavior, input data, expected result and acceptance criterion.",
            "sourcePath": "Login Requirements",
            "sourceSnippet": "Testability Login requirement: User can login with valid credentials; observableBehavior Login success is visible; inputs valid username and password; expectedResult dashboard opens; acceptanceCriteria user session is created; score 0.88.",
            "confidence": 0.9,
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
            'testability-scorer',
            'Тестируемость',
            'Оценивает пригодность требований, правил и фрагментов для тест-дизайна: наблюдаемость поведения, входы, ожидаемые результаты и критерии приемки.',
            'EXTRACTION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["TESTABILITY","statement","observableBehavior","inputs","expectedResults","acceptanceCriteria","testabilityScore","testabilityStatus","recommendation","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["testabilityItems"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'testability-normalizer',
            'Нормализация тестируемости',
            'Нормализует TST-id, score 0..1, статус тестируемости, рекомендацию и недостающие части для страницы тестируемости.',
            'FORMATION',
            '{"requires":["testabilityItems.statement","testabilityItems.testabilityScore"]}'::jsonb,
            '{"patchFields":["testabilityItems.id","testabilityItems.testabilityStatus","testabilityItems.recommendation","testabilityItems.gaps"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'testability-markdown-writer',
            'Markdown-страница тестируемости',
            'Формирует markdown-страницу тестируемости с таблицей statement, observableBehavior, score, status, recommendation и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","testabilityItems"]}'::jsonb,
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
        ('testability-scorer', 'Тестируемость', 'Оценивает пригодность требований, правил и фрагментов для тест-дизайна: наблюдаемость поведения, входы, ожидаемые результаты и критерии приемки.', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["TESTABILITY","statement","observableBehavior","inputs","expectedResults","acceptanceCriteria","testabilityScore","testabilityStatus","recommendation","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["testabilityItems"]}'::jsonb, 'STABLE'),
        ('testability-normalizer', 'Нормализация тестируемости', 'Нормализует TST-id, score 0..1, статус тестируемости, рекомендацию и недостающие части для страницы тестируемости.', 'FORMATION', '{"requires":["testabilityItems.statement","testabilityItems.testabilityScore"]}'::jsonb, '{"patchFields":["testabilityItems.id","testabilityItems.testabilityStatus","testabilityItems.recommendation","testabilityItems.gaps"]}'::jsonb, 'STABLE'),
        ('testability-markdown-writer', 'Markdown-страница тестируемости', 'Формирует markdown-страницу тестируемости с таблицей statement, observableBehavior, score, status, recommendation и источниками.', 'FORMATTING', '{"requires":["documentTitle","testabilityItems"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '2.9.0',
            $$Разбери исходную страницу как источник для standalone артефакта "Тестируемость". Сохраняй заголовки, явные требования, правила, входные данные, ожидаемые результаты, критерии приемки, sourcePath и sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для TESTABILITY_PAGE.$$,
            $$[{"input":{"title":"Login Requirements","content":"Testability Login requirement: User can login with valid credentials; observableBehavior Login success is visible; inputs valid username and password; expectedResult dashboard opens; acceptanceCriteria user session is created; score 0.88."},"output":{"sourceSignals":["User can login with valid credentials","Login success is visible","dashboard opens"]}}]$$::jsonb,
            $$[{"name":"сохраняет признаки тестируемости","assertions":["statement не теряется","observableBehavior не теряется","expectedResults не теряются"]}]$$::jsonb,
            'Standalone document structure skill version for testability generation.',
            'STABLE'
        ),
        (
            'testability-scorer',
            '1.0.0',
            $$Оцени тестируемость только тех требований, правил и фрагментов, которые явно есть в источнике. Для каждого элемента верни id, subject, statement, observableBehavior, inputs, expectedResults, acceptanceCriteria, testabilityScore 0..1, testabilityStatus, gaps, recommendation, rationale, sourcePath, sourceSnippet и confidence. Высокий score ставь только при наличии наблюдаемого поведения, входов или условий и ожидаемого результата.$$,
            $$[{"input":{"content":"Testability Login requirement: User can login with valid credentials; observableBehavior Login success is visible; inputs valid username and password; expectedResult dashboard opens; acceptanceCriteria user session is created; score 0.88."},"output":{"testabilityItems":[{"statement":"User can login with valid credentials","observableBehavior":"Login success is visible","testabilityScore":0.88,"testabilityStatus":"TESTABLE"}]}}]$$::jsonb,
            $$[{"name":"выставляет score и статус","assertions":["testabilityScore в диапазоне 0..1","testabilityStatus заполнен","recommendation заполнена"]}]$$::jsonb,
            'Initial standalone testability scorer skill.',
            'STABLE'
        ),
        (
            'testability-normalizer',
            '1.0.0',
            $$Нормализуй testabilityItems: id должен идти как TST-001, TST-002; testabilityScore держи в диапазоне 0..1; testabilityStatus выбирай из TESTABLE, PARTIAL, LOW, NOT_TESTABLE; recommendation выбирай из READY_FOR_TEST_DESIGN, ADD_ACCEPTANCE_CRITERIA, CLARIFY_INPUTS, CLARIFY_EXPECTED_RESULT, SPLIT_REQUIREMENT, REVIEW. Не скрывай gaps: если нет входов, ожидаемого результата или критериев приемки, добавь недостающую часть.$$,
            $$[{"input":{"testabilityItems":[{"statement":"User can login","testabilityScore":0.88,"status":"testable"}]},"output":{"testabilityItems":[{"id":"TST-001","testabilityStatus":"TESTABLE","recommendation":"READY_FOR_TEST_DESIGN"}]}}]$$::jsonb,
            $$[{"name":"нормализует тестируемость","assertions":["id заполнен","score нормализован","status нормализован","recommendation нормализована"]}]$$::jsonb,
            'Initial standalone testability normalizer skill.',
            'STABLE'
        ),
        (
            'testability-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу тестируемости. Используй заголовок "# Тестируемость: {documentTitle}", раздел "## Сводка", раздел "## Оценка тестируемости" с таблицей ID/Объект/Утверждение/Поведение/Score/Статус/Рекомендация/Источник, затем детали каждого TST-элемента, "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Login Requirements","testabilityItems":[{"id":"TST-001","subject":"Login requirement","statement":"User can login with valid credentials","observableBehavior":"Login success is visible","testabilityScore":0.88,"testabilityStatus":"TESTABLE","recommendation":"READY_FOR_TEST_DESIGN"}]},"output":"# Тестируемость: Login Requirements\n\n## Оценка тестируемости\n\n| ID | Объект |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Оценка тестируемости","каждый testabilityItems[] выведен","score/status/recommendation видны"]}]$$::jsonb,
            'Initial standalone testability markdown writer skill.',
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
        ('testability-required-fields-validator', 'Обязательные поля тестируемости', 'Проверяет documentTitle, testabilityItems, statement, observableBehavior, expectedResults, testabilityStatus и recommendation.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","testabilityItems","testabilityItems[].statement","testabilityItems[].observableBehavior","testabilityItems[].expectedResults","testabilityItems[].testabilityStatus","testabilityItems[].recommendation"]}'::jsonb, '{"artifactType":"TESTABILITY_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('testability-contract-validator', 'Контракт тестируемости', 'Проверяет уникальность statement, score 0..1, допустимые status/recommendation и согласованность score со статусом.', 'CONSISTENCY', 'HIGH', TRUE, '{"scoreRange":[0,1],"status":["TESTABLE","PARTIAL","LOW","NOT_TESTABLE"],"recommendation":["READY_FOR_TEST_DESIGN","ADD_ACCEPTANCE_CRITERIA","CLARIFY_INPUTS","CLARIFY_EXPECTED_RESULT","SPLIT_REQUIREMENT","REVIEW"]}'::jsonb, '{"artifactType":"TESTABILITY_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('testability-source-coverage-validator', 'Покрытие исходной тестируемости', 'Проверяет, что явные признаки testability/observable/expected/acceptance criteria из источника перенесены в testabilityItems.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["testability","testable","observable behavior","input data","expected result","acceptance criteria"],"requiredPayloadPath":"testabilityItems"}'::jsonb, '{"artifactType":"TESTABILITY_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('testability-citation-coverage-validator', 'Покрытие источниками тестируемости', 'Проверяет field-level citations для documentTitle, statement, observableBehavior, score, status, recommendation, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","testabilityItems[].statement","testabilityItems[].observableBehavior","testabilityItems[].testabilityScore","testabilityItems[].testabilityStatus","testabilityItems[].recommendation","testabilityItems[].sourcePath","testabilityItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"TESTABILITY_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('testability-format-contract-validator', 'Markdown-контракт тестируемости', 'Проверяет итоговый markdown: заголовок, раздел Оценка тестируемости и таблицу testabilityItems.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Оценка тестируемости","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"TESTABILITY_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('testability-required-fields-validator', 'Обязательные поля тестируемости', 'Проверяет documentTitle, testabilityItems, statement, observableBehavior, expectedResults, testabilityStatus и recommendation.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","testabilityItems","testabilityItems[].statement","testabilityItems[].observableBehavior","testabilityItems[].expectedResults","testabilityItems[].testabilityStatus","testabilityItems[].recommendation"]}'::jsonb, '{"artifactType":"TESTABILITY_PAGE"}'::jsonb, 'STABLE'),
        ('testability-contract-validator', 'Контракт тестируемости', 'Проверяет уникальность statement, score 0..1, допустимые status/recommendation и согласованность score со статусом.', 'CONSISTENCY', 'HIGH', TRUE, '{"scoreRange":[0,1],"status":["TESTABLE","PARTIAL","LOW","NOT_TESTABLE"],"recommendation":["READY_FOR_TEST_DESIGN","ADD_ACCEPTANCE_CRITERIA","CLARIFY_INPUTS","CLARIFY_EXPECTED_RESULT","SPLIT_REQUIREMENT","REVIEW"]}'::jsonb, '{"artifactType":"TESTABILITY_PAGE"}'::jsonb, 'STABLE'),
        ('testability-source-coverage-validator', 'Покрытие исходной тестируемости', 'Проверяет, что явные признаки testability/observable/expected/acceptance criteria из источника перенесены в testabilityItems.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["testability","testable","observable behavior","input data","expected result","acceptance criteria"],"requiredPayloadPath":"testabilityItems"}'::jsonb, '{"artifactType":"TESTABILITY_PAGE"}'::jsonb, 'STABLE'),
        ('testability-citation-coverage-validator', 'Покрытие источниками тестируемости', 'Проверяет field-level citations для documentTitle, statement, observableBehavior, score, status, recommendation, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","testabilityItems[].statement","testabilityItems[].observableBehavior","testabilityItems[].testabilityScore","testabilityItems[].testabilityStatus","testabilityItems[].recommendation","testabilityItems[].sourcePath","testabilityItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"TESTABILITY_PAGE"}'::jsonb, 'STABLE'),
        ('testability-format-contract-validator', 'Markdown-контракт тестируемости', 'Проверяет итоговый markdown: заголовок, раздел Оценка тестируемости и таблицу testabilityItems.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Оценка тестируемости","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"TESTABILITY_PAGE"}'::jsonb, 'STABLE')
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
    'testability-page',
    'Тестируемость',
    'Самостоятельный artifact-agent шаблон: оценивает пригодность требований, правил и фрагментов для тест-дизайна, формирует markdown и валидирует покрытие без зависимости от окна "Декомпозиция".',
    'TESTABILITY_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "scoreTestability": true,
        "requireObservableBehavior": true,
        "requireExpectedResult": true,
        "requireAcceptanceCriteria": true,
        "minAverageTestability": 0.7,
        "primaryArtifact": "TESTABILITY_PAGE"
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
WHERE contract.artifact_type = 'TESTABILITY_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'TESTABILITY_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Тестируемость',
    description = 'Самостоятельный artifact-agent шаблон: оценивает пригодность требований, правил и фрагментов для тест-дизайна, формирует markdown и валидирует покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'TESTABILITY_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "scoreTestability": true,
        "requireObservableBehavior": true,
        "requireExpectedResult": true,
        "requireAcceptanceCriteria": true,
        "minAverageTestability": 0.7,
        "primaryArtifact": "TESTABILITY_PAGE"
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
WHERE template.key = 'testability-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '2.9.0', 0),
        ('testability-scorer', '1.0.0', 10),
        ('testability-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('testability-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'testability-page'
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
        ('testability-required-fields-validator', 10),
        ('testability-contract-validator', 20),
        ('testability-source-coverage-validator', 30),
        ('testability-citation-coverage-validator', 40),
        ('testability-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'testability-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
