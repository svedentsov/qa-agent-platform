-- Moves the "Согласованность" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'CONSISTENCY_AUDIT_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "consistencyFindings", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "consistencyFindings": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "leftStatement", "rightStatement", "issueType", "consistencyStatus", "severity", "recommendation"],
            "properties": {
              "id": { "type": "string" },
              "subject": { "type": "string" },
              "leftFragmentId": { "type": "string" },
              "leftStatement": { "type": "string" },
              "rightFragmentId": { "type": "string" },
              "rightStatement": { "type": "string" },
              "issueType": { "type": "string" },
              "consistencyStatus": { "type": "string" },
              "severity": { "type": "string" },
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
    '# Согласованность: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Requirements",
        "summary": "Payment status statements contradict each other after authorization.",
        "consistencyFindings": [
          {
            "id": "CON-001",
            "subject": "Payment status",
            "leftFragmentId": "REQ-001",
            "leftStatement": "Payment status is COMPLETED after authorization",
            "rightFragmentId": "REQ-002",
            "rightStatement": "Payment status remains PENDING until capture",
            "issueType": "STATUS_CONFLICT",
            "consistencyStatus": "INCONSISTENT",
            "severity": "HIGH",
            "recommendation": "REVIEW",
            "rationale": "The same payment lifecycle stage has two incompatible statuses.",
            "sourcePath": "Payments/Status",
            "sourceSnippet": "Contradiction Payment status is COMPLETED after authorization vs Payment status remains PENDING until capture; severity HIGH; recommendation REVIEW.",
            "confidence": 0.86,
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
            'consistency-checker-specialist',
            'Согласованность',
            'Ищет противоречия между правилами, статусами, событиями, API-примерами и поведением, зависящим от конфигурации.',
            'EXTRACTION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["CONSISTENCY_FINDING","leftStatement","rightStatement","issueType","consistencyStatus","severity","recommendation","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["consistencyFindings","openQuestions"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'consistency-normalizer',
            'Нормализация согласованности',
            'Нормализует CON-id, issueType, consistencyStatus, severity, recommendation и пару проверяемых утверждений.',
            'FORMATION',
            '{"requires":["consistencyFindings.leftStatement","consistencyFindings.rightStatement","consistencyFindings.consistencyStatus"]}'::jsonb,
            '{"patchFields":["consistencyFindings.id","consistencyFindings.issueType","consistencyFindings.consistencyStatus","consistencyFindings.severity","consistencyFindings.recommendation"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'consistency-markdown-writer',
            'Markdown-страница согласованности',
            'Формирует markdown-страницу проверки согласованности с таблицей statements, issueType, status, severity, recommendation и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","consistencyFindings"]}'::jsonb,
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
        ('consistency-checker-specialist', 'Согласованность', 'Ищет противоречия между правилами, статусами, событиями, API-примерами и поведением, зависящим от конфигурации.', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["CONSISTENCY_FINDING","leftStatement","rightStatement","issueType","consistencyStatus","severity","recommendation","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["consistencyFindings","openQuestions"]}'::jsonb, 'STABLE'),
        ('consistency-normalizer', 'Нормализация согласованности', 'Нормализует CON-id, issueType, consistencyStatus, severity, recommendation и пару проверяемых утверждений.', 'FORMATION', '{"requires":["consistencyFindings.leftStatement","consistencyFindings.rightStatement","consistencyFindings.consistencyStatus"]}'::jsonb, '{"patchFields":["consistencyFindings.id","consistencyFindings.issueType","consistencyFindings.consistencyStatus","consistencyFindings.severity","consistencyFindings.recommendation"]}'::jsonb, 'STABLE'),
        ('consistency-markdown-writer', 'Markdown-страница согласованности', 'Формирует markdown-страницу проверки согласованности с таблицей statements, issueType, status, severity, recommendation и источниками.', 'FORMATTING', '{"requires":["documentTitle","consistencyFindings"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '2.7.0',
            $$Разбери исходную страницу как структурный источник для артефакта "Согласованность". Сохраняй заголовки, строки с contradiction, inconsistency, conflict, incompatible, mismatch, status conflict, rule conflict, API example mismatch, config dependency, sourcePath и sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для извлечения CONSISTENCY_AUDIT_PAGE.$$,
            $$[{"input":{"title":"Payment Requirements","content":"Contradiction Payment status is COMPLETED after authorization vs Payment status remains PENDING until capture; severity HIGH; recommendation REVIEW."},"output":{"sourceSignals":["Payment status is COMPLETED","Payment status remains PENDING","HIGH","REVIEW"]}}]$$::jsonb,
            $$[{"name":"сохраняет признаки противоречий","assertions":["leftStatement не теряется","rightStatement не теряется","severity не теряется"]}]$$::jsonb,
            'Standalone document structure skill version for consistency audit generation.',
            'STABLE'
        ),
        (
            'consistency-checker-specialist',
            '1.0.0',
            $$Ищи противоречия между правилами, статусами, событиями, примерами API и поведением, зависящим от конфигурации. Для каждой проверки верни id, subject, leftFragmentId, leftStatement, rightFragmentId, rightStatement, issueType, consistencyStatus, severity, recommendation, rationale, sourcePath, sourceSnippet и confidence. Не называй разные уровни детализации противоречием, если оба утверждения могут быть верны одновременно.$$,
            $$[{"input":{"content":"Contradiction Payment status is COMPLETED after authorization vs Payment status remains PENDING until capture; severity HIGH; recommendation REVIEW."},"output":{"consistencyFindings":[{"subject":"Payment status","leftStatement":"Payment status is COMPLETED after authorization","rightStatement":"Payment status remains PENDING until capture","issueType":"STATUS_CONFLICT","consistencyStatus":"INCONSISTENT","severity":"HIGH","recommendation":"REVIEW"}]}}]$$::jsonb,
            $$[{"name":"находит противоречие статусов","assertions":["leftStatement заполнен","rightStatement заполнен","consistencyStatus заполнен"]}]$$::jsonb,
            'Initial standalone consistency checker skill.',
            'STABLE'
        ),
        (
            'consistency-normalizer',
            '1.0.0',
            $$Нормализуй consistencyFindings: id должен идти как CON-001, CON-002; issueType используй из CONTRADICTION, STATUS_CONFLICT, RULE_CONFLICT, EXAMPLE_MISMATCH, CONFIG_DEPENDENCY, TERMINOLOGY_DRIFT; consistencyStatus используй из CONSISTENT, INCONSISTENT, PARTIAL, NEEDS_REVIEW; severity используй из CRITICAL, HIGH, MEDIUM, LOW; recommendation используй из ALIGN_RULES, UPDATE_SOURCE, SPLIT_CASES, ADD_CONDITION, KEEP_AS_IS, REVIEW.$$,
            $$[{"input":{"consistencyFindings":[{"leftStatement":"Status is COMPLETED","rightStatement":"Status is PENDING","type":"status conflict","status":"inconsistent","severity":"high","action":"review"}]},"output":{"consistencyFindings":[{"id":"CON-001","issueType":"STATUS_CONFLICT","consistencyStatus":"INCONSISTENT","severity":"HIGH","recommendation":"REVIEW"}]}}]$$::jsonb,
            $$[{"name":"нормализует вердикт согласованности","assertions":["id заполнен","issueType нормализован","consistencyStatus нормализован"]}]$$::jsonb,
            'Initial standalone consistency normalizer skill.',
            'STABLE'
        ),
        (
            'consistency-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу согласованности. Используй заголовок "# Согласованность: {documentTitle}", раздел "## Сводка", раздел "## Проверки согласованности" с таблицей ID/Тема/Первое утверждение/Второе утверждение/Тип/Статус/Severity/Рекомендация/Источник, затем детали каждой проверки, "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payment Requirements","consistencyFindings":[{"id":"CON-001","leftStatement":"Payment status is COMPLETED","rightStatement":"Payment status is PENDING","issueType":"STATUS_CONFLICT","consistencyStatus":"INCONSISTENT","severity":"HIGH","recommendation":"REVIEW"}]},"output":"# Согласованность: Payment Requirements\n\n## Проверки согласованности\n\n| ID | Тема | Первое утверждение |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Проверки согласованности","каждая проверка выведена","status виден в таблице"]}]$$::jsonb,
            'Initial standalone consistency markdown writer skill.',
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
        ('consistency-required-fields-validator', 'Обязательные поля согласованности', 'Проверяет documentTitle, consistencyFindings, leftStatement, rightStatement, issueType, consistencyStatus и recommendation.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","consistencyFindings","consistencyFindings[].leftStatement","consistencyFindings[].rightStatement","consistencyFindings[].issueType","consistencyFindings[].consistencyStatus","consistencyFindings[].recommendation"]}'::jsonb, '{"artifactType":"CONSISTENCY_AUDIT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('consistency-contract-validator', 'Контракт согласованности', 'Проверяет уникальность пар утверждений, отсутствие self-comparison, диапазон confidence и согласованность status с issueType.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniquePairs":true,"noSelfComparison":true,"confidenceRange":[0,1],"consistentCannotHaveConflictType":true}'::jsonb, '{"artifactType":"CONSISTENCY_AUDIT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('consistency-source-coverage-validator', 'Покрытие исходной согласованности', 'Проверяет, что явные contradiction/inconsistency/conflict signals источника перенесены в consistencyFindings.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["contradiction","inconsistency","conflict","mismatch"],"requiredPayloadPath":"consistencyFindings"}'::jsonb, '{"artifactType":"CONSISTENCY_AUDIT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('consistency-citation-coverage-validator', 'Покрытие источниками согласованности', 'Проверяет field-level citations для documentTitle, leftStatement, rightStatement, issueType, consistencyStatus, severity, recommendation, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","consistencyFindings[].leftStatement","consistencyFindings[].rightStatement","consistencyFindings[].issueType","consistencyFindings[].consistencyStatus","consistencyFindings[].severity","consistencyFindings[].recommendation","consistencyFindings[].sourcePath","consistencyFindings[].sourceSnippet"]}'::jsonb, '{"artifactType":"CONSISTENCY_AUDIT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('consistency-format-contract-validator', 'Markdown-контракт согласованности', 'Проверяет итоговый markdown: заголовок, раздел Проверки согласованности и таблицу вердиктов.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Проверки согласованности","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"CONSISTENCY_AUDIT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('consistency-required-fields-validator', 'Обязательные поля согласованности', 'Проверяет documentTitle, consistencyFindings, leftStatement, rightStatement, issueType, consistencyStatus и recommendation.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","consistencyFindings","consistencyFindings[].leftStatement","consistencyFindings[].rightStatement","consistencyFindings[].issueType","consistencyFindings[].consistencyStatus","consistencyFindings[].recommendation"]}'::jsonb, '{"artifactType":"CONSISTENCY_AUDIT_PAGE"}'::jsonb, 'STABLE'),
        ('consistency-contract-validator', 'Контракт согласованности', 'Проверяет уникальность пар утверждений, отсутствие self-comparison, диапазон confidence и согласованность status с issueType.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniquePairs":true,"noSelfComparison":true,"confidenceRange":[0,1],"consistentCannotHaveConflictType":true}'::jsonb, '{"artifactType":"CONSISTENCY_AUDIT_PAGE"}'::jsonb, 'STABLE'),
        ('consistency-source-coverage-validator', 'Покрытие исходной согласованности', 'Проверяет, что явные contradiction/inconsistency/conflict signals источника перенесены в consistencyFindings.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["contradiction","inconsistency","conflict","mismatch"],"requiredPayloadPath":"consistencyFindings"}'::jsonb, '{"artifactType":"CONSISTENCY_AUDIT_PAGE"}'::jsonb, 'STABLE'),
        ('consistency-citation-coverage-validator', 'Покрытие источниками согласованности', 'Проверяет field-level citations для documentTitle, leftStatement, rightStatement, issueType, consistencyStatus, severity, recommendation, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","consistencyFindings[].leftStatement","consistencyFindings[].rightStatement","consistencyFindings[].issueType","consistencyFindings[].consistencyStatus","consistencyFindings[].severity","consistencyFindings[].recommendation","consistencyFindings[].sourcePath","consistencyFindings[].sourceSnippet"]}'::jsonb, '{"artifactType":"CONSISTENCY_AUDIT_PAGE"}'::jsonb, 'STABLE'),
        ('consistency-format-contract-validator', 'Markdown-контракт согласованности', 'Проверяет итоговый markdown: заголовок, раздел Проверки согласованности и таблицу вердиктов.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Проверки согласованности","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"CONSISTENCY_AUDIT_PAGE"}'::jsonb, 'STABLE')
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
    'consistency-audit-page',
    'Согласованность',
    'Самостоятельный artifact-agent шаблон: ищет противоречия между правилами, статусами, событиями, API-примерами и конфигурационно-зависимым поведением без зависимости от окна "Декомпозиция".',
    'CONSISTENCY_AUDIT_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "DEPENDENCY", "CONFIGURATION", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectContradictions": true,
        "preserveConfigurationContext": true,
        "maxUnresolvedConsistencyIssueRate": 0.05,
        "primaryArtifact": "CONSISTENCY_AUDIT_PAGE"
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
WHERE contract.artifact_type = 'CONSISTENCY_AUDIT_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'CONSISTENCY_AUDIT_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Согласованность',
    description = 'Самостоятельный artifact-agent шаблон: ищет противоречия между правилами, статусами, событиями, API-примерами и конфигурационно-зависимым поведением без зависимости от окна "Декомпозиция".',
    artifact_type = 'CONSISTENCY_AUDIT_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "DEPENDENCY", "CONFIGURATION", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectContradictions": true,
        "preserveConfigurationContext": true,
        "maxUnresolvedConsistencyIssueRate": 0.05,
        "primaryArtifact": "CONSISTENCY_AUDIT_PAGE"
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
WHERE template.key = 'consistency-audit-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '2.7.0', 0),
        ('consistency-checker-specialist', '1.0.0', 10),
        ('consistency-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('consistency-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'consistency-audit-page'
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
        ('consistency-required-fields-validator', 10),
        ('consistency-contract-validator', 20),
        ('consistency-source-coverage-validator', 30),
        ('consistency-citation-coverage-validator', 40),
        ('consistency-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'consistency-audit-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
