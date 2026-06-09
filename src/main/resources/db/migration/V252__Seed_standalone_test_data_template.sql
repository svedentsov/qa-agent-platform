-- Moves the "Тестовые данные" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'TEST_DATA_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "testDataSets", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "testDataSets": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "dataset", "records"],
            "properties": {
              "id": { "type": "string" },
              "dataset": { "type": "string" },
              "purpose": { "type": "string" },
              "scenario": { "type": "string" },
              "fixtureType": { "type": "string" },
              "records": {
                "type": "array",
                "items": {
                  "type": "object",
                  "required": ["name"],
                  "properties": {
                    "name": { "type": "string" },
                    "values": { "type": "object" },
                    "expectedUse": { "type": "string" },
                    "category": { "type": "string" },
                    "sourcePath": { "type": "string" },
                    "sourceSnippet": { "type": "string" },
                    "sourceCitationIds": { "type": "array" }
                  }
                }
              },
              "constraints": { "type": "array" },
              "boundaryValues": { "type": "array" },
              "preconditions": { "type": "array" },
              "dataDependencies": { "type": "array" },
              "risks": { "type": "array" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "testDataConfidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Тестовые данные: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Test Data",
        "summary": "Boundary records for payment amount checks.",
        "testDataSets": [
          {
            "id": "TD-001",
            "dataset": "Payment amount boundaries",
            "purpose": "Validate payment amount boundary",
            "scenario": "Payment amount validation",
            "fixtureType": "BOUNDARY",
            "records": [
              {
                "name": "order-at-limit",
                "values": { "amount": "5000" },
                "expectedUse": "accepted",
                "category": "BOUNDARY",
                "sourcePath": "Payment Test Data",
                "sourceSnippet": "Use order amount 5000 and 5001 for boundary checks.",
                "sourceCitationIds": []
              }
            ],
            "constraints": ["amount must be positive"],
            "boundaryValues": ["5000", "5001"],
            "preconditions": [],
            "dataDependencies": [],
            "risks": [],
            "sourcePath": "Payment Test Data",
            "sourceSnippet": "Use order amount 5000 and 5001 for boundary checks.",
            "testDataConfidence": 0.88,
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
            'test-data-specialist',
            'Тестовые данные',
            'Извлекает фикстуры, наборы данных, предусловия, граничные значения, точные примеры записей и зависимости данных для тестов без запуска окна "Декомпозиция".',
            'EXTRACTION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["TEST_DATA","dataset","records","constraints","boundaryValues","preconditions","dataDependencies","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["testDataSets","openQuestions"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'test-data-normalizer',
            'Нормализация тестовых данных',
            'Нормализует TD-id, dataset, fixtureType, records, constraints, boundaryValues и testDataConfidence.',
            'FORMATION',
            '{"requires":["testDataSets.dataset","testDataSets.records.name"]}'::jsonb,
            '{"patchFields":["testDataSets.id","testDataSets.fixtureType","testDataSets.records","testDataSets.constraints","testDataSets.boundaryValues","testDataSets.testDataConfidence"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'test-data-markdown-writer',
            'Markdown-страница тестовых данных',
            'Формирует итоговую markdown-страницу тестовых данных с наборами, records, constraints, boundary values, предусловиями, зависимостями данных и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","testDataSets"]}'::jsonb,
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
        ('test-data-specialist', 'Тестовые данные', 'Извлекает фикстуры, наборы данных, предусловия, граничные значения, точные примеры записей и зависимости данных для тестов без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["TEST_DATA","dataset","records","constraints","boundaryValues","preconditions","dataDependencies","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["testDataSets","openQuestions"]}'::jsonb, 'STABLE'),
        ('test-data-normalizer', 'Нормализация тестовых данных', 'Нормализует TD-id, dataset, fixtureType, records, constraints, boundaryValues и testDataConfidence.', 'FORMATION', '{"requires":["testDataSets.dataset","testDataSets.records.name"]}'::jsonb, '{"patchFields":["testDataSets.id","testDataSets.fixtureType","testDataSets.records","testDataSets.constraints","testDataSets.boundaryValues","testDataSets.testDataConfidence"]}'::jsonb, 'STABLE'),
        ('test-data-markdown-writer', 'Markdown-страница тестовых данных', 'Формирует итоговую markdown-страницу тестовых данных с наборами, records, constraints, boundary values, предусловиями, зависимостями данных и источниками.', 'FORMATTING', '{"requires":["documentTitle","testDataSets"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '2.0.0',
            $$Разбери исходную страницу как структурный источник для артефакта "Тестовые данные". Сохраняй заголовки, строки с test data, fixture, sample, dataset, record, граничными значениями, предусловиями, constraints, data dependencies, sourcePath и короткий sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для извлечения TEST_DATA.$$,
            $$[{"input":{"title":"Payment Test Data","content":"Use amount 5000 and 5001 as boundary records."},"output":{"sourceSignals":["5000","5001","boundary records"]}}]$$::jsonb,
            $$[{"name":"сохраняет тестовые данные","assertions":["dataset не теряется","record name не теряется","точные значения остаются в sourceSnippet"]}]$$::jsonb,
            'Standalone document structure skill version for test data artifact generation.',
            'STABLE'
        ),
        (
            'test-data-specialist',
            '1.0.0',
            $$Извлекай fixtures, samples, datasets, reusable test data, one-off examples, boundary values, preconditions, constraints и data dependencies как testDataSets. Для каждого набора верни id, dataset, purpose, scenario, fixtureType, records, constraints, boundaryValues, preconditions, dataDependencies, risks, sourcePath, sourceSnippet и testDataConfidence. Сохраняй точные значения примеров, когда это возможно. Отделяй переиспользуемые фикстуры от разовых примеров. Не придумывай значения, records и constraints без источника; спорные места выноси в openQuestions.$$,
            $$[{"input":{"content":"Payment amount boundaries: record order-at-limit amount=5000 expected accepted; record order-over-limit amount=5001 expected rejected; constraints: amount must be positive."},"output":{"testDataSets":[{"dataset":"Payment amount boundaries","records":[{"name":"order-at-limit","values":{"amount":"5000"},"expectedUse":"accepted"},{"name":"order-over-limit","values":{"amount":"5001"},"expectedUse":"rejected"}],"constraints":["amount must be positive"],"boundaryValues":["5000","5001"]}]}}]$$::jsonb,
            $$[{"name":"извлекает records и значения","assertions":["dataset заполнен","records[].name подтвержден источником","точные values сохранены","constraints не теряются"]}]$$::jsonb,
            'Initial standalone test data specialist skill.',
            'STABLE'
        ),
        (
            'test-data-normalizer',
            '1.0.0',
            $$Нормализуй testDataSets: id должен идти как TD-001, TD-002; fixtureType приводи к FIXTURE, SAMPLE, BOUNDARY, PRECONDITION, DEPENDENCY или DATASET; records должны иметь name, values, expectedUse, category, sourcePath, sourceSnippet и sourceCitationIds; constraints, boundaryValues, preconditions, dataDependencies и risks должны быть массивами строк; testDataConfidence держи в диапазоне 0..1.$$,
            $$[{"input":{"testDataSets":[{"dataset":"Boundary values","records":[{"name":"over-limit","values":{"amount":"5001"}}]}]},"output":{"testDataSets":[{"id":"TD-001","fixtureType":"BOUNDARY","records":[{"name":"over-limit","category":"BOUNDARY"}],"testDataConfidence":0.75}]}}]$$::jsonb,
            $$[{"name":"нормализует test data","assertions":["id заполнен","record names уникальны","values остаются структурированными"]}]$$::jsonb,
            'Initial standalone test data normalizer skill.',
            'STABLE'
        ),
        (
            'test-data-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу тестовых данных. Используй заголовок "# Тестовые данные: {documentTitle}", раздел "## Сводка", раздел "## Наборы данных" с каждым dataset, таблицы Records с name, values, category, expectedUse и sourcePath, затем ограничения, граничные значения, предусловия, зависимости данных, риски, "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payment Test Data","testDataSets":[{"id":"TD-001","dataset":"Payment amount boundaries","records":[{"name":"order-at-limit","values":{"amount":"5000"},"category":"BOUNDARY","expectedUse":"accepted"}]}]},"output":"# Тестовые данные: Payment Test Data\n\n## Наборы данных\n\n### TD-001 - Payment amount boundaries"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Наборы данных","каждый dataset выведен","каждый record выведен таблицей"]}]$$::jsonb,
            'Initial standalone test data markdown writer skill.',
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
        ('test-data-required-fields-validator', 'Обязательные поля тестовых данных', 'Проверяет documentTitle, testDataSets, dataset и наличие records, constraints или boundaryValues.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","testDataSets","testDataSets[].dataset"],"requiredAnyPerDataset":["records","constraints","boundaryValues"]}'::jsonb, '{"artifactType":"TEST_DATA_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('test-data-record-contract-validator', 'Контракт записей тестовых данных', 'Проверяет уникальность datasets и records, а также values или expectedUse для каждой записи.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueDatasets":true,"uniqueRecords":true,"recordRequiresAny":["values","expectedUse"]}'::jsonb, '{"artifactType":"TEST_DATA_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('test-data-source-coverage-validator', 'Покрытие исходных тестовых данных', 'Проверяет, что явные fixtures, samples, records, constraints и boundary values источника перенесены в testDataSets.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["dataset","records","constraints","boundaryValues","preconditions","dataDependencies"],"requiredPayloadPath":"testDataSets"}'::jsonb, '{"artifactType":"TEST_DATA_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('test-data-citation-coverage-validator', 'Покрытие источниками тестовых данных', 'Проверяет field-level citations для documentTitle, testDataSets[].dataset и testDataSets[].records[].name.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","testDataSets[].dataset","testDataSets[].records[].name"]}'::jsonb, '{"artifactType":"TEST_DATA_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('test-data-format-contract-validator', 'Markdown-контракт тестовых данных', 'Проверяет итоговый markdown: заголовок, раздел Наборы данных и таблицы records.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Наборы данных","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"TEST_DATA_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('test-data-required-fields-validator', 'Обязательные поля тестовых данных', 'Проверяет documentTitle, testDataSets, dataset и наличие records, constraints или boundaryValues.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","testDataSets","testDataSets[].dataset"],"requiredAnyPerDataset":["records","constraints","boundaryValues"]}'::jsonb, '{"artifactType":"TEST_DATA_PAGE"}'::jsonb, 'STABLE'),
        ('test-data-record-contract-validator', 'Контракт записей тестовых данных', 'Проверяет уникальность datasets и records, а также values или expectedUse для каждой записи.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueDatasets":true,"uniqueRecords":true,"recordRequiresAny":["values","expectedUse"]}'::jsonb, '{"artifactType":"TEST_DATA_PAGE"}'::jsonb, 'STABLE'),
        ('test-data-source-coverage-validator', 'Покрытие исходных тестовых данных', 'Проверяет, что явные fixtures, samples, records, constraints и boundary values источника перенесены в testDataSets.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["dataset","records","constraints","boundaryValues","preconditions","dataDependencies"],"requiredPayloadPath":"testDataSets"}'::jsonb, '{"artifactType":"TEST_DATA_PAGE"}'::jsonb, 'STABLE'),
        ('test-data-citation-coverage-validator', 'Покрытие источниками тестовых данных', 'Проверяет field-level citations для documentTitle, testDataSets[].dataset и testDataSets[].records[].name.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","testDataSets[].dataset","testDataSets[].records[].name"]}'::jsonb, '{"artifactType":"TEST_DATA_PAGE"}'::jsonb, 'STABLE'),
        ('test-data-format-contract-validator', 'Markdown-контракт тестовых данных', 'Проверяет итоговый markdown: заголовок, раздел Наборы данных и таблицы records.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Наборы данных","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"TEST_DATA_PAGE"}'::jsonb, 'STABLE')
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
    'test-data-page',
    'Тестовые данные',
    'Самостоятельный artifact-agent шаблон: извлекает фикстуры, примеры, наборы данных, предусловия, граничные значения и зависимости данных, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    'TEST_DATA_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "TEST_DATA", "DATA_CONTRACT", "REQUIREMENT", "BUSINESS_RULE", "CONFIGURATION", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractTestData": true,
        "preserveExactValues": true,
        "separateFixturesFromExamples": true,
        "preserveBoundaryValues": true,
        "primaryArtifact": "TEST_DATA_PAGE"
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
WHERE contract.artifact_type = 'TEST_DATA_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'TEST_DATA_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Тестовые данные',
    description = 'Самостоятельный artifact-agent шаблон: извлекает фикстуры, примеры, наборы данных, предусловия, граничные значения и зависимости данных, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'TEST_DATA_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "TEST_DATA", "DATA_CONTRACT", "REQUIREMENT", "BUSINESS_RULE", "CONFIGURATION", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractTestData": true,
        "preserveExactValues": true,
        "separateFixturesFromExamples": true,
        "preserveBoundaryValues": true,
        "primaryArtifact": "TEST_DATA_PAGE"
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
WHERE template.key = 'test-data-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '2.0.0', 0),
        ('test-data-specialist', '1.0.0', 10),
        ('test-data-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('test-data-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'test-data-page'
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
        ('test-data-required-fields-validator', 10),
        ('test-data-record-contract-validator', 20),
        ('test-data-source-coverage-validator', 30),
        ('test-data-citation-coverage-validator', 40),
        ('test-data-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'test-data-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
