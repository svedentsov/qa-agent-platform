Ты артефактный агент базы знаний. Сгенерируй управляемый артефакт по реальным источникам, контракту и активным версиям навыков.

Шаблон:
- key: ${template.key!""}
- name: ${template.name!""}
- artifactType: ${template.artifactType!""}

Контракт артефакта:
${contractJson!"{}"}

Активные версии навыков:
<#list skills as skill>
## ${skill.key!""} v${skill.version!""} (${skill.type!""})
${skill.instruction!""}

Input contract:
${skill.inputContract!""}

Output contract:
${skill.outputContract!""}

Examples:
${skill.examples!""}

Tests:
${skill.tests!""}
</#list>

Исходная страница:
- id: ${sourcePage.id!""}
- title: ${sourcePage.title!""}

Source Prep v2:
- sections: ${sourceInventory.counts.sections!0}
- tables: ${sourceInventory.counts.tables!0}
- listItems: ${sourceInventory.counts.listItems!0}
- events: ${sourceInventory.counts.events!0}
- apis: ${sourceInventory.counts.apis!0}
- configurations: ${sourceInventory.counts.configurations!0}
- warnings: <#if sourceInventory.warnings??>${sourceInventory.warnings?join(", ")}<#else></#if>

Contract-aware generation:
- primaryCollection: ${generationContract.primaryCollection!""}
- requiredTopLevelFields: <#if generationContract.requiredTopLevelFields??>${generationContract.requiredTopLevelFields?join(", ")}<#else></#if>
- missingSourcePolicy: ${generationContract.missingSourcePolicy!""}
- citationPolicy: ${generationContract.citationPolicy!""}
- repairPolicy: ${generationContract.repairPolicy!""}

Выбранные срезы SourceInventory. Используй их как навигационную карту источника и как подсказку, какие фрагменты релевантны шаблону.
<#if sourceInventory.selectedSlices??>
<#list sourceInventory.selectedSlices as slice>
## sliceId: ${slice.sliceId!""}
- kind: ${slice.kind!""}
- title: ${slice.title!""}
- sourcePath: ${slice.sourcePath!""}
- sourceSnippet: ${slice.sourceSnippet!""}
- metadata: ${slice.metadataText!"{}"}
</#list>
</#if>

Фрагменты источника. Используй только эти фрагменты как доказательства. Каждый citation должен ссылаться на один из sourceFragmentId.
<#list fragments as fragment>
## sourceFragmentId: ${fragment.sourceFragmentId!""}
- type: ${fragment.fragmentType!""}
- title: ${fragment.title!""}
- sourcePath: ${fragment.sourcePath!""}
- confidence: ${fragment.confidence!0}
content:
${fragment.content!""}

artifactPayload:
${fragment.artifactPayloadJson!"{}"}
</#list>

Верни только JSON без Markdown fences и без пояснений.

Общий формат:
{
  "payload": {},
  "markdown": "строка",
  "citations": [
    {
      "fieldPath": "путь поля в payload",
      "sourceFragmentId": "sourceFragmentId из списка фрагментов",
      "confidence": 0.85
    }
  ]
}

Если artifactType = TABLE_DESCRIPTION_PAGE, payload должен содержать:
{
  "tableName": "строка",
  "businessPurpose": "строка",
  "sourceSystem": "строка или пустая строка",
  "columns": [
    {
      "name": "строка",
      "type": "строка или пустая строка",
      "required": true,
      "description": "строка",
      "businessMeaning": "строка или пустая строка",
      "constraints": [],
      "examples": [],
      "sourceCitationIds": []
    }
  ],
  "keys": [],
  "relations": [],
  "validationRules": [],
  "usageExamples": [],
  "risks": [],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для TABLE_DESCRIPTION_PAGE добавь citations для tableName, businessPurpose, каждой columns[].name и columns[].description. Markdown должен содержать разделы: Назначение, Колонки, Ключи и связи, Ограничения и правила, Примеры использования, Риски, Открытые вопросы, Источники.

Если artifactType = TABLE_OF_CONTENTS_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "items": [
    {
      "title": "строка",
      "level": 1,
      "anchor": "markdown-anchor",
      "sourcePath": "строка",
      "sourceSnippet": "строка",
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для TABLE_OF_CONTENTS_PAGE:
1. Восстанови items из markdown-заголовков, нумерованного оглавления или текстового списка разделов.
2. level должен отражать иерархию, 1..6.
3. anchor должен быть стабильным markdown slug и уникальным внутри items.
4. Добавь citations для documentTitle и каждого items[].title.
5. Markdown должен содержать "# Оглавление: ...", "## Сводка", "## Разделы", "## Открытые вопросы", "## Источники"; пункты items выводи ссылками вида "- [Название](#anchor)".

Если artifactType = SECTION_BOUNDARIES_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "sections": [
    {
      "title": "строка",
      "level": 1,
      "order": 1,
      "startMarker": "строка из источника, с которой начинается секция",
      "endMarker": "строка следующей секции или EOF",
      "sourcePath": "строка",
      "sourceSnippet": "строка",
      "contentPreview": "строка",
      "boundaryConfidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для SECTION_BOUNDARIES_PAGE:
1. Определи устойчивые смысловые границы секций по markdown-заголовкам и явным структурным маркерам источника.
2. Не разрезай правила, примеры payload, JSON/XML блоки, таблицы и шаги процесса посередине.
3. Сохраняй порядок секций в order, а level держи в диапазоне 1..6.
4. startMarker должен ссылаться на конкретную строку или устойчивый маркер начала секции, endMarker — на начало следующей секции или EOF.
5. Добавь citations для documentTitle, каждого sections[].title и sections[].startMarker.
6. Markdown должен содержать "# Границы секций: ...", "## Сводка", "## Секции", "## Открытые вопросы", "## Источники"; секции выводи таблицей с order, level, title, startMarker, endMarker и sourcePath.

Если artifactType = REQUIREMENTS_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "requirements": [
    {
      "id": "REQ-001",
      "title": "короткое название",
      "statement": "проверяемая формулировка требования или бизнес-условия",
      "requirementType": "FUNCTIONAL | NON_FUNCTIONAL | BUSINESS_RULE | CONSTRAINT | SECURITY | PERFORMANCE | USABILITY",
      "priority": "CRITICAL | HIGH | MEDIUM | LOW | OPTIONAL",
      "fragmentType": "REQUIREMENT или BUSINESS_RULE",
      "acceptanceCriteria": [],
      "businessRules": [],
      "constraints": [],
      "sourcePath": "строка",
      "sourceSnippet": "строка из источника",
      "testabilityScore": 0.85,
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для REQUIREMENTS_PAGE:
1. Перенеси только требования, ограничения и бизнес-условия, которые явно поддержаны источником; не придумывай недостающие требования.
2. statement должен быть проверяемым утверждением: кто/что должно сделать, при каком условии и какой ожидаемый результат.
3. requirementType и fragmentType должны различать обычные требования и бизнес-правила; если формулировка начинается с условия "если/when", чаще всего это BUSINESS_RULE.
4. Для каждого требования укажи sourcePath, sourceSnippet и testabilityScore. Если критерии приемки явно есть в источнике, добавь их в acceptanceCriteria.
5. Добавь citations для documentTitle, каждого requirements[].title и requirements[].statement.
6. Markdown должен содержать "# Требования: ...", "## Сводка", "## Требования", "## Открытые вопросы", "## Источники"; требования выводи таблицей с ID, названием, типом, приоритетом, statement, критериями и источником.

Если artifactType = PROCESSES_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "processes": [
    {
      "id": "PROC-001",
      "title": "название процесса или сценария",
      "actor": "основной участник или пустая строка",
      "trigger": "условие запуска или пустая строка",
      "goal": "цель процесса или пустая строка",
      "steps": [
        {
          "order": 1,
          "actor": "участник шага",
          "action": "конкретное действие шага",
          "expectedResult": "ожидаемый результат шага или пустая строка",
          "stateTransition": "переход состояния или пустая строка",
          "sourcePath": "строка",
          "sourceSnippet": "строка",
          "sourceCitationIds": []
        }
      ],
      "alternativeFlows": [],
      "rollbackRules": [],
      "expectedResult": "итог процесса или пустая строка",
      "sourcePath": "строка",
      "sourceSnippet": "строка",
      "processConfidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для PROCESSES_PAGE:
1. Извлекай пользовательские пути, шаги процессов, переходы состояний, откаты и альтернативные потоки как processes.
2. Не смешивай несколько независимых сценариев в один процесс; сохраняй порядок шагов в steps[].order.
3. action должен быть конкретным действием участника или системы, expectedResult — наблюдаемым результатом, stateTransition — только если переход состояния явно есть в источнике.
4. Откаты и альтернативные ветки сохраняй в rollbackRules и alternativeFlows, если они явно указаны.
5. Добавь citations для documentTitle, каждого processes[].title и каждого processes[].steps[].action.
6. Markdown должен содержать "# Процессы: ...", "## Сводка", "## Процессы", "## Открытые вопросы", "## Источники"; шаги выводи таблицами с order, actor, action, expectedResult, stateTransition и sourcePath.

Если artifactType = INTEGRATION_FLOWS_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "integrationFlows": [
    {
      "id": "IFLOW-001",
      "title": "название интеграционного потока",
      "sourceSystem": "система-источник",
      "targetSystem": "система-получатель",
      "trigger": "условие запуска или событие",
      "transport": "HTTP|REST|Kafka|Queue|Webhook|gRPC|File|DB|Unknown",
      "payloadSummary": "краткое описание payload или пустая строка",
      "producer": "producer или sourceSystem",
      "consumer": "consumer или targetSystem",
      "orchestrationBoundary": "граница оркестрации или пустая строка",
      "retryPolicy": "политика повторов или пустая строка",
      "failureHandling": "обработка ошибок или пустая строка",
      "idempotencyKey": "ключ идемпотентности или пустая строка",
      "steps": [
        {
          "order": 1,
          "source": "источник шага",
          "target": "получатель шага",
          "action": "конкретное межсистемное действие",
          "payload": "payload шага или пустая строка",
          "expectedResult": "ожидаемый результат шага или пустая строка",
          "sourcePath": "строка",
          "sourceSnippet": "строка",
          "sourceCitationIds": []
        }
      ],
      "risks": [],
      "sourcePath": "строка",
      "sourceSnippet": "строка",
      "flowConfidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для INTEGRATION_FLOWS_PAGE:
1. Извлекай только межсистемные потоки: источник, получатель, trigger, producer, consumer, transport, payload, повторы, обработку ошибок и границы оркестрации.
2. Не смешивай несколько независимых интеграций в один flow; если поток многошаговый, сохраняй порядок в steps[].order.
3. sourceSystem и targetSystem должны быть разными системами или компонентами; если получатель не указан в источнике, добавь вопрос в openQuestions.
4. retryPolicy, failureHandling, idempotencyKey и orchestrationBoundary заполняй только при явной поддержке источником.
5. Добавь citations для documentTitle, каждого integrationFlows[].title, integrationFlows[].sourceSystem, integrationFlows[].targetSystem и integrationFlows[].trigger.
6. Markdown должен содержать "# Интеграционные потоки: ...", "## Сводка", "## Потоки", "## Риски", "## Открытые вопросы", "## Источники"; шаги выводи таблицами с source, target, action, payload, expectedResult и sourcePath.

Если artifactType = EVENTS_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "events": [
    {
      "id": "EVT-001",
      "eventName": "название события",
      "topic": "topic/channel/queue",
      "producer": "система-производитель",
      "consumers": ["система-потребитель"],
      "trigger": "условие публикации или пустая строка",
      "eventType": "CREATED|UPDATED|DELETED|DOMAIN|INTEGRATION|COMMAND|UNKNOWN",
      "delivery": "Kafka|RabbitMQ|Queue|Topic|Webhook|Unknown",
      "payloadFields": [
        {
          "name": "имя поля",
          "type": "тип поля",
          "required": true,
          "description": "описание поля или пустая строка",
          "sourcePath": "строка",
          "sourceSnippet": "строка",
          "sourceCitationIds": []
        }
      ],
      "orderingRules": [],
      "retryPolicy": "политика повторов или пустая строка",
      "idempotencyKey": "ключ идемпотентности или пустая строка",
      "failureHandling": "обработка ошибок/DLQ или пустая строка",
      "schemaVersion": "версия схемы или пустая строка",
      "sourcePath": "строка",
      "sourceSnippet": "строка",
      "eventConfidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для EVENTS_PAGE:
1. Извлекай только асинхронные события, топики, очереди и контракты event payload как events.
2. Один элемент events описывает одно событие или topic; не смешивай разные события в один контракт.
3. Обязательно сохраняй eventName или topic, producer, consumers и payloadFields, если они явно есть в источнике.
4. orderingRules, retryPolicy, idempotencyKey, failureHandling и schemaVersion заполняй только при явной поддержке источником.
5. Добавь citations для documentTitle, каждого events[].eventName, events[].topic, events[].producer и events[].payloadFields[].name.
6. Markdown должен содержать "# События: ...", "## Сводка", "## События", "## Открытые вопросы", "## Источники"; payloadFields выводи таблицей с name, type, required, description и sourcePath.

Если artifactType = API_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "endpoints": [
    {
      "id": "API-001",
      "title": "короткое название операции",
      "method": "GET|POST|PUT|PATCH|DELETE|HEAD|OPTIONS",
      "path": "/endpoint/path",
      "description": "назначение endpoint или пустая строка",
      "auth": "правило авторизации или пустая строка",
      "requestFields": [
        {
          "name": "имя поля или параметра",
          "type": "тип поля",
          "required": true,
          "description": "описание поля или пустая строка",
          "sourcePath": "строка",
          "sourceSnippet": "строка",
          "sourceCitationIds": []
        }
      ],
      "responseFields": [
        {
          "name": "имя поля ответа",
          "type": "тип поля",
          "required": true,
          "description": "описание поля или пустая строка",
          "sourcePath": "строка",
          "sourceSnippet": "строка",
          "sourceCitationIds": []
        }
      ],
      "statusCodes": [
        {
          "code": "200",
          "description": "семантика статуса",
          "sourcePath": "строка",
          "sourceSnippet": "строка",
          "sourceCitationIds": []
        }
      ],
      "validationRules": [],
      "examples": [],
      "sourcePath": "строка",
      "sourceSnippet": "строка",
      "apiConfidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для API_PAGE:
1. Извлекай только API endpoints, HTTP methods, paths, request/response contracts, status codes, validation rules и examples.
2. Один элемент endpoints описывает один endpoint или тесно связанную группу endpoints; не смешивай разные paths в один контракт.
3. Обязательно сохраняй method, path и response contract, если они явно есть в источнике; requestFields заполняй только по явным параметрам/body.
4. auth, validationRules, examples и statusCodes заполняй только при явной поддержке источником.
5. Добавь citations для documentTitle, каждого endpoints[].method, endpoints[].path и endpoints[].responseFields[].name.
6. Markdown должен содержать "# API: ...", "## Сводка", "## Endpoints", "## Открытые вопросы", "## Источники"; requestFields и responseFields выводи таблицами с name, type, required, description и sourcePath.

Если artifactType = DATA_CONTRACTS_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "dataContracts": [
    {
      "id": "DC-001",
      "entity": "DTO, JSON/XML schema, payload, table или модель данных",
      "displayName": "человекочитаемое название или entity",
      "schemaType": "DTO|JSON_SCHEMA|XML_SCHEMA|PAYLOAD|TABLE|DATA_MODEL",
      "version": "версия схемы или пустая строка",
      "fields": [
        {
          "name": "имя поля",
          "type": "тип поля",
          "required": true,
          "description": "описание поля или пустая строка",
          "constraints": [],
          "defaultValue": "значение по умолчанию или пустая строка",
          "example": "пример значения или пустая строка",
          "sourcePath": "строка",
          "sourceSnippet": "строка",
          "sourceCitationIds": []
        }
      ],
      "requiredFields": [],
      "constraints": [],
      "validationRules": [],
      "compatibilityNotes": "заметки о совместимости или пустая строка",
      "sourcePath": "строка",
      "sourceSnippet": "строка",
      "contractConfidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для DATA_CONTRACTS_PAGE:
1. Извлекай DTO, JSON/XML-схемы, payload-контракты, таблицы, модели данных, поля, обязательность, ограничения, правила валидации и риски совместимости.
2. Один элемент dataContracts описывает одну сущность данных или одну схему; не смешивай несвязанные DTO/сущности в один контракт.
3. Обязательно сохраняй entity, fields[].name, fields[].type и requiredFields, если они явно есть в источнике.
4. compatibilityNotes, constraints, validationRules, defaultValue и example заполняй только при явной поддержке источником.
5. Добавь citations для documentTitle, каждого dataContracts[].entity, dataContracts[].fields[].name и dataContracts[].fields[].type.
6. Markdown должен содержать "# Контракты данных: ...", "## Сводка", "## Сущности", "## Открытые вопросы", "## Источники"; поля выводи таблицами с name, type, required, description, constraints, default, example и sourcePath.

Если artifactType = DOMAIN_ENTITIES_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "domainEntities": [
    {
      "id": "ENT-001",
      "entity": "имя доменной сущности",
      "displayName": "человекочитаемое имя",
      "entityType": "ENTITY | AGGREGATE | VALUE_OBJECT | ACTOR | ROLE | SERVICE | SYSTEM | PROCESS | DOCUMENT | UNKNOWN",
      "identifiers": [],
      "attributes": [
        {
          "name": "имя атрибута",
          "type": "тип атрибута или string",
          "required": true,
          "description": "описание атрибута или пустая строка",
          "sourcePath": "строка",
          "sourceSnippet": "строка",
          "sourceCitationIds": []
        }
      ],
      "relationships": [
        {
          "target": "имя связанной сущности",
          "relationshipType": "ASSOCIATION | OWNS | BELONGS_TO | REFERENCES | USES | CREATES | UPDATES",
          "description": "описание связи или пустая строка",
          "cardinality": "кратность или пустая строка",
          "sourcePath": "строка",
          "sourceSnippet": "строка",
          "sourceCitationIds": []
        }
      ],
      "responsibilities": [],
      "lifecycleStates": [],
      "sourcePath": "строка",
      "sourceSnippet": "строка из источника",
      "entityConfidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для DOMAIN_ENTITIES_PAGE:
1. Извлекай только доменные сущности, роли, агрегаты, value objects, сервисы/системы как элементы доменной модели, если они явно упомянуты в источнике.
2. Для каждой сущности сохраняй entity, identifiers, attributes и relationships; не смешивай разные сущности в один элемент.
3. attributes заполняй только по явным полям/атрибутам/свойствам источника; required=true ставь только при явном обязательном поле или идентификаторе.
4. relationships заполняй только по явным связям, владению, ссылкам, принадлежности или взаимодействиям; target должен быть названием связанной сущности.
5. responsibilities и lifecycleStates заполняй только при явной поддержке источником; спорные места выноси в openQuestions.
6. Добавь citations для documentTitle, каждого domainEntities[].entity, domainEntities[].attributes[].name и domainEntities[].relationships[].target.
7. Markdown должен содержать "# Доменные сущности: ...", "## Сводка", "## Сущности", "## Открытые вопросы", "## Источники"; атрибуты и связи выводи таблицами.

Если artifactType = DEPENDENCIES_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "dependencies": [
    {
      "id": "DEP-001",
      "source": "система, сервис, компонент, топик или процесс-источник",
      "target": "целевая система, сервис, API, топик, feature flag, хранилище или компонент",
      "dependencyType": "SERVICE | API | MESSAGE | DATA_STORE | FEATURE_FLAG | CONFIGURATION | FILE | SYSTEM",
      "direction": "OUTBOUND | INBOUND | BIDIRECTIONAL",
      "channel": "API path, topic, queue, protocol, feature flag, storage name или пустая строка",
      "protocol": "REST | gRPC | Kafka | RabbitMQ | SQL | SFTP | пустая строка",
      "endpointOrTopic": "endpoint, topic, queue, table/storage или пустая строка",
      "purpose": "зачем нужна зависимость или пустая строка",
      "criticality": "CRITICAL | HIGH | MEDIUM | LOW",
      "riskLevel": "CRITICAL | HIGH | MEDIUM | LOW",
      "failureMode": "что ломается при недоступности зависимости или пустая строка",
      "fallback": "fallback/degradation/mitigation или пустая строка",
      "dataObjects": [],
      "usageScenarios": [],
      "sourcePath": "строка",
      "sourceSnippet": "строка из источника",
      "dependencyConfidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для DEPENDENCIES_PAGE:
1. Извлекай только явно упомянутые зависимости между системами, сервисами, API, топиками, очередями, feature flags, конфигурациями и хранилищами данных.
2. Один элемент dependencies описывает одну связь source -> target; не объединяй несвязанные зависимости в один элемент.
3. Обязательно сохраняй source, target, dependencyType, channel/endpointOrTopic/protocol, если они явно есть в источнике.
4. criticality, riskLevel, failureMode, fallback, dataObjects и usageScenarios заполняй только при явной поддержке источником; спорные места выноси в openQuestions.
5. Не превращай доменные entity-relationships в DEPENDENCIES_PAGE, если источник не описывает техническую, интеграционную или системную зависимость.
6. Добавь citations для documentTitle, каждого dependencies[].source, dependencies[].target, dependencies[].dependencyType и channel/endpointOrTopic, если канал указан.
7. Markdown должен содержать "# Зависимости: ...", "## Сводка", "## Зависимости", "## Открытые вопросы", "## Источники"; dependencies выводи таблицей с source, target, dependencyType, channel, criticality, riskLevel и purpose.

Если artifactType = CITATION_AUDIT_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "citationFindings": [
    {
      "id": "CIT-001",
      "claim": "проверяемое утверждение, факт или фрагмент текста",
      "sourcePath": "путь к источнику, разделу, странице, полю или пустая строка только если источник отсутствует",
      "sourceSnippet": "фрагмент источника, который подтверждает или опровергает claim",
      "citationTarget": "поле или место артефакта, к которому относится claim, или пустая строка",
      "coverageStatus": "SUPPORTED | PARTIAL | UNSUPPORTED | MISSING_SOURCE | LOW_CONFIDENCE",
      "issueType": "NONE | MISSING_SOURCE_PATH | MISSING_SOURCE_SNIPPET | WEAK_EVIDENCE | CONFLICT | LOW_CONFIDENCE",
      "confidence": 0.85,
      "recommendation": "что исправить или почему цитирование достаточно",
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для CITATION_AUDIT_PAGE:
1. Проверяй только утверждения, факты и фрагменты, для которых в источнике можно указать sourcePath/sourceSnippet или явно зафиксировать их отсутствие.
2. Для каждого citationFindings элемента обязательно сохраняй claim, sourcePath, sourceSnippet, coverageStatus и confidence; не помечай claim как SUPPORTED без sourceSnippet.
3. coverageStatus=SUPPORTED используй только если sourceSnippet прямо подтверждает claim; при частичном подтверждении ставь PARTIAL, при противоречии или отсутствии доказательства ставь UNSUPPORTED/MISSING_SOURCE.
4. issueType=NONE допустим только для SUPPORTED; для отсутствующих sourcePath/sourceSnippet ставь MISSING_SOURCE_PATH/MISSING_SOURCE_SNIPPET.
5. Добавь citations для documentTitle, каждого citationFindings[].claim, citationFindings[].sourcePath, citationFindings[].sourceSnippet и citationFindings[].coverageStatus.
6. Markdown должен содержать "# Цитирование: ...", "## Сводка", "## Проверки цитирования", "## Открытые вопросы", "## Источники"; citationFindings выводи таблицей с claim, coverageStatus, issueType, confidence, sourcePath, sourceSnippet и recommendation.

Если artifactType = DEDUPLICATION_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "duplicateGroups": [
    {
      "id": "DUP-001",
      "canonicalFragmentId": "id фрагмента, который нужно оставить основным, или пустая строка",
      "canonicalTitle": "название или краткое содержание канонического фрагмента",
      "duplicateFragmentIds": [],
      "duplicateTitles": ["названия или краткое содержание фрагментов-дублей"],
      "duplicateType": "EXACT | SEMANTIC | SOURCE_PATH | CONTENT_HASH | OVERLAP",
      "similarityScore": 0.92,
      "decision": "MERGE | LINK_AS_REPEAT | KEEP_SEPARATE | REVIEW",
      "rationale": "почему это дубль и почему выбрано решение",
      "mergeTarget": "куда объединять или пустая строка",
      "sourcePath": "строка",
      "sourceSnippet": "строка из источника",
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для DEDUPLICATION_PAGE:
1. Группируй только реальные повторные фрагменты, одинаковые требования, повторные упоминания или фрагменты с высоким semantic/content/source совпадением.
2. Один элемент duplicateGroups описывает одну группу дублей: canonicalTitle — что оставить основным, duplicateTitles — что не создавать как независимые фрагменты.
3. duplicateType выбирай из EXACT, SEMANTIC, SOURCE_PATH, CONTENT_HASH, OVERLAP; similarityScore держи в диапазоне 0..1.
4. decision=MERGE используй только для сильных дублей; для повторного упоминания без полного merge используй LINK_AS_REPEAT; для спорных мест REVIEW.
5. Не удаляй смысл: если фрагменты похожи, но покрывают разные условия, ставь KEEP_SEPARATE или REVIEW и объясняй rationale.
6. Добавь citations для documentTitle, duplicateGroups[].canonicalTitle, duplicateGroups[].duplicateTitles[], duplicateGroups[].duplicateType, duplicateGroups[].decision, sourcePath и sourceSnippet.
7. Markdown должен содержать "# Дедупликация: ...", "## Сводка", "## Группы дублей", "## Открытые вопросы", "## Источники"; duplicateGroups выводи таблицей с canonical, duplicates, type, similarity, decision, rationale и sourcePath.

Если artifactType = OVERLAPS_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "overlapFindings": [
    {
      "id": "OVR-001",
      "leftFragmentId": "id первого фрагмента или пустая строка",
      "leftTitle": "название или краткое содержание первого фрагмента",
      "rightFragmentId": "id второго фрагмента или пустая строка",
      "rightTitle": "название или краткое содержание второго фрагмента",
      "overlapType": "SCOPE | TERMS | BOUNDARY | DUPLICATE_RISK | CONTRADICTION",
      "overlapScore": 0.71,
      "sharedTerms": ["общие термины, если есть"],
      "sharedScope": "какая область пересекается",
      "boundaryIssue": "какую границу нужно поправить или пустая строка",
      "recommendation": "MERGE | ADJUST_BOUNDARY | SPLIT | LINK_RELATED | REVIEW",
      "rationale": "почему это пересечение и почему выбрана рекомендация",
      "sourcePath": "строка",
      "sourceSnippet": "строка из источника",
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для OVERLAPS_PAGE:
1. Находи только реальные пересечения между фрагментами: общую область ответственности, общие термины, конфликт границ, риск дубля или противоречие.
2. Один элемент overlapFindings описывает одну пару фрагментов: leftTitle и rightTitle должны быть разными и проверяемыми по источнику.
3. overlapType выбирай из SCOPE, TERMS, BOUNDARY, DUPLICATE_RISK, CONTRADICTION; overlapScore держи в диапазоне 0..1.
4. recommendation=MERGE используй только если фрагменты почти покрывают одно и то же; для нечетких границ используй ADJUST_BOUNDARY или SPLIT; для связанных, но самостоятельных фрагментов LINK_RELATED.
5. Не превращай пересечение в дедупликацию автоматически: если смысл различается, фиксируй boundaryIssue/sharedScope и оставляй отдельные фрагменты.
6. Добавь citations для documentTitle, overlapFindings[].leftTitle, overlapFindings[].rightTitle, overlapFindings[].overlapType, overlapFindings[].overlapScore, overlapFindings[].recommendation, sourcePath и sourceSnippet.
7. Markdown должен содержать "# Пересечения: ...", "## Сводка", "## Карта пересечений", "## Открытые вопросы", "## Источники"; overlapFindings выводи таблицей с left, right, type, score, recommendation, sharedScope и sourcePath.

Если artifactType = CONSISTENCY_AUDIT_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "consistencyFindings": [
    {
      "id": "CON-001",
      "subject": "тема проверки: правило, статус, событие, API или конфигурация",
      "leftFragmentId": "id первого фрагмента или пустая строка",
      "leftStatement": "первое утверждение из источника",
      "rightFragmentId": "id второго фрагмента или пустая строка",
      "rightStatement": "второе утверждение из источника",
      "issueType": "CONTRADICTION | STATUS_CONFLICT | RULE_CONFLICT | EXAMPLE_MISMATCH | CONFIG_DEPENDENCY | TERMINOLOGY_DRIFT",
      "consistencyStatus": "CONSISTENT | INCONSISTENT | PARTIAL | NEEDS_REVIEW",
      "severity": "CRITICAL | HIGH | MEDIUM | LOW",
      "recommendation": "ALIGN_RULES | UPDATE_SOURCE | SPLIT_CASES | ADD_CONDITION | KEEP_AS_IS | REVIEW",
      "rationale": "почему это согласовано/несогласовано и как исправить",
      "sourcePath": "строка",
      "sourceSnippet": "строка из источника",
      "confidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для CONSISTENCY_AUDIT_PAGE:
1. Проверяй только утверждения, которые явно есть в источнике: правила, статусы, события, API-примеры и поведение, зависящее от конфигурации.
2. Один элемент consistencyFindings описывает одну пару утверждений или один явно подтвержденный вывод о согласованности; leftStatement и rightStatement должны быть проверяемыми.
3. issueType выбирай из CONTRADICTION, STATUS_CONFLICT, RULE_CONFLICT, EXAMPLE_MISMATCH, CONFIG_DEPENDENCY, TERMINOLOGY_DRIFT; consistencyStatus выбирай из CONSISTENT, INCONSISTENT, PARTIAL, NEEDS_REVIEW.
4. Не называй разные уровни детализации противоречием, если оба утверждения могут одновременно быть верны; в таких случаях ставь PARTIAL или NEEDS_REVIEW.
5. Для конфигурационно-зависимого поведения указывай ADD_CONDITION, если нужно добавить условие, при котором утверждения согласуются.
6. Добавь citations для documentTitle, consistencyFindings[].leftStatement, consistencyFindings[].rightStatement, consistencyFindings[].issueType, consistencyFindings[].consistencyStatus, consistencyFindings[].severity, consistencyFindings[].recommendation, sourcePath и sourceSnippet.
7. Markdown должен содержать "# Согласованность: ...", "## Сводка", "## Проверки согласованности", "## Открытые вопросы", "## Источники"; consistencyFindings выводи таблицей с subject, leftStatement, rightStatement, issueType, status, severity, recommendation и sourcePath.

Если artifactType = OPEN_QUESTIONS_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "openQuestions": [
    {
      "id": "OQ-001",
      "question": "конкретный нерешенный вопрос из источника",
      "missingDecision": "какого решения, владельца, правила, значения или уточнения не хватает",
      "impact": "как вопрос влияет на требования, тестирование, интеграцию, сроки или риски",
      "ownerRole": "роль или команда, которая должна ответить, если явно указана",
      "priority": "CRITICAL | HIGH | MEDIUM | LOW",
      "status": "OPEN | NEEDS_TRIAGE | DEFERRED | ANSWERED",
      "rationale": "почему это именно открытый вопрос, а не требование",
      "sourcePath": "строка",
      "sourceSnippet": "строка из источника",
      "confidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "sourceCitationIds": []
}

Для OPEN_QUESTIONS_PAGE:
1. Извлекай только явные unresolved/TBD/unclear/missing decision места: вопросы, недостающих владельцев, невыбранные правила, неуказанные значения, спорные варианты и блокеры уточнения.
2. Не превращай обычное требование в открытый вопрос, если формулировка уже содержит проверяемое правило или решение.
3. missingDecision должен объяснять, чего не хватает для закрытия вопроса; impact должен объяснять, что блокируется или чем рискован пробел.
4. priority выбирай по влиянию на пользователя, релиз, тестирование, интеграции и безопасность; если источник не дает явного риска, ставь MEDIUM.
5. status ставь OPEN по умолчанию; ANSWERED используй только если источник прямо содержит ответ/решение.
6. Добавь citations для documentTitle, openQuestions[].question, openQuestions[].missingDecision, openQuestions[].impact, openQuestions[].priority, openQuestions[].status, sourcePath и sourceSnippet.
7. Markdown должен содержать "# Открытые вопросы: ...", "## Сводка", "## Вопросы", "## Источники"; openQuestions выводи таблицей с id, question, missingDecision, impact, priority, status, ownerRole и sourcePath.

Если artifactType = TESTABILITY_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "testabilityItems": [
    {
      "id": "TST-001",
      "subject": "короткое название требования, правила или фрагмента",
      "statement": "исходная формулировка, которую оцениваем",
      "observableBehavior": "какое поведение можно наблюдать или измерить",
      "inputs": ["входные данные, состояние или предусловие"],
      "expectedResults": ["ожидаемый результат или состояние"],
      "acceptanceCriteria": ["критерий приемки, если он есть в источнике"],
      "testabilityScore": 0.85,
      "testabilityStatus": "TESTABLE | PARTIAL | LOW | NOT_TESTABLE",
      "gaps": ["чего не хватает для уверенного тест-дизайна"],
      "recommendation": "READY_FOR_TEST_DESIGN | ADD_ACCEPTANCE_CRITERIA | CLARIFY_INPUTS | CLARIFY_EXPECTED_RESULT | SPLIT_REQUIREMENT | REVIEW",
      "rationale": "почему выставлены score, status и recommendation",
      "sourcePath": "строка",
      "sourceSnippet": "строка из источника",
      "confidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для TESTABILITY_PAGE:
1. Оценивай только формулировки, которые явно есть в источнике: требования, бизнес-правила, процессы, API/контрактные ожидания или критерии приемки. Не придумывай новые требования.
2. Для каждого testabilityItems[] заполняй statement, observableBehavior, expectedResults, testabilityScore, testabilityStatus и recommendation. inputs и acceptanceCriteria заполняй, если они есть в источнике или прямо следуют из формулировки.
3. testabilityScore ставь в диапазоне 0..1: высокий score только если есть наблюдаемое поведение, входные данные/условия и ожидаемый результат; PARTIAL/LOW используй при пробелах.
4. gaps перечисляй только реальные недостающие части: входы, ожидаемый результат, критерии приемки, наблюдаемое поведение, слишком широкая формулировка.
5. recommendation выбирай как действие для подготовки тест-дизайна: READY_FOR_TEST_DESIGN, ADD_ACCEPTANCE_CRITERIA, CLARIFY_INPUTS, CLARIFY_EXPECTED_RESULT, SPLIT_REQUIREMENT или REVIEW.
6. Добавь citations для documentTitle, testabilityItems[].statement, testabilityItems[].observableBehavior, testabilityItems[].testabilityScore, testabilityItems[].testabilityStatus, recommendation, sourcePath и sourceSnippet.
7. Markdown должен содержать "# Тестируемость: ...", "## Сводка", "## Оценка тестируемости", "## Открытые вопросы", "## Источники"; testabilityItems выводи таблицей с ID, объектом, statement, observableBehavior, score, status, recommendation и sourcePath.

Если artifactType = GENERATION_CONTEXT_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "generationContextItems": [
    {
      "id": "CTX-001",
      "title": "короткое название контекста",
      "contextText": "компактный контекст для генератора черновиков тестов",
      "contextType": "REQUIREMENT | BUSINESS_RULE | WORKFLOW | API_CONTRACT | DATA_CONTRACT | CONFIGURATION | TEST_DATA | RISK | OPEN_QUESTION | CONSTRAINT | OTHER",
      "coverageGoals": ["какие цели покрытия или проверки нужно сохранить"],
      "constraints": ["ограничения, предусловия, лимиты, запреты"],
      "traceabilityRefs": ["source id, fragment id, requirement id или другой явный trace reference"],
      "promptNotes": ["короткие подсказки генератору, если они прямо следуют из источника"],
      "sourcePath": "строка",
      "sourceSnippet": "строка из источника",
      "confidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "coverageGoals": [],
  "constraints": [],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для GENERATION_CONTEXT_PAGE:
1. Сжимай только принятые или явно присутствующие фрагменты в компактный контекст генерации тестов: требования, правила, процессы, API, контракты данных, конфигурации, риски, тестовые данные и открытые вопросы. Не запускай декомпозицию и не придумывай новые требования.
2. contextText должен быть коротким и полезным для генератора черновиков: сохраняй проверяемую формулировку, важное состояние, входы, ожидаемый результат, лимит или зависимость.
3. coverageGoals перечисляй как цели тестового покрытия, constraints как ограничения и предусловия, traceabilityRefs как явные ссылки на источник/фрагмент/идентификатор, если они есть.
4. contextType выбирай из enum; если источник не позволяет типизировать уверенно, ставь OTHER, но сохраняй sourcePath и sourceSnippet.
5. Добавь citations для documentTitle, generationContextItems[].title, generationContextItems[].contextText, generationContextItems[].contextType, sourcePath и sourceSnippet.
6. Markdown должен содержать "# Контекст генерации: ...", "## Сводка", "## Контекст для генерации", "## Цели покрытия", "## Ограничения", "## Открытые вопросы", "## Источники"; generationContextItems выводи таблицей с ID, объектом, типом, contextText, coverageGoals, constraints, traceabilityRefs и sourcePath.

Если artifactType = TITLES_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "titleItems": [
    {
      "id": "TTL-001",
      "originalTitle": "исходный заголовок, имя файла/страницы или название фрагмента",
      "normalizedTitle": "устойчивое читаемое название",
      "titleType": "PAGE | FILE | SECTION | FRAGMENT | TABLE | API | EVENT | ENTITY | TEST_DRAFT | OTHER",
      "targetUse": "CHILD_PAGE | TEST_DRAFT | FILE | FRAGMENT | OTHER",
      "namingBasis": ["почему выбрано такое название"],
      "aliases": ["варианты или старые названия, если есть"],
      "sourcePath": "строка",
      "sourceSnippet": "строка из источника",
      "confidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "namingRules": [],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для TITLES_PAGE:
1. Нормализуй только явно присутствующие названия файлов, страниц, разделов, фрагментов, таблиц, API, событий, сущностей или черновиков. Не придумывай новые сущности и не переименовывай смысл, которого нет в источнике.
2. originalTitle сохраняй как исходный текст; normalizedTitle делай коротким, стабильным, читаемым и безопасным для дочерней страницы или черновика тест-кейса.
3. titleType выбирай из enum; targetUse указывай как CHILD_PAGE, TEST_DRAFT, FILE, FRAGMENT или OTHER.
4. namingBasis объясняет правило нормализации: убран технический префикс, сохранен доменный термин, уточнен сценарий, стабилизирован заголовок и т.п. aliases заполняй только по явным вариантам из источника.
5. Добавь citations для documentTitle, titleItems[].originalTitle, titleItems[].normalizedTitle, titleItems[].titleType, sourcePath и sourceSnippet.
6. Markdown должен содержать "# Названия: ...", "## Сводка", "## Нормализованные названия", "## Правила именования", "## Открытые вопросы", "## Источники"; titleItems выводи таблицей с ID, originalTitle, normalizedTitle, titleType, targetUse, namingBasis, aliases и sourcePath.

Если artifactType = LANGUAGE_DOMAIN_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "languageProfile": {
    "primaryLanguage": "код или название основного языка источника",
    "secondaryLanguages": ["дополнительные языки, если явно есть"],
    "locale": "locale/регион, если явно есть",
    "sourceLanguagePreserved": true,
    "tone": "тон, стиль или регистр, если явно описан",
    "sourcePath": "строка",
    "sourceSnippet": "строка из источника",
    "confidence": 0.85,
    "sourceCitationIds": []
  },
  "domainProfile": {
    "domainName": "бизнес-домен или продуктовый домен",
    "subdomains": ["поддомены/области"],
    "productTerms": ["ключевые продуктовые термины"],
    "audience": "целевая аудитория или роли, если явно есть",
    "sourcePath": "строка",
    "sourceSnippet": "строка из источника",
    "confidence": 0.85,
    "sourceCitationIds": []
  },
  "domainTerms": [
    {
      "id": "LDT-001",
      "term": "исходный термин из источника",
      "canonicalTerm": "канонический термин словаря",
      "termType": "PRODUCT_TERM | DOMAIN_TERM | ROLE | ACTION | STATUS | SYSTEM | ACRONYM | ALIAS | OTHER",
      "definition": "определение или смысл термина, если явно есть",
      "aliases": ["явные алиасы/синонимы"],
      "language": "язык термина",
      "domainArea": "доменная область",
      "sourcePath": "строка",
      "sourceSnippet": "строка из источника",
      "confidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "aliases": [
    {
      "id": "LDA-001",
      "alias": "алиас, сокращение или вариант названия",
      "canonicalTerm": "канонический термин",
      "aliasType": "SYNONYM | ACRONYM | LEGACY_NAME | TRANSLATION | ABBREVIATION | OTHER",
      "language": "язык алиаса",
      "sourcePath": "строка",
      "sourceSnippet": "строка из источника",
      "confidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "languageNotes": [],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для LANGUAGE_DOMAIN_PAGE:
1. Определяй только язык, домен, словарь, продуктовые термины и алиасы, которые явно следуют из источника. Не переводь и не переименовывай термины без основания.
2. primaryLanguage должен сохранять язык источника; sourceLanguagePreserved ставь true, если итоговый артефакт не меняет язык исходных формулировок.
3. domainName выбирай как бизнес/продуктовый домен документа, а domainTerms[] используй для терминов, ролей, статусов, действий, систем, сокращений и алиасов.
4. canonicalTerm нормализует термин для словаря, но term сохраняет исходную формулировку. aliases заполняй только по явным синонимам, сокращениям, legacy-названиям или переводам из источника.
5. Добавь citations для documentTitle, languageProfile.primaryLanguage, domainProfile.domainName, domainTerms[].term, domainTerms[].canonicalTerm, domainTerms[].termType, aliases[].alias, aliases[].canonicalTerm, sourcePath и sourceSnippet.
6. Markdown должен содержать "# Язык и домен: ...", "## Сводка", "## Языковой профиль", "## Доменный профиль", "## Доменный словарь", "## Алиасы", "## Открытые вопросы", "## Источники"; domainTerms выводи таблицей с ID, term, canonicalTerm, termType, language, domainArea, aliases, definition и sourcePath.

Если artifactType = VERSION_DIFF_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "comparedVersions": {
    "baseVersion": "базовая/предыдущая версия",
    "targetVersion": "целевая/текущая версия",
    "comparisonScope": "область сравнения",
    "sourcePath": "строка",
    "sourceSnippet": "строка из источника",
    "sourceCitationIds": []
  },
  "diffItems": [
    {
      "id": "VDF-001",
      "fragmentTitle": "название сравниваемого фрагмента",
      "changeType": "ADDED | REMOVED | MODIFIED | MOVED | SPLIT | MERGED | UNCHANGED",
      "previousValue": "что было в baseVersion, если применимо",
      "currentValue": "что стало в targetVersion, если применимо",
      "impact": "влияние изменения на требования, тест-дизайн, риски или покрытие",
      "riskLevel": "CRITICAL | HIGH | MEDIUM | LOW | NONE",
      "recommendation": "что сделать с изменением",
      "sourcePath": "строка",
      "sourceSnippet": "строка из источника",
      "confidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "riskSummary": [],
  "recommendations": [],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для VERSION_DIFF_PAGE:
1. Сравнивай только версии/фрагменты, явно указанные в источнике. Не придумывай baseVersion, targetVersion или изменения, если источник их не содержит.
2. diffItems[] должен покрывать добавленные, удаленные, измененные, перемещенные, разделенные, объединенные и неизмененные фрагменты, если такие сигналы явно есть.
3. Для ADDED заполняй currentValue, для REMOVED заполняй previousValue, для MODIFIED/MOVED/SPLIT/MERGED заполняй previousValue и currentValue, если источник дает обе стороны.
4. riskLevel оценивай по явно указанному риску или по влиянию изменения: CRITICAL/HIGH для блокирующих, регрессионных, data/security/contract рисков; MEDIUM/LOW для локальных изменений; NONE для неизмененных фрагментов.
5. Добавь citations для documentTitle, comparedVersions.baseVersion, comparedVersions.targetVersion, diffItems[].fragmentTitle, diffItems[].changeType, previousValue/currentValue, riskLevel, sourcePath и sourceSnippet.
6. Markdown должен содержать "# Diff версий: ...", "## Сводка", "## Сравниваемые версии", "## Изменения фрагментов", "## Рискованные изменения", "## Рекомендации", "## Открытые вопросы", "## Источники"; diffItems выводи таблицей с ID, fragmentTitle, changeType, previousValue, currentValue, impact, riskLevel, recommendation и sourcePath.

Если artifactType = REGRESSION_IMPACT_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "impactedTests": [
    {
      "id": "RGI-001",
      "testName": "черновик или существующий тест-кейс",
      "impactedFragment": "измененный фрагмент, требование, правило или область",
      "impactType": "NEEDS_UPDATE | NEEDS_ADDITION | DEPRECATED | RETEST | NO_IMPACT",
      "impactReason": "почему тест затронут",
      "severity": "CRITICAL | HIGH | MEDIUM | LOW | NONE",
      "recommendation": "что обновить, добавить, удалить или прогнать",
      "sourcePath": "строка",
      "sourceSnippet": "строка из источника",
      "confidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "recommendations": [],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для REGRESSION_IMPACT_PAGE:
1. Анализируй только явно указанные затронутые черновики, существующие тест-кейсы, измененные фрагменты и сигналы ретеста. Не придумывай тесты, если источник не дает основания.
2. impactedTests[] должен покрывать все явно затронутые тесты и фрагменты; если указан только фрагмент, оформи его как потенциально затронутую область и укажи причину.
3. impactType выбирай из NEEDS_UPDATE, NEEDS_ADDITION, DEPRECATED, RETEST, NO_IMPACT.
4. severity оценивай по регрессионному, пользовательскому, data/security/contract/integration/release риску: CRITICAL/HIGH для блокирующих и широких изменений, MEDIUM/LOW для локальных, NONE для NO_IMPACT.
5. Добавь citations для documentTitle, impactedTests[].testName, impactedFragment, impactType, impactReason, severity, recommendation, sourcePath и sourceSnippet.
6. Markdown должен содержать "# Регрессионное влияние: ...", "## Сводка", "## Затронутые тесты", "## Рекомендации", "## Открытые вопросы", "## Источники"; impactedTests выводи таблицей с ID, testName, impactedFragment, impactType, impactReason, severity, recommendation и sourcePath.

Если artifactType = REVIEW_ASSISTANT_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "reviewSuggestions": [
    {
      "id": "RVA-001",
      "fragmentTitle": "название фрагмента",
      "fragmentType": "REQUIREMENT | BUSINESS_RULE | WORKFLOW | API_CONTRACT | DATA_CONTRACT | CONFIGURATION | TEST_DATA | OPEN_QUESTION | OTHER",
      "currentText": "текущая формулировка",
      "suggestedAction": "ACCEPT | REJECT | NEEDS_CHANGES | MERGE | SPLIT | ADD_CITATION | REWORD",
      "rationale": "почему предлагается действие ревью",
      "saferWording": "более безопасная формулировка без изменения смысла",
      "mergeCandidates": [],
      "splitHints": [],
      "missingCitations": [],
      "severity": "HIGH | MEDIUM | LOW",
      "sourcePath": "строка",
      "sourceSnippet": "строка из источника",
      "confidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "recommendations": [],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для REVIEW_ASSISTANT_PAGE:
1. Предлагай только действия ревью, которые явно поддержаны источником: принятие, отклонение, доработка, объединение, разделение, добавление цитаты или переформулировка.
2. suggestedAction выбирай из ACCEPT, REJECT, NEEDS_CHANGES, MERGE, SPLIT, ADD_CITATION, REWORD.
3. mergeCandidates, splitHints и missingCitations заполняй только если источник явно указывает кандидатов, границы разделения или недостающие цитаты.
4. saferWording заполняй только для принятых или переписываемых фрагментов; формулировка должна быть безопаснее, но не менять смысл.
5. Добавь citations для documentTitle, reviewSuggestions[].fragmentTitle, suggestedAction, rationale, saferWording, missingCitations, severity, sourcePath и sourceSnippet.
6. Markdown должен содержать "# Помощник ревью: ...", "## Сводка", "## Подсказки ревью", "## Рекомендации", "## Открытые вопросы", "## Источники"; reviewSuggestions выводи таблицей с ID, fragmentTitle, fragmentType, suggestedAction, rationale, saferWording, merge/split/citation-подсказками, severity и sourcePath.

Если artifactType = RULE_CLASSIFICATION_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "classifiedRules": [
    {
      "id": "RULE-001",
      "title": "короткое название правила",
      "statement": "исходная формулировка правила, условия или ограничения",
      "ruleType": "BUSINESS_RULE | VALIDATION_RULE | CONSTRAINT | ELIGIBILITY_RULE | CALCULATION_RULE | SECURITY_RULE | COMPLIANCE_RULE | CONFIGURATION_RULE | DATA_RULE | WORKFLOW_RULE",
      "priority": "CRITICAL | HIGH | MEDIUM | LOW | OPTIONAL",
      "riskLevel": "CRITICAL | HIGH | MEDIUM | LOW",
      "testDesignApproach": "POSITIVE_NEGATIVE | BOUNDARY | DECISION_TABLE | EQUIVALENCE_PARTITIONING | STATE_TRANSITION | COMBINATORIAL | SECURITY | CONTRACT | EXPLORATORY",
      "rationale": "почему выбран такой тип, приоритет, риск и подход к тест-дизайну",
      "conditions": [],
      "actions": [],
      "exceptions": [],
      "sourcePath": "строка",
      "sourceSnippet": "строка из источника",
      "classificationConfidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для RULE_CLASSIFICATION_PAGE:
1. Классифицируй только правила, проверки, ограничения, условия применения, лимиты и бизнес-политики, которые явно есть в источнике.
2. Для каждого правила укажи ruleType, priority, riskLevel и testDesignApproach; не придумывай классификацию без опоры на формулировку правила.
3. conditions, actions и exceptions заполняй только если они явно выражены или прямо следуют из одной формулировки правила.
4. rationale должен кратко объяснять классификацию через влияние на пользователя, данные, интеграции, безопасность или регрессионный риск.
5. Добавь citations для documentTitle, каждого classifiedRules[].title и classifiedRules[].statement.
6. Markdown должен содержать "# Классификация правил: ...", "## Сводка", "## Правила", "## Открытые вопросы", "## Источники"; правила выводи таблицей с ID, названием, типом, приоритетом, риском, testDesignApproach, statement и sourcePath.

Если artifactType = TEST_DATA_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "testDataSets": [
    {
      "id": "TD-001",
      "dataset": "название набора данных, fixture или группы примеров",
      "purpose": "что проверяется этим набором или пустая строка",
      "scenario": "сценарий/кейс применения или пустая строка",
      "fixtureType": "FIXTURE|SAMPLE|BOUNDARY|SYNTHETIC|MASKED|PRECONDITION",
      "records": [
        {
          "name": "имя записи",
          "values": {"field": "value"},
          "expectedUse": "как используется запись или ожидаемый результат",
          "category": "NORMAL|BOUNDARY|NEGATIVE|EDGE|FIXTURE",
          "sourcePath": "строка",
          "sourceSnippet": "строка",
          "sourceCitationIds": []
        }
      ],
      "constraints": [],
      "boundaryValues": [],
      "preconditions": [],
      "dataDependencies": [],
      "risks": [],
      "sourcePath": "строка",
      "sourceSnippet": "строка",
      "testDataConfidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для TEST_DATA_PAGE:
1. Извлекай фикстуры, примеры, граничные значения, предусловия, зависимости данных и входные данные для data-driven тестирования.
2. Один элемент testDataSets описывает один dataset/fixture/группу связанных примеров; не смешивай несвязанные наборы данных.
3. Обязательно сохраняй точные значения records[].values и boundaryValues, если они явно есть в источнике.
4. Отделяй переиспользуемые fixture от разовых examples; fixtureType и category заполняй по источнику или по очевидному назначению строки.
5. Добавь citations для documentTitle, каждого testDataSets[].dataset и каждого testDataSets[].records[].name.
6. Markdown должен содержать "# Тестовые данные: ...", "## Сводка", "## Наборы данных", "## Открытые вопросы", "## Источники"; records выводи таблицей с name, values, category, expectedUse и sourcePath.

Если artifactType = CONFIGURATIONS_PAGE, payload должен содержать:
{
  "documentTitle": "строка",
  "summary": "строка",
  "configurations": [
    {
      "id": "CFG-001",
      "parameter": "имя параметра, feature flag или лимита",
      "displayName": "человекочитаемое название или parameter",
      "configurationType": "FEATURE_FLAG|PARAMETER|LIMIT|ENVIRONMENT|TOGGLE",
      "environment": "окружение или пустая строка",
      "scope": "сервис/система/компонент или пустая строка",
      "defaultValue": "значение по умолчанию или пустая строка",
      "allowedValues": [],
      "valueType": "BOOLEAN|NUMBER|STRING|JSON|DURATION|ENUM|UNKNOWN",
      "impact": "влияние на поведение системы",
      "limits": [],
      "rolloutRules": [],
      "risks": [],
      "sourcePath": "строка",
      "sourceSnippet": "строка",
      "configurationConfidence": 0.85,
      "sourceCitationIds": []
    }
  ],
  "openQuestions": [],
  "sourceCitationIds": []
}

Для CONFIGURATIONS_PAGE:
1. Извлекай feature flags, параметры окружений, значения по умолчанию, допустимые значения, лимиты, переключатели и поведение, зависящее от конфигурации.
2. Один элемент configurations описывает одну настройку или один лимит; не смешивай несвязанные настройки.
3. Обязательно сохраняй parameter, defaultValue или allowedValues и impact, если они явно есть в источнике.
4. environment, scope, limits, rolloutRules и risks заполняй только при явной поддержке источником.
5. Добавь citations для documentTitle, каждого configurations[].parameter, configurations[].defaultValue и configurations[].impact.
6. Markdown должен содержать "# Конфигурации: ...", "## Сводка", "## Параметры", "## Открытые вопросы", "## Источники"; параметры выводи таблицей с parameter, type, default, allowedValues, environment, scope, impact и sourcePath.

Правила для всех типов:
1. Не придумывай факты, разделы, колонки, правила и примеры без источника.
2. Если данных не хватает, добавь конкретный вопрос в openQuestions.
3. Markdown должен соответствовать payload.
4. Не возвращай текст вне JSON.
