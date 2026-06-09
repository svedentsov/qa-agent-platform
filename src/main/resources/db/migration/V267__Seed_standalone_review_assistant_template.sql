-- Moves the "Помощник ревью" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'REVIEW_ASSISTANT_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "reviewSuggestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "reviewSuggestions": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "fragmentTitle", "suggestedAction", "severity", "sourcePath", "sourceSnippet"],
            "properties": {
              "id": { "type": "string" },
              "fragmentTitle": { "type": "string" },
              "fragmentType": {
                "type": "string",
                "enum": ["REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "TEST_DATA", "OPEN_QUESTION", "OTHER"]
              },
              "currentText": { "type": "string" },
              "suggestedAction": {
                "type": "string",
                "enum": ["ACCEPT", "REJECT", "NEEDS_CHANGES", "MERGE", "SPLIT", "ADD_CITATION", "REWORD"]
              },
              "rationale": { "type": "string" },
              "saferWording": { "type": "string" },
              "mergeCandidates": { "type": "array" },
              "splitHints": { "type": "array" },
              "missingCitations": { "type": "array" },
              "severity": {
                "type": "string",
                "enum": ["HIGH", "MEDIUM", "LOW"]
              },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "confidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "recommendations": { "type": "array" },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Помощник ревью: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Requirements",
        "summary": "Review suggestions for accepted and changed payment fragments.",
        "reviewSuggestions": [
          {
            "id": "RVA-001",
            "fragmentTitle": "Payment audit trail",
            "fragmentType": "REQUIREMENT",
            "currentText": "Audit trail must be visible for payment events.",
            "suggestedAction": "ADD_CITATION",
            "rationale": "Missing source citation for audit trail requirement.",
            "saferWording": "",
            "mergeCandidates": [],
            "splitHints": [],
            "missingCitations": ["Payment audit source"],
            "severity": "HIGH",
            "sourcePath": "Payment Requirements",
            "sourceSnippet": "Review assistant: fragment: Payment audit trail; suggestedAction: ADD_CITATION.",
            "confidence": 0.9,
            "sourceCitationIds": []
          }
        ],
        "recommendations": ["Review high severity suggestions before publishing."],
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
        ('human-review-assistant', 'Помощник ревью', 'Помогает ревьюеру принимать, отклонять или править фрагменты без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["reviewSuggestions","recommendations","openQuestions"]}'::jsonb, '{"patchFields":["reviewSuggestions","recommendations","openQuestions"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('review-assistant-normalizer', 'Нормализация подсказок ревью', 'Нормализует RVA-id, fragmentType, suggestedAction, severity, списки merge/split/citation и confidence 0..1.', 'FORMATION', '{"requires":["reviewSuggestions.fragmentTitle","reviewSuggestions.suggestedAction"]}'::jsonb, '{"patchFields":["reviewSuggestions.id","reviewSuggestions.fragmentType","reviewSuggestions.suggestedAction","reviewSuggestions.severity","reviewSuggestions.confidence"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('review-action-policy-checker', 'Проверка политики действий ревью', 'Проверяет, что действия ревью не меняют смысл фрагментов без основания и что merge/split/missingCitations опираются на источник.', 'DOMAIN_RULE', '{"requires":["reviewSuggestions.suggestedAction","reviewSuggestions.rationale"]}'::jsonb, '{"patchFields":["reviewSuggestions.rationale","reviewSuggestions.saferWording","recommendations"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('review-assistant-markdown-writer', 'Markdown-страница помощника ревью', 'Формирует markdown-страницу помощника ревью с таблицей подсказок, рекомендациями, открытыми вопросами и источниками.', 'FORMATTING', '{"requires":["documentTitle","reviewSuggestions"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('human-review-assistant', 'Помощник ревью', 'Помогает ревьюеру принимать, отклонять или править фрагменты без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["reviewSuggestions","recommendations","openQuestions"]}'::jsonb, '{"patchFields":["reviewSuggestions","recommendations","openQuestions"]}'::jsonb, 'STABLE'),
        ('review-assistant-normalizer', 'Нормализация подсказок ревью', 'Нормализует RVA-id, fragmentType, suggestedAction, severity, списки merge/split/citation и confidence 0..1.', 'FORMATION', '{"requires":["reviewSuggestions.fragmentTitle","reviewSuggestions.suggestedAction"]}'::jsonb, '{"patchFields":["reviewSuggestions.id","reviewSuggestions.fragmentType","reviewSuggestions.suggestedAction","reviewSuggestions.severity","reviewSuggestions.confidence"]}'::jsonb, 'STABLE'),
        ('review-action-policy-checker', 'Проверка политики действий ревью', 'Проверяет, что действия ревью не меняют смысл фрагментов без основания и что merge/split/missingCitations опираются на источник.', 'DOMAIN_RULE', '{"requires":["reviewSuggestions.suggestedAction","reviewSuggestions.rationale"]}'::jsonb, '{"patchFields":["reviewSuggestions.rationale","reviewSuggestions.saferWording","recommendations"]}'::jsonb, 'STABLE'),
        ('review-assistant-markdown-writer', 'Markdown-страница помощника ревью', 'Формирует markdown-страницу помощника ревью с таблицей подсказок, рекомендациями, открытыми вопросами и источниками.', 'FORMATTING', '{"requires":["documentTitle","reviewSuggestions"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '3.5.0',
            $$Разбери исходную страницу как источник для standalone артефакта "Помощник ревью". Сохраняй заголовки, фрагменты, текущие формулировки, suggestedAction, rationale, saferWording, mergeCandidates, splitHints, missingCitations и sourcePath/sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для REVIEW_ASSISTANT_PAGE.$$,
            $$[{"input":{"title":"Payment Requirements","content":"Review assistant: fragment: Payment audit trail; suggestedAction: ADD_CITATION."},"output":{"sourceSignals":["Payment audit trail","ADD_CITATION"]}}]$$::jsonb,
            $$[{"name":"сохраняет сигналы помощника ревью","assertions":["fragmentTitle не теряется","suggestedAction не теряется","missingCitations не теряются"]}]$$::jsonb,
            'Standalone document structure skill version for review assistant artifacts.',
            'STABLE'
        ),
        (
            'human-review-assistant',
            '1.0.0',
            $$Предлагай действия ревью, кандидатов на объединение или разделение, недостающие цитаты и более безопасные формулировки для принятых фрагментов. Верни REVIEW_ASSISTANT_PAGE: reviewSuggestions[], recommendations[] и openQuestions[]. Не предлагай действие, если источник не дает явного основания.$$,
            $$[{"input":{"content":"Review assistant: fragment: Payment audit trail; suggestedAction: ADD_CITATION; missingCitation: Payment audit source."},"output":{"reviewSuggestions":[{"fragmentTitle":"Payment audit trail","suggestedAction":"ADD_CITATION","missingCitations":["Payment audit source"]}]}}]$$::jsonb,
            $$[{"name":"строит подсказки ревью","assertions":["reviewSuggestions[] заполнены","suggestedAction нормализован","missingCitations сохранены"]}]$$::jsonb,
            'Initial standalone human review assistant skill.',
            'STABLE'
        ),
        (
            'review-assistant-normalizer',
            '1.0.0',
            $$Нормализуй reviewSuggestions: id должен идти как RVA-001, RVA-002; fragmentType выбирай из REQUIREMENT, BUSINESS_RULE, WORKFLOW, API_CONTRACT, DATA_CONTRACT, CONFIGURATION, TEST_DATA, OPEN_QUESTION, OTHER; suggestedAction выбирай из ACCEPT, REJECT, NEEDS_CHANGES, MERGE, SPLIT, ADD_CITATION, REWORD; severity выбирай из HIGH, MEDIUM, LOW; confidence держи в диапазоне 0..1.$$,
            $$[{"input":{"reviewSuggestions":[{"fragmentTitle":"Payment audit trail","suggestedAction":"add citation","severity":"high"}]},"output":{"reviewSuggestions":[{"id":"RVA-001","suggestedAction":"ADD_CITATION","severity":"HIGH"}]}}]$$::jsonb,
            $$[{"name":"нормализует reviewSuggestions","assertions":["id заполнен","suggestedAction из enum","severity из enum"]}]$$::jsonb,
            'Initial standalone review assistant normalizer skill.',
            'STABLE'
        ),
        (
            'review-action-policy-checker',
            '1.0.0',
            $$Проверь каждую reviewSuggestions[]: ACCEPT/REJECT/NEEDS_CHANGES/MERGE/SPLIT/ADD_CITATION/REWORD должны иметь rationale, безопасная формулировка не должна менять смысл, mergeCandidates/splitHints/missingCitations должны быть явно подтверждены источником. Для HIGH добавь короткую recommendation.$$,
            $$[{"input":{"reviewSuggestions":[{"fragmentTitle":"Legacy retry rule","suggestedAction":"REWORD","saferWording":"Retry policy depends on processor configuration."}]},"output":{"reviewSuggestions":[{"rationale":"Safer wording avoids unsupported legacy processor promise."}]}}]$$::jsonb,
            $$[{"name":"проверяет действия ревью","assertions":["rationale заполнен","saferWording безопасна","HIGH имеет рекомендацию"]}]$$::jsonb,
            'Initial standalone review action policy checker skill.',
            'STABLE'
        ),
        (
            'review-assistant-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу помощника ревью. Используй заголовок "# Помощник ревью: {documentTitle}", разделы "## Сводка", "## Подсказки ревью", "## Рекомендации", "## Открытые вопросы" и "## Источники". Таблица подсказок должна содержать ID, Фрагмент, Тип, Действие, Обоснование, Безопасную формулировку, Merge/Split/Цитаты, Приоритет и Источник.$$,
            $$[{"input":{"documentTitle":"Payment Requirements","reviewSuggestions":[{"id":"RVA-001","fragmentTitle":"Payment audit trail","suggestedAction":"ADD_CITATION","severity":"HIGH"}]},"output":"# Помощник ревью: Payment Requirements\n\n## Подсказки ревью\n\n| ID | Фрагмент | Тип | Действие |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть таблица подсказок ревью","каждая reviewSuggestions[] выведена","есть источники"]}]$$::jsonb,
            'Initial standalone review assistant markdown writer skill.',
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
        ('review-assistant-required-fields-validator', 'Обязательные поля помощника ревью', 'Проверяет documentTitle, reviewSuggestions, fragmentTitle, suggestedAction, sourcePath и sourceSnippet.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","reviewSuggestions","reviewSuggestions[].fragmentTitle","reviewSuggestions[].suggestedAction","reviewSuggestions[].sourcePath","reviewSuggestions[].sourceSnippet"]}'::jsonb, '{"artifactType":"REVIEW_ASSISTANT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('review-assistant-contract-validator', 'Контракт помощника ревью', 'Проверяет уникальность reviewSuggestions, enum fragmentType/suggestedAction/severity и confidence 0..1.', 'CONSISTENCY', 'HIGH', TRUE, '{"actions":["ACCEPT","REJECT","NEEDS_CHANGES","MERGE","SPLIT","ADD_CITATION","REWORD"],"fragmentTypes":["REQUIREMENT","BUSINESS_RULE","WORKFLOW","API_CONTRACT","DATA_CONTRACT","CONFIGURATION","TEST_DATA","OPEN_QUESTION","OTHER"],"severities":["HIGH","MEDIUM","LOW"],"confidenceRange":[0,1]}'::jsonb, '{"artifactType":"REVIEW_ASSISTANT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('review-assistant-source-coverage-validator', 'Покрытие исходных подсказок ревью', 'Проверяет, что явные review assistant signals из источника перенесены в reviewSuggestions.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["review assistant","suggested action","merge candidate","split hint","missing citation","safer wording"],"requiredPayloadPath":"reviewSuggestions"}'::jsonb, '{"artifactType":"REVIEW_ASSISTANT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('review-assistant-citation-coverage-validator', 'Покрытие источниками помощника ревью', 'Проверяет field-level citations для documentTitle, fragmentTitle, suggestedAction, rationale, saferWording, missingCitations, severity, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","reviewSuggestions[].fragmentTitle","reviewSuggestions[].suggestedAction","reviewSuggestions[].rationale","reviewSuggestions[].saferWording","reviewSuggestions[].missingCitations","reviewSuggestions[].severity","reviewSuggestions[].sourcePath","reviewSuggestions[].sourceSnippet"]}'::jsonb, '{"artifactType":"REVIEW_ASSISTANT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('review-assistant-format-contract-validator', 'Markdown-контракт помощника ревью', 'Проверяет итоговый markdown: заголовок, таблицу подсказок ревью, рекомендации, открытые вопросы и источники.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Подсказки ревью","Рекомендации","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"REVIEW_ASSISTANT_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('review-assistant-required-fields-validator', 'Обязательные поля помощника ревью', 'Проверяет documentTitle, reviewSuggestions, fragmentTitle, suggestedAction, sourcePath и sourceSnippet.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","reviewSuggestions","reviewSuggestions[].fragmentTitle","reviewSuggestions[].suggestedAction","reviewSuggestions[].sourcePath","reviewSuggestions[].sourceSnippet"]}'::jsonb, '{"artifactType":"REVIEW_ASSISTANT_PAGE"}'::jsonb, 'STABLE'),
        ('review-assistant-contract-validator', 'Контракт помощника ревью', 'Проверяет уникальность reviewSuggestions, enum fragmentType/suggestedAction/severity и confidence 0..1.', 'CONSISTENCY', 'HIGH', TRUE, '{"actions":["ACCEPT","REJECT","NEEDS_CHANGES","MERGE","SPLIT","ADD_CITATION","REWORD"],"fragmentTypes":["REQUIREMENT","BUSINESS_RULE","WORKFLOW","API_CONTRACT","DATA_CONTRACT","CONFIGURATION","TEST_DATA","OPEN_QUESTION","OTHER"],"severities":["HIGH","MEDIUM","LOW"],"confidenceRange":[0,1]}'::jsonb, '{"artifactType":"REVIEW_ASSISTANT_PAGE"}'::jsonb, 'STABLE'),
        ('review-assistant-source-coverage-validator', 'Покрытие исходных подсказок ревью', 'Проверяет, что явные review assistant signals из источника перенесены в reviewSuggestions.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["review assistant","suggested action","merge candidate","split hint","missing citation","safer wording"],"requiredPayloadPath":"reviewSuggestions"}'::jsonb, '{"artifactType":"REVIEW_ASSISTANT_PAGE"}'::jsonb, 'STABLE'),
        ('review-assistant-citation-coverage-validator', 'Покрытие источниками помощника ревью', 'Проверяет field-level citations для documentTitle, fragmentTitle, suggestedAction, rationale, saferWording, missingCitations, severity, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","reviewSuggestions[].fragmentTitle","reviewSuggestions[].suggestedAction","reviewSuggestions[].rationale","reviewSuggestions[].saferWording","reviewSuggestions[].missingCitations","reviewSuggestions[].severity","reviewSuggestions[].sourcePath","reviewSuggestions[].sourceSnippet"]}'::jsonb, '{"artifactType":"REVIEW_ASSISTANT_PAGE"}'::jsonb, 'STABLE'),
        ('review-assistant-format-contract-validator', 'Markdown-контракт помощника ревью', 'Проверяет итоговый markdown: заголовок, таблицу подсказок ревью, рекомендации, открытые вопросы и источники.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Подсказки ревью","Рекомендации","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"REVIEW_ASSISTANT_PAGE"}'::jsonb, 'STABLE')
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
    'review-assistant-page',
    'Помощник ревью',
    'Самостоятельный artifact-agent шаблон: помогает ревьюеру принимать, отклонять или править фрагменты без зависимости от окна "Декомпозиция".',
    'REVIEW_ASSISTANT_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "TEST_DATA", "RISK", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectReviewSuggestions": true,
        "preserveReviewActions": true,
        "preserveMergeSplitCandidates": true,
        "preserveCitationGaps": true,
        "primaryArtifact": "REVIEW_ASSISTANT_PAGE"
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
WHERE contract.artifact_type = 'REVIEW_ASSISTANT_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'REVIEW_ASSISTANT_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Помощник ревью',
    description = 'Самостоятельный artifact-agent шаблон: помогает ревьюеру принимать, отклонять или править фрагменты без зависимости от окна "Декомпозиция".',
    artifact_type = 'REVIEW_ASSISTANT_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "TEST_DATA", "RISK", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "detectReviewSuggestions": true,
        "preserveReviewActions": true,
        "preserveMergeSplitCandidates": true,
        "preserveCitationGaps": true,
        "primaryArtifact": "REVIEW_ASSISTANT_PAGE"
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
WHERE template.key = 'review-assistant-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '3.5.0', 0),
        ('human-review-assistant', '1.0.0', 10),
        ('review-assistant-normalizer', '1.0.0', 20),
        ('review-action-policy-checker', '1.0.0', 30),
        ('source-citation-builder', '1.0.0', 40),
        ('review-assistant-markdown-writer', '1.0.0', 50)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'review-assistant-page'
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
        ('review-assistant-required-fields-validator', 10),
        ('review-assistant-contract-validator', 20),
        ('review-assistant-source-coverage-validator', 30),
        ('review-assistant-citation-coverage-validator', 40),
        ('review-assistant-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'review-assistant-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
