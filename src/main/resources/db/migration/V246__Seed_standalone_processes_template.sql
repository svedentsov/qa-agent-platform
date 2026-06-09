-- Moves the "Процессы" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'PROCESSES_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "processes", "openQuestions", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "processes": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "title", "steps"],
            "properties": {
              "id": { "type": "string" },
              "title": { "type": "string" },
              "actor": { "type": "string" },
              "trigger": { "type": "string" },
              "goal": { "type": "string" },
              "steps": {
                "type": "array",
                "items": {
                  "type": "object",
                  "required": ["order", "action"],
                  "properties": {
                    "order": { "type": "integer", "minimum": 1 },
                    "actor": { "type": "string" },
                    "action": { "type": "string" },
                    "expectedResult": { "type": "string" },
                    "stateTransition": { "type": "string" },
                    "sourcePath": { "type": "string" },
                    "sourceSnippet": { "type": "string" },
                    "sourceCitationIds": { "type": "array" }
                  }
                }
              },
              "alternativeFlows": { "type": "array" },
              "rollbackRules": { "type": "array" },
              "expectedResult": { "type": "string" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "processConfidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Процессы: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Checkout Flow",
        "summary": "Пользовательский путь оформления заказа.",
        "processes": [
          {
            "id": "PROC-001",
            "title": "Оформление заказа",
            "actor": "Пользователь",
            "trigger": "Пользователь готов оформить корзину",
            "goal": "Создать и оплатить заказ",
            "steps": [
              {
                "order": 1,
                "actor": "Пользователь",
                "action": "Пользователь выбирает товар и добавляет его в корзину.",
                "expectedResult": "Товар находится в корзине.",
                "stateTransition": "",
                "sourcePath": "Checkout Flow",
                "sourceSnippet": "1. Пользователь выбирает товар и добавляет его в корзину.",
                "sourceCitationIds": []
              }
            ],
            "alternativeFlows": [],
            "rollbackRules": [],
            "expectedResult": "Заказ создан и оплачен.",
            "sourcePath": "Checkout Flow",
            "sourceSnippet": "1. Пользователь выбирает товар и добавляет его в корзину.",
            "processConfidence": 0.86,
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
            'workflow-extraction-specialist',
            'Процессы',
            'Извлекает пользовательские пути, шаги процессов, переходы состояний, откаты и альтернативные потоки без запуска окна "Декомпозиция".',
            'EXTRACTION',
            '{"sourceTypes":["PAGE","FILE"],"extracts":["WORKFLOW","steps","stateTransitions","rollbackRules","alternativeFlows","sourcePath","sourceSnippet"]}'::jsonb,
            '{"patchFields":["processes","openQuestions"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'process-step-normalizer',
            'Нормализация шагов процессов',
            'Нормализует id процессов, порядок steps, акторов, переходы состояния и confidence.',
            'FORMATION',
            '{"requires":["processes.title","processes.steps.action"]}'::jsonb,
            '{"patchFields":["processes.id","processes.steps.order","processes.steps.actor","processes.processConfidence"]}'::jsonb,
            'STABLE',
            'GLOBAL'
        ),
        (
            'process-markdown-writer',
            'Markdown-страница процессов',
            'Формирует итоговую markdown-страницу процессов с таблицами шагов, альтернативными потоками, откатами и источниками.',
            'FORMATTING',
            '{"requires":["documentTitle","processes"]}'::jsonb,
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
        ('workflow-extraction-specialist', 'Процессы', 'Извлекает пользовательские пути, шаги процессов, переходы состояний, откаты и альтернативные потоки без запуска окна "Декомпозиция".', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["WORKFLOW","steps","stateTransitions","rollbackRules","alternativeFlows","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["processes","openQuestions"]}'::jsonb, 'STABLE'),
        ('process-step-normalizer', 'Нормализация шагов процессов', 'Нормализует id процессов, порядок steps, акторов, переходы состояния и confidence.', 'FORMATION', '{"requires":["processes.title","processes.steps.action"]}'::jsonb, '{"patchFields":["processes.id","processes.steps.order","processes.steps.actor","processes.processConfidence"]}'::jsonb, 'STABLE'),
        ('process-markdown-writer', 'Markdown-страница процессов', 'Формирует итоговую markdown-страницу процессов с таблицами шагов, альтернативными потоками, откатами и источниками.', 'FORMATTING', '{"requires":["documentTitle","processes"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '1.4.0',
            $$Разбери исходную страницу как структурный источник для артефакта "Процессы". Сохраняй заголовки, порядок сценариев, нумерованные списки, sourcePath и короткий sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для извлечения WORKFLOW.$$,
            $$[{"input":{"title":"Checkout Flow","content":"# Checkout Flow\n1. Пользователь добавляет товар.\n2. Система считает итог."},"output":{"sourceSignals":["Checkout Flow","1. Пользователь добавляет товар.","2. Система считает итог."]}}]$$::jsonb,
            $$[{"name":"сохраняет порядок шагов","assertions":["sourceSnippet содержит исходную строку шага","нумерация не теряется","заголовок сценария сохраняется"]}]$$::jsonb,
            'Standalone document structure skill version for processes artifact generation.',
            'STABLE'
        ),
        (
            'workflow-extraction-specialist',
            '1.0.0',
            $$Извлекай пользовательские пути, шаги процессов, переходы состояний, откаты и альтернативные потоки как элементы processes. Для каждого процесса верни title, actor, trigger, goal, steps, alternativeFlows, rollbackRules, expectedResult, sourcePath, sourceSnippet и processConfidence. Не придумывай шаги без источника; спорные места выноси в openQuestions.$$,
            $$[{"input":{"content":"1. Пользователь выбирает товар.\n2. Система рассчитывает итог."},"output":{"processes":[{"title":"Оформление заказа","steps":[{"order":1,"action":"Пользователь выбирает товар."},{"order":2,"action":"Система рассчитывает итог."}]}]}}]$$::jsonb,
            $$[{"name":"извлекает workflow-шаги","assertions":["steps идут в порядке источника","каждый action подтвержден sourceSnippet","альтернативные потоки не смешаны с основным"]}]$$::jsonb,
            'Initial standalone workflow extraction specialist skill.',
            'STABLE'
        ),
        (
            'process-step-normalizer',
            '1.0.0',
            $$Нормализуй processes: id должен идти как PROC-001, PROC-002; steps[].order должен быть монотонным внутри процесса; actor заполняй только если он явно следует из шага; stateTransition заполняй только при явном переходе состояния. processConfidence держи в диапазоне 0..1.$$,
            $$[{"input":{"processes":[{"title":"Checkout","steps":[{"action":"Пользователь оплачивает заказ."}]}]},"output":{"processes":[{"id":"PROC-001","steps":[{"order":1,"actor":"Пользователь"}],"processConfidence":0.75}]}}]$$::jsonb,
            $$[{"name":"нормализует контракт processes","assertions":["id заполнен","steps.order монотонный","stateTransition не придуман"]}]$$::jsonb,
            'Initial standalone process step normalizer skill.',
            'STABLE'
        ),
        (
            'process-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу процессов. Используй заголовок "# Процессы: {documentTitle}", раздел "## Сводка", раздел "## Процессы" с таблицами order/actor/action/expectedResult/stateTransition/sourcePath, затем "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Checkout Flow","processes":[{"id":"PROC-001","title":"Оформление заказа","steps":[{"order":1,"action":"Пользователь выбирает товар."}]}]},"output":"# Процессы: Checkout Flow\n\n## Процессы\n\n### PROC-001 — Оформление заказа"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть раздел Процессы","каждый action выведен в таблице","альтернативные потоки и откаты не теряются"]}]$$::jsonb,
            'Initial standalone process markdown writer skill.',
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
        ('processes-required-fields-validator', 'Обязательные поля процессов', 'Проверяет documentTitle, processes[].title и processes[].steps[].action.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","processes","processes[].title","processes[].steps[].action"]}'::jsonb, '{"artifactType":"PROCESSES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('process-step-order-validator', 'Порядок шагов процессов', 'Проверяет монотонный order и отсутствие дублей внутри каждого процесса.', 'CONSISTENCY', 'HIGH', TRUE, '{"order":"monotonic","uniqueWithinProcess":true}'::jsonb, '{"artifactType":"PROCESSES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('process-source-coverage-validator', 'Покрытие исходных процессов', 'Проверяет, что явные workflow-шаги источника перенесены в processes.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["numberedSteps","workflowMarkers"],"requiredPayloadPath":"processes"}'::jsonb, '{"artifactType":"PROCESSES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('process-citation-coverage-validator', 'Покрытие источниками процессов', 'Проверяет field-level citations для documentTitle, processes[].title и processes[].steps[].action.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","processes[].title","processes[].steps[].action"]}'::jsonb, '{"artifactType":"PROCESSES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('process-format-contract-validator', 'Markdown-контракт процессов', 'Проверяет итоговый markdown: заголовок, разделы и таблицы шагов процессов.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Процессы","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"PROCESSES_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('processes-required-fields-validator', 'Обязательные поля процессов', 'Проверяет documentTitle, processes[].title и processes[].steps[].action.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","processes","processes[].title","processes[].steps[].action"]}'::jsonb, '{"artifactType":"PROCESSES_PAGE"}'::jsonb, 'STABLE'),
        ('process-step-order-validator', 'Порядок шагов процессов', 'Проверяет монотонный order и отсутствие дублей внутри каждого процесса.', 'CONSISTENCY', 'HIGH', TRUE, '{"order":"monotonic","uniqueWithinProcess":true}'::jsonb, '{"artifactType":"PROCESSES_PAGE"}'::jsonb, 'STABLE'),
        ('process-source-coverage-validator', 'Покрытие исходных процессов', 'Проверяет, что явные workflow-шаги источника перенесены в processes.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["numberedSteps","workflowMarkers"],"requiredPayloadPath":"processes"}'::jsonb, '{"artifactType":"PROCESSES_PAGE"}'::jsonb, 'STABLE'),
        ('process-citation-coverage-validator', 'Покрытие источниками процессов', 'Проверяет field-level citations для documentTitle, processes[].title и processes[].steps[].action.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","processes[].title","processes[].steps[].action"]}'::jsonb, '{"artifactType":"PROCESSES_PAGE"}'::jsonb, 'STABLE'),
        ('process-format-contract-validator', 'Markdown-контракт процессов', 'Проверяет итоговый markdown: заголовок, разделы и таблицы шагов процессов.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Процессы","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"PROCESSES_PAGE"}'::jsonb, 'STABLE')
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
    'processes-page',
    'Процессы',
    'Самостоятельный artifact-agent шаблон: извлекает пользовательские пути, шаги процессов, переходы состояний, откаты и альтернативные потоки, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    'PROCESSES_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "WORKFLOW", "REQUIREMENT", "BUSINESS_RULE", "API_CONTRACT", "DATA_CONTRACT", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractWorkflows": true,
        "preserveStateTransitions": true,
        "preserveRollbackRules": true,
        "primaryArtifact": "PROCESSES_PAGE"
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
WHERE contract.artifact_type = 'PROCESSES_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'PROCESSES_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Процессы',
    description = 'Самостоятельный artifact-agent шаблон: извлекает пользовательские пути, шаги процессов, переходы состояний, откаты и альтернативные потоки, формирует markdown и проверяет покрытие без зависимости от окна "Декомпозиция".',
    artifact_type = 'PROCESSES_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "WORKFLOW", "REQUIREMENT", "BUSINESS_RULE", "API_CONTRACT", "DATA_CONTRACT", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "extractWorkflows": true,
        "preserveStateTransitions": true,
        "preserveRollbackRules": true,
        "primaryArtifact": "PROCESSES_PAGE"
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
WHERE template.key = 'processes-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '1.4.0', 0),
        ('workflow-extraction-specialist', '1.0.0', 10),
        ('process-step-normalizer', '1.0.0', 20),
        ('source-citation-builder', '1.0.0', 30),
        ('process-markdown-writer', '1.0.0', 40)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'processes-page'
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
        ('processes-required-fields-validator', 10),
        ('process-step-order-validator', 20),
        ('process-source-coverage-validator', 30),
        ('process-citation-coverage-validator', 40),
        ('process-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'processes-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
