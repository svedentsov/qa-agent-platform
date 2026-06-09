-- Moves the "Пересечения" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'OVERLAPS_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "overlapFindings", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "overlapFindings": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "leftTitle", "rightTitle", "overlapType", "overlapScore", "recommendation"],
            "properties": {
              "id": { "type": "string" },
              "leftFragmentId": { "type": "string" },
              "leftTitle": { "type": "string" },
              "rightFragmentId": { "type": "string" },
              "rightTitle": { "type": "string" },
              "overlapType": { "type": "string" },
              "overlapScore": { "type": "number", "minimum": 0, "maximum": 1 },
              "sharedTerms": { "type": "array" },
              "sharedScope": { "type": "string" },
              "boundaryIssue": { "type": "string" },
              "recommendation": { "type": "string" },
              "rationale": { "type": "string" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Пересечения: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Requirements",
        "summary": "Payment authorization and fraud check fragments overlap on validation boundary.",
        "overlapFindings": [
          {
            "id": "OVR-001",
            "leftFragmentId": "REQ-001",
            "leftTitle": "Payment authorization",
            "rightFragmentId": "REQ-002",
            "rightTitle": "Fraud check",
            "overlapType": "BOUNDARY",
            "overlapScore": 0.71,
            "sharedTerms": ["authorization", "fraud check"],
            "sharedScope": "Both fragments define pre-authorization risk validation.",
            "boundaryIssue": "Fraud validation boundary is described in both fragments.",
            "recommendation": "ADJUST_BOUNDARY",
            "rationale": "Keep fragments separate but clarify where risk validation belongs.",
            "sourcePath": "Payments/Risk",
            "sourceSnippet": "Overlap Payment authorization <-> Fraud check: shared validation boundary; overlap 0.71; recommendation ADJUST_BOUNDARY.",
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
            'fragment-overlap-resolver',
            'Пересечения',
            'Находит пересечения между фрагментами, общие зоны ответственности, конфликты границ и рекомендации merge/adjust/split/link.',
            'EXTRACTION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["OVERLAP_FINDING","leftFragment","rightFragment","overlapType","overlapScore","recommendation","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["overlapFindings","openQuestions"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'overlap-normalizer',
            'Нормализация пересечений',
            'Нормализует OVR-id, overlapType, overlapScore, recommendation и пару left/right фрагментов.',
            'FORMATION',
            '{"requires":["overlapFindings.leftTitle","overlapFindings.rightTitle","overlapFindings.recommendation"]}'::jsonb,
            '{"patchFields":["overlapFindings.id","overlapFindings.overlapType","overlapFindings.overlapScore","overlapFindings.recommendation"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'overlap-markdown-writer',
            'Markdown-страница пересечений',
            'Формирует markdown-страницу карты пересечений с таблицей left/right/type/score/recommendation/sharedScope/sourcePath.',
            'FORMATTING',
            '{"requires":["documentTitle","overlapFindings"]}'::jsonb,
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
        ('fragment-overlap-resolver', 'Пересечения', 'Находит пересечения между фрагментами, общие зоны ответственности, конфликты границ и рекомендации merge/adjust/split/link.', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["OVERLAP_FINDING","leftFragment","rightFragment","overlapType","overlapScore","recommendation","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["overlapFindings","openQuestions"]}'::jsonb, 'STABLE'),
        ('overlap-normalizer', 'Нормализация пересечений', 'Нормализует OVR-id, overlapType, overlapScore, recommendation и пару left/right фрагментов.', 'FORMATION', '{"requires":["overlapFindings.leftTitle","overlapFindings.rightTitle","overlapFindings.recommendation"]}'::jsonb, '{"patchFields":["overlapFindings.id","overlapFindings.overlapType","overlapFindings.overlapScore","overlapFindings.recommendation"]}'::jsonb, 'STABLE'),
        ('overlap-markdown-writer', 'Markdown-страница пересечений', 'Формирует markdown-страницу карты пересечений с таблицей left/right/type/score/recommendation/sharedScope/sourcePath.', 'FORMATTING', '{"requires":["documentTitle","overlapFindings"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '2.6.0',
            $$Разбери исходную страницу как структурный источник для артефакта "Пересечения". Сохраняй заголовки, строки с overlap, intersection, shared scope, shared terms, boundary conflict, merge candidate, split boundary, adjust boundary, sourcePath и sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для извлечения OVERLAPS_PAGE.$$,
            $$[{"input":{"title":"Payment Requirements","content":"Overlap Payment authorization <-> Fraud check: shared validation boundary; overlap 0.71; recommendation ADJUST_BOUNDARY."},"output":{"sourceSignals":["Payment authorization","Fraud check","validation boundary","0.71","ADJUST_BOUNDARY"]}}]$$::jsonb,
            $$[{"name":"сохраняет признаки пересечений","assertions":["leftTitle не теряется","rightTitle не теряется","overlap score не теряется"]}]$$::jsonb,
            'Standalone document structure skill version for overlaps artifact generation.',
            'STABLE'
        ),
        (
            'fragment-overlap-resolver',
            '1.0.0',
            $$Находи пересечения фрагментов и рекомендуй объединение или корректировку границ. Для каждой пары верни id, leftFragmentId, leftTitle, rightFragmentId, rightTitle, overlapType, overlapScore, sharedTerms, sharedScope, boundaryIssue, recommendation, rationale, sourcePath и sourceSnippet. Не превращай пересечение в дубль автоматически: если фрагменты самостоятельны, используй LINK_RELATED или ADJUST_BOUNDARY.$$,
            $$[{"input":{"content":"Overlap Payment authorization <-> Fraud check: shared validation boundary; overlap 0.71; recommendation ADJUST_BOUNDARY."},"output":{"overlapFindings":[{"leftTitle":"Payment authorization","rightTitle":"Fraud check","overlapType":"BOUNDARY","overlapScore":0.71,"recommendation":"ADJUST_BOUNDARY"}]}}]$$::jsonb,
            $$[{"name":"находит пару пересечения","assertions":["leftTitle заполнен","rightTitle заполнен","recommendation заполнена"]}]$$::jsonb,
            'Initial standalone fragment overlap resolver skill.',
            'STABLE'
        ),
        (
            'overlap-normalizer',
            '1.0.0',
            $$Нормализуй overlapFindings: id должен идти как OVR-001, OVR-002; overlapType используй из SCOPE, TERMS, BOUNDARY, DUPLICATE_RISK, CONTRADICTION; recommendation используй из MERGE, ADJUST_BOUNDARY, SPLIT, LINK_RELATED, REVIEW; overlapScore держи в диапазоне 0..1. MERGE допустим только для сильных пересечений.$$,
            $$[{"input":{"overlapFindings":[{"leftTitle":"Payment authorization","rightTitle":"Fraud check","type":"boundary","score":0.71,"action":"adjust boundary"}]},"output":{"overlapFindings":[{"id":"OVR-001","overlapType":"BOUNDARY","overlapScore":0.71,"recommendation":"ADJUST_BOUNDARY"}]}}]$$::jsonb,
            $$[{"name":"нормализует рекомендацию пересечения","assertions":["id заполнен","overlapType нормализован","recommendation нормализована"]}]$$::jsonb,
            'Initial standalone overlap normalizer skill.',
            'STABLE'
        ),
        (
            'overlap-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу пересечений. Используй заголовок "# Пересечения: {documentTitle}", раздел "## Сводка", раздел "## Карта пересечений" с таблицей ID/Левый фрагмент/Правый фрагмент/Тип/Score/Рекомендация/Общая область/Источник, затем детали каждой пары, "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payment Requirements","overlapFindings":[{"id":"OVR-001","leftTitle":"Payment authorization","rightTitle":"Fraud check","overlapType":"BOUNDARY","overlapScore":0.71,"recommendation":"ADJUST_BOUNDARY"}]},"output":"# Пересечения: Payment Requirements\n\n## Карта пересечений\n\n| ID | Левый фрагмент | Правый фрагмент |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Карта пересечений","каждая пара выведена","recommendation видна в таблице"]}]$$::jsonb,
            'Initial standalone overlaps markdown writer skill.',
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
        ('overlap-required-fields-validator', 'Обязательные поля пересечений', 'Проверяет documentTitle, overlapFindings, leftTitle, rightTitle, overlapType и recommendation.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","overlapFindings","overlapFindings[].leftTitle","overlapFindings[].rightTitle","overlapFindings[].overlapType","overlapFindings[].recommendation"]}'::jsonb, '{"artifactType":"OVERLAPS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('overlap-contract-validator', 'Контракт пересечений', 'Проверяет уникальность пар, отсутствие self-overlap, диапазон overlapScore и согласованность MERGE с высоким score.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniquePairs":true,"noSelfOverlap":true,"scoreRange":[0,1],"mergeMinScore":0.60}'::jsonb, '{"artifactType":"OVERLAPS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('overlap-source-coverage-validator', 'Покрытие исходных пересечений', 'Проверяет, что явные overlap/intersection/boundary signals источника перенесены в overlapFindings.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["overlap","intersection","boundary","recommendation"],"requiredPayloadPath":"overlapFindings"}'::jsonb, '{"artifactType":"OVERLAPS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('overlap-citation-coverage-validator', 'Покрытие источниками пересечений', 'Проверяет field-level citations для documentTitle, leftTitle, rightTitle, overlapType, overlapScore, recommendation, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","overlapFindings[].leftTitle","overlapFindings[].rightTitle","overlapFindings[].overlapType","overlapFindings[].overlapScore","overlapFindings[].recommendation","overlapFindings[].sourcePath","overlapFindings[].sourceSnippet"]}'::jsonb, '{"artifactType":"OVERLAPS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('overlap-format-contract-validator', 'Markdown-контракт пересечений', 'Проверяет итоговый markdown: заголовок, раздел Карта пересечений и таблицу рекомендаций.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Карта пересечений","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"OVERLAPS_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('overlap-required-fields-validator', 'Обязательные поля пересечений', 'Проверяет documentTitle, overlapFindings, leftTitle, rightTitle, overlapType и recommendation.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","overlapFindings","overlapFindings[].leftTitle","overlapFindings[].rightTitle","overlapFindings[].overlapType","overlapFindings[].recommendation"]}'::jsonb, '{"artifactType":"OVERLAPS_PAGE"}'::jsonb, 'STABLE'),
        ('overlap-contract-validator', 'Контракт пересечений', 'Проверяет уникальность пар, отсутствие self-overlap, диапазон overlapScore и согласованность MERGE с высоким score.', 'CONSISTENCY', 'HIGH', TRUE, '{"uniquePairs":true,"noSelfOverlap":true,"scoreRange":[0,1],"mergeMinScore":0.60}'::jsonb, '{"artifactType":"OVERLAPS_PAGE"}'::jsonb, 'STABLE'),
        ('overlap-source-coverage-validator', 'Покрытие исходных пересечений', 'Проверяет, что явные overlap/intersection/boundary signals источника перенесены в overlapFindings.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["overlap","intersection","boundary","recommendation"],"requiredPayloadPath":"overlapFindings"}'::jsonb, '{"artifactType":"OVERLAPS_PAGE"}'::jsonb, 'STABLE'),
        ('overlap-citation-coverage-validator', 'Покрытие источниками пересечений', 'Проверяет field-level citations для documentTitle, leftTitle, rightTitle, overlapType, overlapScore, recommendation, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","overlapFindings[].leftTitle","overlapFindings[].rightTitle","overlapFindings[].overlapType","overlapFindings[].overlapScore","overlapFindings[].recommendation","overlapFindings[].sourcePath","overlapFindings[].sourceSnippet"]}'::jsonb, '{"artifactType":"OVERLAPS_PAGE"}'::jsonb, 'STABLE'),
        ('overlap-format-contract-validator', 'Markdown-контракт пересечений', 'Проверяет итоговый markdown: заголовок, раздел Карта пересечений и таблицу рекомендаций.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Карта пересечений","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"OVERLAPS_PAGE"}'::jsonb, 'STABLE')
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
    'overlaps-page',
    'Пересечения',
    'Самостоятельный artifact-agent шаблон: находит пересечения фрагментов, общие зоны ответственности и конфликты границ, затем рекомендует merge/adjust/split/link без зависимости от окна "Декомпозиция".',
    'OVERLAPS_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "DEPENDENCY", "CONFIGURATION", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectFragmentOverlaps": true,
        "preserveRepeatedMentions": true,
        "maxUnresolvedOverlapRate": 0.10,
        "primaryArtifact": "OVERLAPS_PAGE"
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
WHERE contract.artifact_type = 'OVERLAPS_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'OVERLAPS_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Пересечения',
    description = 'Самостоятельный artifact-agent шаблон: находит пересечения фрагментов, общие зоны ответственности и конфликты границ, затем рекомендует merge/adjust/split/link без зависимости от окна "Декомпозиция".',
    artifact_type = 'OVERLAPS_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "DEPENDENCY", "CONFIGURATION", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectFragmentOverlaps": true,
        "preserveRepeatedMentions": true,
        "maxUnresolvedOverlapRate": 0.10,
        "primaryArtifact": "OVERLAPS_PAGE"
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
WHERE template.key = 'overlaps-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '2.6.0', 0),
        ('fragment-overlap-resolver', '1.0.0', 10),
        ('overlap-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('overlap-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'overlaps-page'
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
        ('overlap-required-fields-validator', 10),
        ('overlap-contract-validator', 20),
        ('overlap-source-coverage-validator', 30),
        ('overlap-citation-coverage-validator', 40),
        ('overlap-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'overlaps-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
