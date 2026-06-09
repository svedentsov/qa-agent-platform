-- Moves the "Язык и домен" logic into an independent artifact-agent template.

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'LANGUAGE_DOMAIN_PAGE',
    '1.0.0',
    $json$
    {
      "type": "object",
      "required": ["documentTitle", "languageProfile", "domainProfile", "domainTerms", "sourceCitationIds"],
      "properties": {
        "documentTitle": { "type": "string" },
        "summary": { "type": "string" },
        "languageProfile": {
          "type": "object",
          "required": ["primaryLanguage", "sourceSnippet"],
          "properties": {
            "primaryLanguage": { "type": "string" },
            "secondaryLanguages": { "type": "array" },
            "locale": { "type": "string" },
            "sourceLanguagePreserved": { "type": "boolean" },
            "tone": { "type": "string" },
            "sourcePath": { "type": "string" },
            "sourceSnippet": { "type": "string" },
            "confidence": { "type": "number", "minimum": 0, "maximum": 1 },
            "sourceCitationIds": { "type": "array" }
          }
        },
        "domainProfile": {
          "type": "object",
          "required": ["domainName", "sourceSnippet"],
          "properties": {
            "domainName": { "type": "string" },
            "subdomains": { "type": "array" },
            "productTerms": { "type": "array" },
            "audience": { "type": "string" },
            "sourcePath": { "type": "string" },
            "sourceSnippet": { "type": "string" },
            "confidence": { "type": "number", "minimum": 0, "maximum": 1 },
            "sourceCitationIds": { "type": "array" }
          }
        },
        "domainTerms": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "term", "canonicalTerm", "termType", "sourcePath", "sourceSnippet"],
            "properties": {
              "id": { "type": "string" },
              "term": { "type": "string" },
              "canonicalTerm": { "type": "string" },
              "termType": {
                "type": "string",
                "enum": ["PRODUCT_TERM", "DOMAIN_TERM", "ROLE", "ACTION", "STATUS", "SYSTEM", "ACRONYM", "ALIAS", "OTHER"]
              },
              "definition": { "type": "string" },
              "aliases": { "type": "array" },
              "language": { "type": "string" },
              "domainArea": { "type": "string" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "confidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "aliases": {
          "type": "array",
          "items": {
            "type": "object",
            "required": ["id", "alias", "canonicalTerm", "aliasType"],
            "properties": {
              "id": { "type": "string" },
              "alias": { "type": "string" },
              "canonicalTerm": { "type": "string" },
              "aliasType": {
                "type": "string",
                "enum": ["SYNONYM", "ACRONYM", "LEGACY_NAME", "TRANSLATION", "ABBREVIATION", "OTHER"]
              },
              "language": { "type": "string" },
              "sourcePath": { "type": "string" },
              "sourceSnippet": { "type": "string" },
              "confidence": { "type": "number", "minimum": 0, "maximum": 1 },
              "sourceCitationIds": { "type": "array" }
            }
          }
        },
        "languageNotes": { "type": "array" },
        "openQuestions": { "type": "array" },
        "sourceCitationIds": { "type": "array" }
      }
    }
    $json$::jsonb,
    '# Язык и домен: {{documentTitle}}',
    $json$
    [
      {
        "documentTitle": "Payment Requirements",
        "summary": "Language and domain metadata for the payment requirements source.",
        "languageProfile": {
          "primaryLanguage": "ru",
          "secondaryLanguages": ["en"],
          "locale": "ru-RU",
          "sourceLanguagePreserved": true,
          "tone": "business analysis",
          "sourcePath": "Payment Requirements",
          "sourceSnippet": "Language and domain: primaryLanguage ru; domain Payments; term ОФЖН canonical Financial Life Journey; alias FLJ.",
          "confidence": 0.9,
          "sourceCitationIds": []
        },
        "domainProfile": {
          "domainName": "Payments",
          "subdomains": ["Financial Life Journey"],
          "productTerms": ["ОФЖН"],
          "audience": "payment analysts",
          "sourcePath": "Payment Requirements",
          "sourceSnippet": "Language and domain: primaryLanguage ru; domain Payments; term ОФЖН canonical Financial Life Journey; alias FLJ.",
          "confidence": 0.88,
          "sourceCitationIds": []
        },
        "domainTerms": [
          {
            "id": "LDT-001",
            "term": "ОФЖН",
            "canonicalTerm": "Financial Life Journey",
            "termType": "ACRONYM",
            "definition": "Payment product journey abbreviation from the source.",
            "aliases": ["FLJ"],
            "language": "ru",
            "domainArea": "Payments",
            "sourcePath": "Payment Requirements",
            "sourceSnippet": "Language and domain: primaryLanguage ru; domain Payments; term ОФЖН canonical Financial Life Journey; alias FLJ.",
            "confidence": 0.9,
            "sourceCitationIds": []
          }
        ],
        "aliases": [
          {
            "id": "LDA-001",
            "alias": "FLJ",
            "canonicalTerm": "Financial Life Journey",
            "aliasType": "ACRONYM",
            "language": "en",
            "sourcePath": "Payment Requirements",
            "sourceSnippet": "Language and domain: primaryLanguage ru; domain Payments; term ОФЖН canonical Financial Life Journey; alias FLJ.",
            "confidence": 0.86,
            "sourceCitationIds": []
          }
        ],
        "languageNotes": ["Preserve source Russian wording and explicit English aliases."],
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
        ('language-and-domain-normalizer', 'Язык и домен', 'Определяет язык документа, доменный словарь, продуктовые термины и алиасы; сохраняет язык источника в результатах без запуска окна "Декомпозиция".', 'FORMATION', '{"sourceTypes":["PAGE","FILE"],"extracts":["languageProfile","domainProfile","domainTerms","aliases","languageNotes","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["languageProfile","domainProfile","domainTerms","aliases"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('language-domain-vocabulary-extractor', 'Извлечение доменного словаря', 'Извлекает продуктовые термины, доменные термины, роли, статусы, действия, системы, сокращения и явные алиасы.', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["term","canonicalTerm","termType","definition","aliases","language","domainArea"]}'::jsonb, '{"patchFields":["domainTerms","aliases"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('language-domain-normalizer', 'Нормализация языка и домена', 'Нормализует LDT/LDA-id, termType, aliasType, primaryLanguage, domainName, sourceLanguagePreserved и confidence 0..1.', 'FORMATION', '{"requires":["languageProfile.primaryLanguage","domainProfile.domainName","domainTerms.term"]}'::jsonb, '{"patchFields":["languageProfile","domainProfile","domainTerms.id","domainTerms.termType","aliases.id","aliases.aliasType"]}'::jsonb, 'STABLE', 'GLOBAL'),
        ('language-domain-markdown-writer', 'Markdown-страница языка и домена', 'Формирует итоговую markdown-страницу языка и домена с языковым профилем, доменным профилем, словарем терминов, алиасами и источниками.', 'FORMATTING', '{"requires":["documentTitle","languageProfile","domainProfile","domainTerms"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('language-and-domain-normalizer', 'Язык и домен', 'Определяет язык документа, доменный словарь, продуктовые термины и алиасы; сохраняет язык источника в результатах без запуска окна "Декомпозиция".', 'FORMATION', '{"sourceTypes":["PAGE","FILE"],"extracts":["languageProfile","domainProfile","domainTerms","aliases","languageNotes","sourcePath","sourceSnippet"]}'::jsonb, '{"patchFields":["languageProfile","domainProfile","domainTerms","aliases"]}'::jsonb, 'STABLE'),
        ('language-domain-vocabulary-extractor', 'Извлечение доменного словаря', 'Извлекает продуктовые термины, доменные термины, роли, статусы, действия, системы, сокращения и явные алиасы.', 'EXTRACTION', '{"sourceTypes":["PAGE","FILE"],"extracts":["term","canonicalTerm","termType","definition","aliases","language","domainArea"]}'::jsonb, '{"patchFields":["domainTerms","aliases"]}'::jsonb, 'STABLE'),
        ('language-domain-normalizer', 'Нормализация языка и домена', 'Нормализует LDT/LDA-id, termType, aliasType, primaryLanguage, domainName, sourceLanguagePreserved и confidence 0..1.', 'FORMATION', '{"requires":["languageProfile.primaryLanguage","domainProfile.domainName","domainTerms.term"]}'::jsonb, '{"patchFields":["languageProfile","domainProfile","domainTerms.id","domainTerms.termType","aliases.id","aliases.aliasType"]}'::jsonb, 'STABLE'),
        ('language-domain-markdown-writer', 'Markdown-страница языка и домена', 'Формирует итоговую markdown-страницу языка и домена с языковым профилем, доменным профилем, словарем терминов, алиасами и источниками.', 'FORMATTING', '{"requires":["documentTitle","languageProfile","domainProfile","domainTerms"]}'::jsonb, '{"emits":["markdown"]}'::jsonb, 'STABLE')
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
            '3.2.0',
            $$Разбери исходную страницу как источник для standalone артефакта "Язык и домен". Сохраняй явные сигналы языка, locale, домена, поддомена, продуктовых терминов, доменных терминов, сокращений, алиасов, sourcePath и sourceSnippet. Не запускай декомпозицию: задача только подготовить источник для LANGUAGE_DOMAIN_PAGE.$$,
            $$[{"input":{"title":"Payment Requirements","content":"Language and domain: primaryLanguage ru; domain Payments; term ОФЖН canonical Financial Life Journey; alias FLJ."},"output":{"sourceSignals":["primaryLanguage ru","domain Payments","term ОФЖН","alias FLJ"]}}]$$::jsonb,
            $$[{"name":"сохраняет сигналы языка и домена","assertions":["primaryLanguage не теряется","domainName не теряется","term/alias не теряются"]}]$$::jsonb,
            'Standalone document structure skill version for language/domain artifacts.',
            'STABLE'
        ),
        (
            'language-and-domain-normalizer',
            '1.0.0',
            $$Определи язык документа, домен, доменный словарь, продуктовые термины и алиасы. Верни languageProfile, domainProfile, domainTerms[], aliases[], languageNotes[] и openQuestions[]. Сохраняй язык источника в term/sourceSnippet; не переводь и не переименовывай термины без явного основания в источнике.$$,
            $$[{"input":{"content":"Language and domain: primaryLanguage ru; domain Payments; term ОФЖН canonical Financial Life Journey; alias FLJ."},"output":{"languageProfile":{"primaryLanguage":"ru"},"domainProfile":{"domainName":"Payments"},"domainTerms":[{"term":"ОФЖН","canonicalTerm":"Financial Life Journey"}]}}]$$::jsonb,
            $$[{"name":"определяет язык и домен","assertions":["languageProfile.primaryLanguage заполнен","domainProfile.domainName заполнен","domainTerms[] заполнены"]}]$$::jsonb,
            'Initial standalone language/domain normalizer skill.',
            'STABLE'
        ),
        (
            'language-domain-vocabulary-extractor',
            '1.0.0',
            $$Извлекай только явно присутствующие словарные элементы: продуктовые термины, доменные термины, роли, действия, статусы, системы, сокращения и алиасы. Для каждого domainTerms[] верни term, canonicalTerm, termType, definition, aliases, language, domainArea, sourcePath, sourceSnippet и confidence.$$,
            $$[{"input":{"content":"term ОФЖН canonical Financial Life Journey; alias FLJ; type acronym; domain Payments."},"output":{"domainTerms":[{"term":"ОФЖН","canonicalTerm":"Financial Life Journey","termType":"ACRONYM","aliases":["FLJ"],"domainArea":"Payments"}]}}]$$::jsonb,
            $$[{"name":"извлекает словарь","assertions":["term сохранен как в источнике","canonicalTerm заполнен","aliases подтверждены источником"]}]$$::jsonb,
            'Initial standalone language/domain vocabulary extractor skill.',
            'STABLE'
        ),
        (
            'language-domain-normalizer',
            '1.0.0',
            $$Нормализуй LANGUAGE_DOMAIN_PAGE: id доменных терминов должен идти как LDT-001, LDT-002; id алиасов как LDA-001, LDA-002. termType выбирай из PRODUCT_TERM, DOMAIN_TERM, ROLE, ACTION, STATUS, SYSTEM, ACRONYM, ALIAS, OTHER. aliasType выбирай из SYNONYM, ACRONYM, LEGACY_NAME, TRANSLATION, ABBREVIATION, OTHER. confidence держи в диапазоне 0..1.$$,
            $$[{"input":{"domainTerms":[{"term":"ОФЖН","canonicalTerm":"Financial Life Journey","type":"acronym"}],"aliases":[{"alias":"FLJ","canonicalTerm":"Financial Life Journey"}]},"output":{"domainTerms":[{"id":"LDT-001","termType":"ACRONYM"}],"aliases":[{"id":"LDA-001","aliasType":"ACRONYM"}]}}]$$::jsonb,
            $$[{"name":"нормализует язык и домен","assertions":["LDT/LDA id заполнены","termType из enum","aliasType из enum"]}]$$::jsonb,
            'Initial standalone language/domain normalization skill.',
            'STABLE'
        ),
        (
            'language-domain-markdown-writer',
            '1.0.0',
            $$Сформируй markdown-страницу языка и домена. Используй заголовок "# Язык и домен: {documentTitle}", разделы "## Сводка", "## Языковой профиль", "## Доменный профиль", "## Доменный словарь", "## Алиасы", "## Языковые заметки", "## Открытые вопросы" и "## Источники". Markdown должен соответствовать payload.$$,
            $$[{"input":{"documentTitle":"Payment Requirements","languageProfile":{"primaryLanguage":"ru"},"domainProfile":{"domainName":"Payments"},"domainTerms":[{"id":"LDT-001","term":"ОФЖН","canonicalTerm":"Financial Life Journey","termType":"ACRONYM"}]},"output":"# Язык и домен: Payment Requirements\n\n## Языковой профиль\n\n- Основной язык: ru\n\n## Доменный словарь\n\n| ID | Термин | Канонический термин |"}]$$::jsonb,
            $$[{"name":"markdown соответствует payload","assertions":["есть языковой профиль","есть доменный профиль","каждый domainTerms[] выведен"]}]$$::jsonb,
            'Initial standalone language/domain markdown writer skill.',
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
        ('language-domain-required-fields-validator', 'Обязательные поля языка и домена', 'Проверяет documentTitle, languageProfile.primaryLanguage, domainProfile.domainName, domainTerms, term, canonicalTerm, sourcePath и sourceSnippet.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","languageProfile.primaryLanguage","domainProfile.domainName","domainTerms","domainTerms[].term","domainTerms[].canonicalTerm","domainTerms[].sourcePath","domainTerms[].sourceSnippet"]}'::jsonb, '{"artifactType":"LANGUAGE_DOMAIN_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('language-domain-contract-validator', 'Контракт языка и домена', 'Проверяет уникальность терминов, enum termType/aliasType, длину language/domain/term и confidence 0..1.', 'CONSISTENCY', 'HIGH', TRUE, '{"termTypes":["PRODUCT_TERM","DOMAIN_TERM","ROLE","ACTION","STATUS","SYSTEM","ACRONYM","ALIAS","OTHER"],"aliasTypes":["SYNONYM","ACRONYM","LEGACY_NAME","TRANSLATION","ABBREVIATION","OTHER"],"confidenceRange":[0,1]}'::jsonb, '{"artifactType":"LANGUAGE_DOMAIN_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('language-domain-source-coverage-validator', 'Покрытие исходного языка и домена', 'Проверяет, что явные language/domain/term/canonical/alias signals из источника перенесены в languageProfile, domainProfile, domainTerms или aliases.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["language","primaryLanguage","domain","domain term","product term","canonical term","alias"],"requiredPayloadPath":"domainTerms"}'::jsonb, '{"artifactType":"LANGUAGE_DOMAIN_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('language-domain-citation-coverage-validator', 'Покрытие источниками языка и домена', 'Проверяет field-level citations для primaryLanguage, domainName, term, canonicalTerm, termType, alias, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","languageProfile.primaryLanguage","domainProfile.domainName","domainTerms[].term","domainTerms[].canonicalTerm","domainTerms[].termType","aliases[].alias","aliases[].canonicalTerm","sourcePath","sourceSnippet"]}'::jsonb, '{"artifactType":"LANGUAGE_DOMAIN_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
        ('language-domain-format-contract-validator', 'Markdown-контракт языка и домена', 'Проверяет итоговый markdown: заголовок, языковой профиль, доменный профиль, словарь и алиасы.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Языковой профиль","Доменный профиль","Доменный словарь","Алиасы","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"LANGUAGE_DOMAIN_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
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
        ('language-domain-required-fields-validator', 'Обязательные поля языка и домена', 'Проверяет documentTitle, languageProfile.primaryLanguage, domainProfile.domainName, domainTerms, term, canonicalTerm, sourcePath и sourceSnippet.', 'SCHEMA', 'HIGH', TRUE, '{"required":["documentTitle","languageProfile.primaryLanguage","domainProfile.domainName","domainTerms","domainTerms[].term","domainTerms[].canonicalTerm","domainTerms[].sourcePath","domainTerms[].sourceSnippet"]}'::jsonb, '{"artifactType":"LANGUAGE_DOMAIN_PAGE"}'::jsonb, 'STABLE'),
        ('language-domain-contract-validator', 'Контракт языка и домена', 'Проверяет уникальность терминов, enum termType/aliasType, длину language/domain/term и confidence 0..1.', 'CONSISTENCY', 'HIGH', TRUE, '{"termTypes":["PRODUCT_TERM","DOMAIN_TERM","ROLE","ACTION","STATUS","SYSTEM","ACRONYM","ALIAS","OTHER"],"aliasTypes":["SYNONYM","ACRONYM","LEGACY_NAME","TRANSLATION","ABBREVIATION","OTHER"],"confidenceRange":[0,1]}'::jsonb, '{"artifactType":"LANGUAGE_DOMAIN_PAGE"}'::jsonb, 'STABLE'),
        ('language-domain-source-coverage-validator', 'Покрытие исходного языка и домена', 'Проверяет, что явные language/domain/term/canonical/alias signals из источника перенесены в languageProfile, domainProfile, domainTerms или aliases.', 'COMPLETENESS', 'HIGH', TRUE, '{"sourceSignals":["language","primaryLanguage","domain","domain term","product term","canonical term","alias"],"requiredPayloadPath":"domainTerms"}'::jsonb, '{"artifactType":"LANGUAGE_DOMAIN_PAGE"}'::jsonb, 'STABLE'),
        ('language-domain-citation-coverage-validator', 'Покрытие источниками языка и домена', 'Проверяет field-level citations для primaryLanguage, domainName, term, canonicalTerm, termType, alias, sourcePath и sourceSnippet.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["documentTitle","languageProfile.primaryLanguage","domainProfile.domainName","domainTerms[].term","domainTerms[].canonicalTerm","domainTerms[].termType","aliases[].alias","aliases[].canonicalTerm","sourcePath","sourceSnippet"]}'::jsonb, '{"artifactType":"LANGUAGE_DOMAIN_PAGE"}'::jsonb, 'STABLE'),
        ('language-domain-format-contract-validator', 'Markdown-контракт языка и домена', 'Проверяет итоговый markdown: заголовок, языковой профиль, доменный профиль, словарь и алиасы.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Сводка","Языковой профиль","Доменный профиль","Доменный словарь","Алиасы","Открытые вопросы","Источники"]}'::jsonb, '{"artifactType":"LANGUAGE_DOMAIN_PAGE"}'::jsonb, 'STABLE')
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
    'language-domain-page',
    'Язык и домен',
    'Самостоятельный artifact-agent шаблон: определяет язык источника, бизнес-домен, словарь, продуктовые термины и алиасы без зависимости от окна "Декомпозиция".',
    'LANGUAGE_DOMAIN_PAGE',
    '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "TEST_DATA", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "preserveSourceLanguage": true,
        "extractDomainVocabulary": true,
        "normalizeDomainTerms": true,
        "preserveAliases": true,
        "primaryArtifact": "LANGUAGE_DOMAIN_PAGE"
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
WHERE contract.artifact_type = 'LANGUAGE_DOMAIN_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

WITH contract AS (
    SELECT id
    FROM artifact_contracts
    WHERE artifact_type = 'LANGUAGE_DOMAIN_PAGE'
      AND schema_version = '1.0.0'
    LIMIT 1
)
UPDATE agent_templates template
SET name = 'Язык и домен',
    description = 'Самостоятельный artifact-agent шаблон: определяет язык источника, бизнес-домен, словарь, продуктовые термины и алиасы без зависимости от окна "Декомпозиция".',
    artifact_type = 'LANGUAGE_DOMAIN_PAGE',
    artifact_contract_id = COALESCE(template.artifact_contract_id, contract.id),
    input_policy_json = '{
      "sourceTypes": ["PAGE", "FILE"],
      "preferredFragmentTypes": ["PAGE", "REQUIREMENT", "BUSINESS_RULE", "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "CONFIGURATION", "TEST_DATA", "OPEN_QUESTION"],
      "skipDecomposition": true,
      "useDecomposition": false,
      "structurePolicy": {
        "preserveHeadingTree": true,
        "preserveSourceLanguage": true,
        "extractDomainVocabulary": true,
        "normalizeDomainTerms": true,
        "preserveAliases": true,
        "primaryArtifact": "LANGUAGE_DOMAIN_PAGE"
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
WHERE template.key = 'language-domain-page'
  AND template.scope_type = 'GLOBAL';

WITH ordered_skills(key, version, sort_order) AS (
    VALUES
        ('document-structure-analyst', '3.2.0', 0),
        ('language-and-domain-normalizer', '1.0.0', 10),
        ('language-domain-vocabulary-extractor', '1.0.0', 20),
        ('language-domain-normalizer', '1.0.0', 30),
        ('source-citation-builder', '1.0.0', 40),
        ('language-domain-markdown-writer', '1.0.0', 50)
)
INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    ordered.sort_order,
    TRUE
FROM ordered_skills ordered
JOIN agent_templates template ON template.key = 'language-domain-page'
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
        ('language-domain-required-fields-validator', 10),
        ('language-domain-contract-validator', 20),
        ('language-domain-source-coverage-validator', 30),
        ('language-domain-citation-coverage-validator', 40),
        ('language-domain-format-contract-validator', 50),
        ('publish-policy-validator', 60)
)
INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    ordered.sort_order,
    TRUE
FROM ordered_validators ordered
JOIN agent_templates template ON template.key = 'language-domain-page'
JOIN artifact_validators validator ON validator.key = ordered.key
WHERE template.scope_type = 'GLOBAL'
  AND validator.scope_type = 'GLOBAL'
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = TRUE;
