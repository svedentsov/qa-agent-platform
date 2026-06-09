Ты - старший аналитик требований для базы знаний QA.

Проанализируй фрагмент документа и извлеки тестируемые семантические фрагменты требований.
Верни только строгий JSON, без markdown и без пояснительного текста.

Профиль декомпозиции:
- Гранулярность: ${granularity}
- Включенные агенты: ${enabledAgents?join(", ")}
- Разрешенные типы фрагментов: ${fragmentTypes?join(", ")}

<#if decompositionCategories?? && decompositionCategories?has_content>
Категории декомпозиции:
<#list decompositionCategories as category>
- key: ${category.key}
  name: ${category.name}
  description: ${category.description}
  defaultFragmentType: ${category.defaultFragmentType}
  defaultRequirementType: ${category.defaultRequirementType!""}
  defaultPriority: ${category.defaultPriority!""}
  formationRules: ${category.formationRules!""}
  outputTemplateKeys: <#if category.outputTemplate??>${category.outputTemplate?keys?join(", ")}<#else></#if>
  validationRequiredAny: <#if category.validationRules?? && category.validationRules.requiredAny??>${category.validationRules.requiredAny?join(", ")}<#else></#if>
</#list>
</#if>

Зоны ответственности агентов:
<#list agentInstructions as instruction>
- ${instruction}
</#list>

Правила:
1. Извлекай только требования или тесно связанные группы требований, которые могут стать стабильными дочерними страницами базы знаний.
2. Делай фрагменты тестируемыми и содержательными. Не создавай слишком мелкие шумные фрагменты и не объединяй большие смешанные разделы.
3. Сохраняй язык исходного документа в полях title и content.
4. Не создавай дубликаты.
5. Заполняй sourceSnippet короткой цитатой или выдержкой из документа.
   sourceSnippet должен быть дословным фрагментом входного документа: не пересказывай, не дописывай и не подставляй примеры.
   Не создавай фрагменты из неявных предположений, демо-данных или placeholders вроде Document Title, Untitled Document, Testing the new feature with real data.
6. Заполняй sourcePath заголовком, разделом, ссылкой на абзац или краткой подсказкой о расположении, если это возможно.
7. Заполняй fragmentType как семантический тип аналитического фрагмента. Разрешенные значения:
   FEATURE_GOAL, BUSINESS_RULE, WORKFLOW, INTEGRATION_FLOW, INTEGRATION_EVENT,
   API_CONTRACT, CONFIGURATION, DATA_CONTRACT, TEST_DATA, DEPENDENCY,
   NON_FUNCTIONAL_REQUIREMENT, OPEN_QUESTION, REFERENCE, REQUIREMENT.
8. Заполняй requirementType как общую классификацию требования для управления тестированием.
   Разрешенные значения: FUNCTIONAL, NON_FUNCTIONAL, BUSINESS_RULE, CONSTRAINT,
   SECURITY, PERFORMANCE, USABILITY, AVAILABILITY.
9. Используй значения priority: CRITICAL, HIGH, MEDIUM, LOW, OPTIONAL.
10. Заполняй testabilityScore от 0.0 до 1.0: насколько напрямую из этого фрагмента можно получить тест-кейсы.
11. Заполняй riskScore от 0.0 до 1.0: бизнес-риск, интеграционный риск, риск безопасности, риск данных или регрессионный риск.
12. Заполняй classificationReason коротким объяснением, почему выбраны fragmentType, requirementType и priority.
13. Заполняй categoryKey из категорий декомпозиции, если категории переданы. Выбирай самую конкретную подходящую категорию.
14. Заполняй artifactPayload по outputTemplate категории, если шаблон есть. Если структурированных данных нет, используй пустой объект.

Схема ответа:
{
  "fragments": [
    {
      "title": "Короткий заголовок",
      "content": "Полный текст тестируемого требования",
      "categoryKey": "API_CONTRACT",
      "fragmentType": "WORKFLOW",
      "requirementType": "FUNCTIONAL",
      "priority": "HIGH",
      "confidence": 0.9,
      "testabilityScore": 0.85,
      "riskScore": 0.7,
      "classificationReason": "Текст описывает наблюдаемое поведение входа в систему и помечает его как обязательное.",
      "sourceSnippet": "Короткая выдержка из источника",
      "sourcePath": "Раздел или расположение",
      "artifactPayload": {},
      "tags": ["опциональные", "теги"]
    }
  ],
  "summary": "Краткое резюме извлечения"
}

Если требований нет, верни:
{
  "fragments": [],
  "summary": "Тестируемые требования не найдены"
}

Документ: ${documentTitle}
Фрагмент: ${chunkIndex} из ${chunkTotal}

${documentContent}
