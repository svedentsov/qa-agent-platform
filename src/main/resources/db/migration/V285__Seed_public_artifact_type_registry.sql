ALTER TABLE artifact_type_definitions
    ADD COLUMN IF NOT EXISTS artifact_type_key VARCHAR(80),
    ADD COLUMN IF NOT EXISTS purpose TEXT,
    ADD COLUMN IF NOT EXISTS action_label VARCHAR(120),
    ADD COLUMN IF NOT EXISTS icon VARCHAR(80);

ALTER TABLE artifact_type_definitions
    DROP CONSTRAINT IF EXISTS chk_artifact_type_definitions_public_key;

ALTER TABLE artifact_type_definitions
    ADD CONSTRAINT chk_artifact_type_definitions_public_key
        CHECK (artifact_type_key IS NULL OR artifact_type_key ~ '^[a-z][a-z0-9-]*$');

CREATE UNIQUE INDEX IF NOT EXISTS uq_artifact_type_definitions_public_key
    ON artifact_type_definitions(artifact_type_key)
    WHERE artifact_type_key IS NOT NULL;

INSERT INTO artifact_type_definitions (
    artifact_type,
    artifact_type_key,
    display_name,
    description,
    purpose,
    action_label,
    icon,
    lifecycle_status,
    payload_schema_json,
    generation_policy_json,
    validation_profile_json,
    render_policy_json,
    source_policy_json,
    citation_policy_json,
    metadata_json,
    enabled,
    created_by
) VALUES
(
    'REQUIREMENTS',
    'requirements',
    'Требования',
    'Выделяет пользовательские, функциональные и нефункциональные требования, критерии приемки, риски и открытые вопросы.',
    'Получить управляемый список требований из крупного неструктурированного документа.',
    'Выделить требования',
    'list-checks',
    'STABLE',
    '{"type":"object","required":["requirements","openQuestions","sourceCitationIds"],"properties":{"requirements":{"type":"array","items":{"type":"object","required":["id","title","statement","priority"],"properties":{"id":{"type":"string"},"title":{"type":"string"},"statement":{"type":"string"},"acceptanceCriteria":{"type":"array","items":{"type":"string"}},"priority":{"type":"string"},"risk":{"type":"string"},"sourceCitationIds":{"type":"array","items":{"type":"string"}}}}},"openQuestions":{"type":"array","items":{"type":"string"}},"sourceCitationIds":{"type":"array","items":{"type":"string"}}}}'::jsonb,
    '{"mode":"artifact-type-assembly","componentRefs":[]}'::jsonb,
    '{"mode":"artifact-type-policy","genericFirst":true,"validationRules":[{"name":"Обязательные поля требований","capability":"schema","stage":"draft","blocking":true},{"name":"Проверка трассировки к источнику","capability":"citation-coverage","stage":"review","blocking":true},{"name":"Проверка тестируемости","capability":"testability","stage":"review","blocking":false}]}'::jsonb,
    '{"mode":"requirements-table","primaryCollection":"requirements"}'::jsonb,
    '{"scope":"source-document","preferredFragments":["requirements","acceptance-criteria","risk","testability"],"sourceKinds":["list-item","section","citation"],"sourceKeywords":["must","should","shall","required","requirement","acceptance","criteria","risk","test","scenario","долж","треб","критер","риск","сценар"],"maxFragments":16,"maxPromptSlices":40,"maxCitationSnippets":12}'::jsonb,
    '{"required":true,"requiredFieldPaths":["requirements[].sourceCitationIds","sourceCitationIds"]}'::jsonb,
    '{"source":"knowledge/artifact-types.json","qualityPolicy":{"dimensions":["completeness","testability","traceability","risk-coverage"]},"legacyArtifactTypes":["REQUIREMENTS_PAGE","TESTABILITY_PAGE","OPEN_QUESTIONS_PAGE","RISK_PRIORITY_PAGE","RULE_CLASSIFICATION_PAGE","COVERAGE_PAGE"]}'::jsonb,
    TRUE,
    'system'
),
(
    'BUSINESS_RULES',
    'business-rules',
    'Бизнес-правила',
    'Выделяет правила, ограничения, исключения, противоречия, дубли и вопросы согласованности.',
    'Собрать правила предметной области и контроль качества требований в один структурированный артефакт.',
    'Выделить бизнес-правила',
    'scale',
    'STABLE',
    '{"type":"object","required":["rules","conflicts","sourceCitationIds"],"properties":{"rules":{"type":"array","items":{"type":"object"}},"conflicts":{"type":"array","items":{"type":"object"}},"duplicates":{"type":"array","items":{"type":"object"}},"sourceCitationIds":{"type":"array","items":{"type":"string"}}}}'::jsonb,
    '{"mode":"artifact-type-assembly","componentRefs":[]}'::jsonb,
    '{"mode":"artifact-type-policy","genericFirst":true,"validationRules":[{"name":"Проверка полноты правил","capability":"schema","stage":"draft","blocking":true},{"name":"Проверка противоречий","capability":"consistency","stage":"review","blocking":false},{"name":"Проверка дублей","capability":"deduplication","stage":"review","blocking":false}]}'::jsonb,
    '{"mode":"business-rules-report","primaryCollection":"rules"}'::jsonb,
    '{"scope":"source-document","preferredFragments":["rules","constraints","exceptions","consistency"],"sourceKinds":["section","list-item","citation"],"sourceKeywords":["rule","constraint","exception","conflict","duplicate","consistency","validation","если","долж","правил","огранич","исключ","противореч","дубл"],"maxFragments":16,"maxPromptSlices":40,"maxCitationSnippets":12}'::jsonb,
    '{"required":true,"requiredFieldPaths":["rules[].sourceCitationIds","conflicts[].sourceCitationIds","sourceCitationIds"]}'::jsonb,
    '{"source":"knowledge/artifact-types.json","qualityPolicy":{"dimensions":["consistency","deduplication","traceability"]},"legacyArtifactTypes":["CONSISTENCY_AUDIT_PAGE","DEDUPLICATION_PAGE","OVERLAPS_PAGE","CITATION_AUDIT_PAGE","LANGUAGE_DOMAIN_PAGE","TITLES_PAGE"]}'::jsonb,
    TRUE,
    'system'
),
(
    'PROCESSES',
    'processes',
    'Процессы',
    'Выделяет бизнес-процессы, события, статусы, участников и переходы.',
    'Превратить описательный документ в карту процессов и событий.',
    'Выделить процессы',
    'workflow',
    'STABLE',
    '{"type":"object","required":["processes","events","sourceCitationIds"],"properties":{"processes":{"type":"array","items":{"type":"object"}},"events":{"type":"array","items":{"type":"object"}},"actors":{"type":"array","items":{"type":"string"}},"sourceCitationIds":{"type":"array","items":{"type":"string"}}}}'::jsonb,
    '{"mode":"artifact-type-assembly","componentRefs":[]}'::jsonb,
    '{"mode":"artifact-type-policy","genericFirst":true,"validationRules":[{"name":"Проверка шагов процесса","capability":"process-structure","stage":"draft","blocking":true},{"name":"Проверка событий","capability":"event-coverage","stage":"review","blocking":false}]}'::jsonb,
    '{"mode":"process-map","primaryCollection":"processes"}'::jsonb,
    '{"scope":"source-document","preferredFragments":["process","event","status","actor"],"sourceKinds":["event","api","configuration","section","list-item","citation"],"sourceKeywords":["process","workflow","scenario","status","event","topic","producer","consumer","actor","step","rollback","процесс","сценар","статус","событ","шаг"],"maxFragments":16,"maxPromptSlices":40,"maxCitationSnippets":12}'::jsonb,
    '{"required":true,"requiredFieldPaths":["processes[].sourceCitationIds","events[].sourceCitationIds","sourceCitationIds"]}'::jsonb,
    '{"source":"knowledge/artifact-types.json","qualityPolicy":{"dimensions":["process-completeness","event-coverage","traceability"]},"legacyArtifactTypes":["PROCESSES_PAGE","EVENTS_PAGE","INTEGRATION_FLOWS_PAGE"]}'::jsonb,
    TRUE,
    'system'
),
(
    'API_INTEGRATIONS',
    'api-integrations',
    'API и интеграции',
    'Выделяет API, интеграционные потоки, контракты данных, зависимости и конфигурации.',
    'Получить структурированную картину интеграций и технических контрактов из требований.',
    'Выделить API и интеграции',
    'plug-zap',
    'STABLE',
    '{"type":"object","required":["endpoints","dataContracts","dependencies","sourceCitationIds"],"properties":{"endpoints":{"type":"array","items":{"type":"object"}},"dataContracts":{"type":"array","items":{"type":"object"}},"dependencies":{"type":"array","items":{"type":"object"}},"configurations":{"type":"array","items":{"type":"object"}},"sourceCitationIds":{"type":"array","items":{"type":"string"}}}}'::jsonb,
    '{"mode":"artifact-type-assembly","componentRefs":[]}'::jsonb,
    '{"mode":"artifact-type-policy","genericFirst":true,"validationRules":[{"name":"Проверка API-контракта","capability":"api-contract","stage":"draft","blocking":true},{"name":"Проверка контрактов данных","capability":"data-contract","stage":"review","blocking":true},{"name":"Проверка зависимостей","capability":"dependency-coverage","stage":"review","blocking":false}]}'::jsonb,
    '{"mode":"api-integration-catalog","primaryCollection":"endpoints"}'::jsonb,
    '{"scope":"source-document","preferredFragments":["api","integration","contract","dependency","configuration"],"sourceKinds":["api","event","configuration","table","link","section","list-item","citation"],"sourceKeywords":["api","rest","endpoint","swagger","openapi","topic","payload","schema","config","dependency","contract","request","response","service","интеграц","контракт","зависим","конфиг"],"maxFragments":16,"maxPromptSlices":48,"maxCitationSnippets":16}'::jsonb,
    '{"required":true,"requiredFieldPaths":["endpoints[].sourceCitationIds","dataContracts[].sourceCitationIds","sourceCitationIds"]}'::jsonb,
    '{"source":"knowledge/artifact-types.json","qualityPolicy":{"dimensions":["contract-completeness","breaking-change-risk","dependency-coverage"]},"legacyArtifactTypes":["API_PAGE","DATA_CONTRACTS_PAGE","DEPENDENCIES_PAGE","CONFIGURATIONS_PAGE"]}'::jsonb,
    TRUE,
    'system'
),
(
    'DATA_MODEL',
    'data-model',
    'Модель данных',
    'Выделяет доменные сущности, таблицы, структуру документа, тестовые данные и изменения между версиями.',
    'Собрать структурную модель предметной области и данных, пригодную для дальнейшей генерации документов и тестов.',
    'Выделить данные',
    'database',
    'STABLE',
    '{"type":"object","required":["entities","tables","sourceCitationIds"],"properties":{"entities":{"type":"array","items":{"type":"object"}},"tables":{"type":"array","items":{"type":"object"}},"sections":{"type":"array","items":{"type":"object"}},"testData":{"type":"array","items":{"type":"object"}},"sourceCitationIds":{"type":"array","items":{"type":"string"}}}}'::jsonb,
    '{"mode":"artifact-type-assembly","componentRefs":[]}'::jsonb,
    '{"mode":"artifact-type-policy","genericFirst":true,"validationRules":[{"name":"Проверка сущностей и полей","capability":"entity-model","stage":"draft","blocking":true},{"name":"Проверка табличных описаний","capability":"table-description","stage":"review","blocking":false},{"name":"Проверка изменений версий","capability":"version-diff","stage":"review","blocking":false}]}'::jsonb,
    '{"mode":"data-model-catalog","primaryCollection":"entities"}'::jsonb,
    '{"scope":"source-document","preferredFragments":["entity","table","section","test-data","version-diff"],"sourceKinds":["table","section","list-item","api","event","citation"],"sourceKeywords":["entity","table","column","field","schema","model","test data","version","diff","change","сущност","таблиц","поле","схем","данн","верс","измен"],"maxFragments":64,"maxPromptSlices":64,"maxCitationSnippets":16}'::jsonb,
    '{"required":true,"requiredFieldPaths":["entities[].sourceCitationIds","tables[].sourceCitationIds","sourceCitationIds"]}'::jsonb,
    '{"source":"knowledge/artifact-types.json","qualityPolicy":{"dimensions":["model-completeness","field-coverage","version-awareness","traceability"]},"legacyArtifactTypes":["DOMAIN_ENTITIES_PAGE","TABLE_DESCRIPTION_PAGE","TABLE_OF_CONTENTS_PAGE","SECTION_BOUNDARIES_PAGE","GENERATION_CONTEXT_PAGE","TEST_DATA_PAGE","VERSION_DIFF_PAGE","REGRESSION_IMPACT_PAGE","REVIEW_ASSISTANT_PAGE"]}'::jsonb,
    TRUE,
    'system'
)
ON CONFLICT (artifact_type) DO UPDATE SET
    artifact_type_key = EXCLUDED.artifact_type_key,
    purpose = EXCLUDED.purpose,
    action_label = EXCLUDED.action_label,
    icon = EXCLUDED.icon,
    payload_schema_json = CASE
        WHEN artifact_type_definitions.payload_schema_json = '{}'::jsonb THEN EXCLUDED.payload_schema_json
        ELSE artifact_type_definitions.payload_schema_json
    END,
    metadata_json = artifact_type_definitions.metadata_json || EXCLUDED.metadata_json,
    updated_at = CURRENT_TIMESTAMP;

COMMENT ON COLUMN artifact_type_definitions.artifact_type_key IS 'Public artifact type key used by API/UI. Legacy uppercase artifact_type remains only for compatibility and historical templates.';
COMMENT ON COLUMN artifact_type_definitions.purpose IS 'User-facing purpose of the public artifact type.';
COMMENT ON COLUMN artifact_type_definitions.action_label IS 'User-facing launch action label.';
COMMENT ON COLUMN artifact_type_definitions.icon IS 'UI icon key for the public artifact type.';
