-- Moves the "Контекст генерации" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'GENERATION_CONTEXT_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "generationContextItems", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "generationContextItems": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "title", "contextText", "contextType", "sourcePath", "sourceSnippet"],
            "properties": {
              "id": { "type": "string" },
              "title": { "type": "string" },
              "contextText": { "type": "string" },
              "contextType": {
                "type": "string",
                "enum": ["REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "TEST_DATA", "RISK", "OPEN_QUESTION", "CONSTRAINT", "OTHER"]
              },
              "coverageGoals": { "type": "array" },
              "constraints": { "type": "array" },
              "traceabilityRefs": { "type": "array" },
              "promptNotes": { "type": "array" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "confidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "coverageGoals": { "type": "array" },
        "constraints": { "type": "array" },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Контекст генерации: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Requirements",
        "summary": "Compact generation context for payment draft tests.",
        "generationContextItems": [
          {
            "id": "CTX-001",
            "title": "Payment approval",
            "contextText": "If amount is greater than 5000, payment requires manager approval",
            "contextType": "BUSINESS_RULE",
            "coverageGoals": ["boundary and approval flow"],
            "constraints": ["amount threshold is 5000"],
            "traceabilityRefs": ["REQ-PAY-001"],
            "promptNotes": [],
            "sourcePath": "Payment Requirements",
            "sourceSnippet": "Generation context Payment approval: If amount is greater than 5000, payment requires manager approval; contextType BUSINESS_RULE; coverageGoals boundary and approval flow; constraints amount threshold is 5000; traceability REQ-PAY-001.",
            "confidence": 0.9,
            "sourceCitationIds": []
          }
        ],
        "coverageGoals": ["boundary and approval flow"],
        "constraints": ["amount threshold is 5000"],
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
            'draft-generation-context-builder',
            'Контекст генерации',
            'Готовит компактный контекст для генератора черновиков тестов, сохраняя трассируемость к источнику, цели покрытия и ограничения.',
            'FORMATION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["generationContextItems","contextText","contextType","coverageGoals","constraints","traceabilityRefs","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["generationContextItems","coverageGoals","constraints"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'generation-context-normalizer',
            'Нормализация контекста генерации',
            'Нормализует CTX-id, contextType, coverageGoals, constraints, traceabilityRefs, confidence и компактность контекста.',
            'FORMATION',
            '{"requires":["generationContextItems.contextText","generationContextItems.contextType"]}'::jsonb,
            '{"patchFields":["generationContextItems.id","generationContextItems.contextType","generationContextItems.coverageGoals","generationContextItems.constraints","generationContextItems.traceabilityRefs"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'generation-context-markdown-writer',
            'Markdown-страница контекста генерации',
            'Формирует markdown-страницу контекста генерации с таблицей contextText, contextType, coverageGoals, constraints, traceabilityRefs и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","generationContextItems"]}'::jsonb,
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
        ('draft-generation-context-builder', 'Контекст генерации', 'Готовит компактный контекст для генератора черновиков тестов, сохраняя трассируемость к источнику, цели покрытия и ограничения.', 'FORMATION', '{"sourceTypes":["PAGE","FILE"],"extracts":["generationContextItems","contextText","contextType","coverageGoals","constraints","traceabilityRefs","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["generationContextItems","coverageGoals","constraints"]}'::jsonb, 'STABLE'),
        ('generation-context-normalizer', 'Нормализация контекста генерации', 'Нормализует CTX-id, contextType, coverageGoals, constraints, traceabilityRefs, confidence и компактность контекста.', 'FORMATION', '{"requires":["generationContextItems.contextText","generationContextItems.contextType"]}'::jsonb, '{"patchFields":["generationContextItems.id","generationContextItems.contextType","generationContextItems.coverageGoals","generationContextItems.constraints","generationContextItems.traceabilityRefs"]}'::jsonb, 'STABLE'),
        ('generation-context-markdown-writer', 'Markdown-страница контекста генерации', 'Формирует markdown-страницу контекста генерации с таблицей contextText, contextType, coverageGoals, constraints, traceabilityRefs и источниками.', 'FORMATTING', '{"requires":["documentTitle","generationContextItems"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '3.0.0',
            $$Разбери исходную страницу как источник для standalone артефакта "Контекст генерации". Сохраняй заголовки, требования, правила, процессы, API, контракты данных, конфигурации, риски, открытые вопросы, sourcePath и sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для GENERATION_CONTEXT_PAGE.$$,
            $$[{"input":{"title":"Payment Requirements","content":"Generation context Payment approval: If amount is greater than 5000, payment requires manager approval; contextType BUSINESS_RULE; coverageGoals boundary and approval flow; constraints amount threshold is 5000; traceability REQ-PAY-001."},"output":{"sourceSignals":["Payment approval","boundary and approval flow","REQ-PAY-001"]}}]$$::jsonb,
            $$[{"name":"сохраняет сигналы контекста генерации","assertions":["contextText не теряется","coverageGoals не теряются","traceabilityRefs не теряются"]}]$$::jsonb,
            'Standalone document structure skill version for generation context artifacts.',
            'STABLE'
        ),
        (
            'draft-generation-context-builder',
            '1.0.0',
            $$Сожми исходные фрагменты в компактный контекст генерации черновиков тестов. Для каждого элемента верни id, title, contextText, contextType, coverageGoals, constraints, traceabilityRefs, promptNotes, sourcePath, sourceSnippet и confidence. Не добавляй требования или цели покрытия, которых нет в источнике; если источник содержит идентификатор требования или фрагмента, сохрани его в traceabilityRefs.$$,
            $$[{"input":{"content":"Generation context Payment approval: If amount is greater than 5000, payment requires manager approval; contextType BUSINESS_RULE; coverageGoals boundary and approval flow; constraints amount threshold is 5000; traceability REQ-PAY-001."},"output":{"generationContextItems":[{"title":"Payment approval","contextType":"BUSINESS_RULE","coverageGoals":["boundary and approval flow"],"traceabilityRefs":["REQ-PAY-001"]}]}}]$$::jsonb,
            $$[{"name":"строит компактный контекст","assertions":["contextText заполнен","contextType нормализован","sourcePath/sourceSnippet заполнены"]}]$$::jsonb,
            'Initial standalone generation context builder skill.',
            'STABLE'
        ),
        (
            'generation-context-normalizer',
            '1.0.0',
            $$Нормализуй generationContextItems: id должен идти как CTX-001, CTX-002; contextType выбирай из enum; contextText держи компактным; coverageGoals, constraints и traceabilityRefs должны быть списками; confidence держи в диапазоне 0..1. Если contextType неочевиден, ставь OTHER, но не теряй sourcePath/sourceSnippet.$$,
            $$[{"input":{"generationContextItems":[{"title":"Payment approval","contextText":"If amount is greater than 5000, payment requires manager approval","type":"rule"}]},"output":{"generationContextItems":[{"id":"CTX-001","contextType":"BUSINESS_RULE"}]}}]$$::jsonb,
            $$[{"name":"нормализует контекст генерации","assertions":["id заполнен","contextType из enum","confidence в диапазоне"]}]$$::jsonb,
            'Initial standalone generation context normalizer skill.',
            'STABLE'
        ),
        (
            'generation-context-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу контекста генерации. Используй заголовок "# Контекст генерации: {documentTitle}", раздел "## Сводка", раздел "## Контекст для генерации" с таблицей ID/Объект/Тип/Контекст/Цели покрытия/Ограничения/Трассировка/Источник, затем детали каждого CTX-элемента, "## Цели покрытия", "## Ограничения", "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payment Requirements","generationContextItems":[{"id":"CTX-001","title":"Payment approval","contextText":"If amount is greater than 5000, payment requires manager approval","contextType":"BUSINESS_RULE"}]},"output":"# Контекст генерации: Payment Requirements\n\n## Контекст для генерации\n\n| ID | Объект |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Контекст для генерации","каждый generationContextItems[] выведен","coverageGoals/constraints видны"]}]$$::jsonb,
            'Initial standalone generation context markdown writer skill.',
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
        ('generation-context-required-fields-validator', 'Обязательные поля контекста генерации', 'Проверяет documentTitle, generationContextItems, title, contextText, contextType, sourcePath и sourceSnippet.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","generationContextItems","generationContextItems[].title","generationContextItems[].contextText","generationContextItems[].contextType","generationContextItems[].sourcePath","generationContextItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"GENERATION_CONTEXT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('generation-context-contract-validator', 'Контракт контекста генерации', 'Проверяет уникальность контекста, enum contextType, компактность contextText и confidence 0..1.', 'CONSISTENCY', 'HIGH', TRUE, '{"contextTypes":["REQUIREMENT","BUSINESS_RULE","WORKFLOW","API_CONTRACT","DATA_CONTRACT","CONFIGURATION","TEST_DATA","RISK","OPEN_QUESTION","CONSTRAINT","OTHER"],"maxContextTextChars":1600,"confidenceRange":[0,1]}'::jsonb, '{"artifactType":"GENERATION_CONTEXT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('generation-context-source-coverage-validator', 'Покрытие исходного контекста генерации', 'Проверяет, что явные generation context/prompt context/coverage/traceability/constraint signals из источника перенесены в generationContextItems.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["generation context","prompt context","coverage goal","traceability","constraint","precondition"],"requiredPayloadPath":"generationContextItems"}'::jsonb, '{"artifactType":"GENERATION_CONTEXT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('generation-context-citation-coverage-validator', 'Покрытие источниками контекста генерации', 'Проверяет field-level citations для documentTitle, title, contextText, contextType, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","generationContextItems[].title","generationContextItems[].contextText","generationContextItems[].contextType","generationContextItems[].sourcePath","generationContextItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"GENERATION_CONTEXT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('generation-context-format-contract-validator', 'Markdown-контракт контекста генерации', 'Проверяет итоговый markdown: заголовок, раздел Контекст для генерации и таблицу generationContextItems.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Контекст для генерации","Цели покрытия","Ограничения","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"GENERATION_CONTEXT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('generation-context-required-fields-validator', 'Обязательные поля контекста генерации', 'Проверяет documentTitle, generationContextItems, title, contextText, contextType, sourcePath и sourceSnippet.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","generationContextItems","generationContextItems[].title","generationContextItems[].contextText","generationContextItems[].contextType","generationContextItems[].sourcePath","generationContextItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"GENERATION_CONTEXT_PAGE"}'::jsonb, 'STABLE'),
        ('generation-context-contract-validator', 'Контракт контекста генерации', 'Проверяет уникальность контекста, enum contextType, компактность contextText и confidence 0..1.', 'CONSISTENCY', 'HIGH', TRUE, '{"contextTypes":["REQUIREMENT","BUSINESS_RULE","WORKFLOW","API_CONTRACT","DATA_CONTRACT","CONFIGURATION","TEST_DATA","RISK","OPEN_QUESTION","CONSTRAINT","OTHER"],"maxContextTextChars":1600,"confidenceRange":[0,1]}'::jsonb, '{"artifactType":"GENERATION_CONTEXT_PAGE"}'::jsonb, 'STABLE'),
        ('generation-context-source-coverage-validator', 'Покрытие исходного контекста генерации', 'Проверяет, что явные generation context/prompt context/coverage/traceability/constraint signals из источника перенесены в generationContextItems.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["generation context","prompt context","coverage goal","traceability","constraint","precondition"],"requiredPayloadPath":"generationContextItems"}'::jsonb, '{"artifactType":"GENERATION_CONTEXT_PAGE"}'::jsonb, 'STABLE'),
        ('generation-context-citation-coverage-validator', 'Покрытие источниками контекста генерации', 'Проверяет field-level citations для documentTitle, title, contextText, contextType, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","generationContextItems[].title","generationContextItems[].contextText","generationContextItems[].contextType","generationContextItems[].sourcePath","generationContextItems[].sourceSnippet"]}'::jsonb, '{"artifactType":"GENERATION_CONTEXT_PAGE"}'::jsonb, 'STABLE'),
        ('generation-context-format-contract-validator', 'Markdown-контракт контекста генерации', 'Проверяет итоговый markdown: заголовок, раздел Контекст для генерации и таблицу generationContextItems.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Контекст для генерации","Цели покрытия","Ограничения","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"GENERATION_CONTEXT_PAGE"}'::jsonb, 'STABLE')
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
    'generation-context-page',
    'Контекст генерации',
    'Самостоятельный artifact-agent шаблон: готовит компактный контекст для генерации черновиков тестов, сохраняет трассируемость к источнику, цели покрытия и ограничения без зависимости от окна "Декомпозиция".',
    'GENERATION_CONTEXT_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "TEST_DATA", "RISK", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "buildGenerationContext": true,
        "preserveTraceability": true,
        "preserveCoverageGoals": true,
        "preserveConstraints": true,
        "primaryArtifact": "GENERATION_CONTEXT_PAGE"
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
WHERE contract.artifact_type = 'GENERATION_CONTEXT_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'GENERATION_CONTEXT_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Контекст генерации',
    description = 'Самостоятельный artifact-agent шаблон: готовит компактный контекст для генерации черновиков тестов, сохраняет трассируемость к источнику, цели покрытия и ограничения без зависимости от окна "Декомпозиция".',
    artifact_type = 'GENERATION_CONTEXT_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "TEST_DATA", "RISK", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "buildGenerationContext": true,
        "preserveTraceability": true,
        "preserveCoverageGoals": true,
        "preserveConstraints": true,
        "primaryArtifact": "GENERATION_CONTEXT_PAGE"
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
WHERE template.key = 'generation-context-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '3.0.0', 0),
        ('draft-generation-context-builder', '1.0.0', 10),
        ('generation-context-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('generation-context-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'generation-context-page'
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
        ('generation-context-required-fields-validator', 10),
        ('generation-context-contract-validator', 20),
        ('generation-context-source-coverage-validator', 30),
        ('generation-context-citation-coverage-validator', 40),
        ('generation-context-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'generation-context-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
