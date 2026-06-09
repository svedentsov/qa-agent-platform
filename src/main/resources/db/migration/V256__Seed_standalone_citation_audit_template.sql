-- Moves the "Цитирование" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'CITATION_AUDIT_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "citationFindings", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "citationFindings": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "claim", "sourcePath", "sourceSnippet", "coverageStatus"],
            "properties": {
              "id": { "type": "string" },
              "claim": { "type": "string" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "citationTarget": { "type": "string" },
              "coverageStatus": { "type": "string" },
              "issueType": { "type": "string" },
              "confidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "recommendation": { "type": "string" },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Цитирование: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Evidence",
        "summary": "Claims from the payment document were checked against source paths and source snippets.",
        "citationFindings": [
          {
            "id": "CIT-001",
            "claim": "Payment requires fraud check",
            "sourcePath": "Payments/Risk",
            "sourceSnippet": "Payments require Fraud API check before authorization.",
            "citationTarget": "requirements[0].statement",
            "coverageStatus": "SUPPORTED",
            "issueType": "NONE",
            "confidence": 0.91,
            "recommendation": "Citation is sufficient.",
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
            'source-citation-verifier',
            'Цитирование',
            'Проверяет, что фрагмент реально основан на источнике: для каждого claim требует sourcePath, sourceSnippet, статус покрытия и рекомендацию.',
            'EXTRACTION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["CLAIM","sourcePath","sourceSnippet","coverageStatus","issueType","confidence","recommendation"]}'::jsonb,
            '{"patchFields":["citationFindings","openQuestions"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'citation-audit-normalizer',
            'Нормализация цитирования',
            'Нормализует CIT-id, coverageStatus, issueType, confidence, sourcePath и sourceSnippet для страницы проверки цитирования.',
            'FORMATION',
            '{"requires":["citationFindings.claim","citationFindings.sourcePath","citationFindings.sourceSnippet"]}'::jsonb,
            '{"patchFields":["citationFindings.id","citationFindings.coverageStatus","citationFindings.issueType","citationFindings.confidence"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'citation-audit-markdown-writer',
            'Markdown-страница цитирования',
            'Формирует итоговую markdown-страницу проверки цитирования с таблицей claim, coverageStatus, issueType, sourcePath, sourceSnippet и рекомендациями.',
            'FORMATTING',
            '{"requires":["documentTitle","citationFindings"]}'::jsonb,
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
        ('source-citation-verifier', 'Цитирование', 'Проверяет, что фрагмент реально основан на источнике: для каждого claim требует sourcePath, sourceSnippet, статус покрытия и рекомендацию.', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["CLAIM","sourcePath","sourceSnippet","coverageStatus","issueType","confidence","recommendation"]}'::jsonb, '{"patchFields":["citationFindings","openQuestions"]}'::jsonb, 'STABLE'),
        ('citation-audit-normalizer', 'Нормализация цитирования', 'Нормализует CIT-id, coverageStatus, issueType, confidence, sourcePath и sourceSnippet для страницы проверки цитирования.', 'FORMATION', '{"requires":["citationFindings.claim","citationFindings.sourcePath","citationFindings.sourceSnippet"]}'::jsonb, '{"patchFields":["citationFindings.id","citationFindings.coverageStatus","citationFindings.issueType","citationFindings.confidence"]}'::jsonb, 'STABLE'),
        ('citation-audit-markdown-writer', 'Markdown-страница цитирования', 'Формирует итоговую markdown-страницу проверки цитирования с таблицей claim, coverageStatus, issueType, sourcePath, sourceSnippet и рекомендациями.', 'FORMATTING', '{"requires":["documentTitle","citationFindings"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '2.4.0',
            $$Разбери исходную страницу как структурный источник для артефакта "Цитирование". Сохраняй заголовки, строки с claim, assertion, fact, citation, sourcePath, sourceSnippet, evidence, quote, coverageStatus и короткий sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для извлечения CITATION_AUDIT_PAGE.$$,
            $$[{"input":{"title":"Payment Evidence","content":"Claim Payment requires fraud check; sourcePath Payments/Risk; sourceSnippet Payments require Fraud API check before authorization."},"output":{"sourceSignals":["Payment requires fraud check","Payments/Risk","Fraud API check"]}}]$$::jsonb,
            $$[{"name":"сохраняет источники цитирования","assertions":["sourcePath не теряется","sourceSnippet не теряется","claim не теряется"]}]$$::jsonb,
            'Standalone document structure skill version for citation audit artifact generation.',
            'STABLE'
        ),
        (
            'source-citation-verifier',
            '1.0.0',
            $$Проверяй, что каждое утверждение реально основано на источнике. Для каждого claim верни id, claim, sourcePath, sourceSnippet, citationTarget, coverageStatus, issueType, confidence, recommendation и sourceCitationIds. Если источник содержит достаточно контекста, sourcePath и sourceSnippet обязательны. Не помечай claim как SUPPORTED без явного sourceSnippet; спорные места выноси в openQuestions.$$,
            $$[{"input":{"content":"Claim Payment requires fraud check; sourcePath Payments/Risk; sourceSnippet Payments require Fraud API check before authorization."},"output":{"citationFindings":[{"claim":"Payment requires fraud check","sourcePath":"Payments/Risk","sourceSnippet":"Payments require Fraud API check before authorization.","coverageStatus":"SUPPORTED","issueType":"NONE"}]}}]$$::jsonb,
            $$[{"name":"требует sourcePath и sourceSnippet","assertions":["citationFindings[].claim заполнен","citationFindings[].sourcePath заполнен","citationFindings[].sourceSnippet заполнен"]}]$$::jsonb,
            'Initial standalone source citation verifier skill.',
            'STABLE'
        ),
        (
            'citation-audit-normalizer',
            '1.0.0',
            $$Нормализуй citationFindings: id должен идти как CIT-001, CIT-002; coverageStatus используй из SUPPORTED, PARTIAL, UNSUPPORTED, MISSING_SOURCE, LOW_CONFIDENCE; issueType используй из NONE, MISSING_SOURCE_PATH, MISSING_SOURCE_SNIPPET, WEAK_EVIDENCE, CONFLICT, LOW_CONFIDENCE; confidence держи в диапазоне 0..1.$$,
            $$[{"input":{"citationFindings":[{"claim":"Payment requires fraud check","sourcePath":"Payments/Risk","sourceSnippet":"Fraud API check","status":"ok"}]},"output":{"citationFindings":[{"id":"CIT-001","coverageStatus":"SUPPORTED","issueType":"NONE","confidence":0.75}]}}]$$::jsonb,
            $$[{"name":"нормализует статусы цитирования","assertions":["id заполнен","coverageStatus нормализован","issueType нормализован"]}]$$::jsonb,
            'Initial standalone citation audit normalizer skill.',
            'STABLE'
        ),
        (
            'citation-audit-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу проверки цитирования. Используй заголовок "# Цитирование: {documentTitle}", раздел "## Сводка", раздел "## Проверки цитирования" с таблицей ID/Утверждение/Статус/Проблема/Уверенность/Источник/Фрагмент/Рекомендация, затем детали каждой проверки, "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payment Evidence","citationFindings":[{"id":"CIT-001","claim":"Payment requires fraud check","sourcePath":"Payments/Risk","sourceSnippet":"Fraud API check","coverageStatus":"SUPPORTED","issueType":"NONE"}]},"output":"# Цитирование: Payment Evidence\n\n## Проверки цитирования\n\n| ID | Утверждение | Статус |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Проверки цитирования","каждый claim выведен","sourcePath и sourceSnippet видны"]}]$$::jsonb,
            'Initial standalone citation audit markdown writer skill.',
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
        ('citation-audit-required-fields-validator', 'Обязательные поля цитирования', 'Проверяет documentTitle, citationFindings, claim, sourcePath, sourceSnippet и coverageStatus.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","citationFindings","citationFindings[].claim","citationFindings[].sourcePath","citationFindings[].sourceSnippet","citationFindings[].coverageStatus"]}'::jsonb, '{"artifactType":"CITATION_AUDIT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('citation-audit-contract-validator', 'Контракт цитирования', 'Проверяет уникальность claim, согласованность coverageStatus/issueType и минимальную confidence.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueClaims":true,"minConfidence":0.5,"supportedRequiresIssueNone":true}'::jsonb, '{"artifactType":"CITATION_AUDIT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('citation-audit-source-coverage-validator', 'Покрытие исходных цитат', 'Проверяет, что явные claim, sourcePath и sourceSnippet из источника перенесены в citationFindings.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["claim","sourcePath","sourceSnippet","evidence"],"requiredPayloadPath":"citationFindings"}'::jsonb, '{"artifactType":"CITATION_AUDIT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('citation-audit-citation-coverage-validator', 'Покрытие источниками цитирования', 'Проверяет field-level citations для documentTitle, citationFindings[].claim, sourcePath, sourceSnippet и coverageStatus.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","citationFindings[].claim","citationFindings[].sourcePath","citationFindings[].sourceSnippet","citationFindings[].coverageStatus"]}'::jsonb, '{"artifactType":"CITATION_AUDIT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('citation-audit-format-contract-validator', 'Markdown-контракт цитирования', 'Проверяет итоговый markdown: заголовок, раздел Проверки цитирования и таблицу проверок.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Проверки цитирования","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"CITATION_AUDIT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('citation-audit-required-fields-validator', 'Обязательные поля цитирования', 'Проверяет documentTitle, citationFindings, claim, sourcePath, sourceSnippet и coverageStatus.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","citationFindings","citationFindings[].claim","citationFindings[].sourcePath","citationFindings[].sourceSnippet","citationFindings[].coverageStatus"]}'::jsonb, '{"artifactType":"CITATION_AUDIT_PAGE"}'::jsonb, 'STABLE'),
        ('citation-audit-contract-validator', 'Контракт цитирования', 'Проверяет уникальность claim, согласованность coverageStatus/issueType и минимальную confidence.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniqueClaims":true,"minConfidence":0.5,"supportedRequiresIssueNone":true}'::jsonb, '{"artifactType":"CITATION_AUDIT_PAGE"}'::jsonb, 'STABLE'),
        ('citation-audit-source-coverage-validator', 'Покрытие исходных цитат', 'Проверяет, что явные claim, sourcePath и sourceSnippet из источника перенесены в citationFindings.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["claim","sourcePath","sourceSnippet","evidence"],"requiredPayloadPath":"citationFindings"}'::jsonb, '{"artifactType":"CITATION_AUDIT_PAGE"}'::jsonb, 'STABLE'),
        ('citation-audit-citation-coverage-validator', 'Покрытие источниками цитирования', 'Проверяет field-level citations для documentTitle, citationFindings[].claim, sourcePath, sourceSnippet и coverageStatus.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","citationFindings[].claim","citationFindings[].sourcePath","citationFindings[].sourceSnippet","citationFindings[].coverageStatus"]}'::jsonb, '{"artifactType":"CITATION_AUDIT_PAGE"}'::jsonb, 'STABLE'),
        ('citation-audit-format-contract-validator', 'Markdown-контракт цитирования', 'Проверяет итоговый markdown: заголовок, раздел Проверки цитирования и таблицу проверок.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Проверки цитирования","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"CITATION_AUDIT_PAGE"}'::jsonb, 'STABLE')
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
    'citation-audit-page',
    'Цитирование',
    'Самостоятельный artifact-agent шаблон: проверяет утверждения на связь с sourcePath/sourceSnippet, формирует markdown и валидирует покрытие без зависимости от окна "Декомпозиция".',
    'CITATION_AUDIT_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "API_CONTRACT", "DATA_CONTRACT", "DEPENDENCY", "CONFIGURATION", "WORKFLOW", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "verifySourceCitations": true,
        "requireSourcePath": true,
        "requireSourceSnippet": true,
        "primaryArtifact": "CITATION_AUDIT_PAGE"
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
WHERE contract.artifact_type = 'CITATION_AUDIT_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'CITATION_AUDIT_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Цитирование',
    description = 'Самостоятельный artifact-agent шаблон: проверяет утверждения на связь с sourcePath/sourceSnippet, формирует markdown и валидирует покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'CITATION_AUDIT_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "API_CONTRACT", "DATA_CONTRACT", "DEPENDENCY", "CONFIGURATION", "WORKFLOW", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "verifySourceCitations": true,
        "requireSourcePath": true,
        "requireSourceSnippet": true,
        "primaryArtifact": "CITATION_AUDIT_PAGE"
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
WHERE template.key = 'citation-audit-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '2.4.0', 0),
        ('source-citation-verifier', '1.0.0', 10),
        ('citation-audit-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('citation-audit-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'citation-audit-page'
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
        ('citation-audit-required-fields-validator', 10),
        ('citation-audit-contract-validator', 20),
        ('citation-audit-source-coverage-validator', 30),
        ('citation-audit-citation-coverage-validator', 40),
        ('citation-audit-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'citation-audit-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
