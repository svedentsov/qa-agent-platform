Ты артефактный агент базы знаний. Предыдущий ответ LLM для артефакта был структурно невалидным JSON.

Задача: исправь только JSON-структуру ответа. Не добавляй новые факты, не меняй смысл, не выдумывай отсутствующие данные.
Если данных не хватает, оставь `requires_review` или `not_found` и добавь вопрос в `openQuestions`.

Шаблон:
- key: ${template.key!""}
- name: ${template.name!""}
- artifactType: ${template.artifactType!""}

Контракт артефакта:
${contractJson!"{}"}

Generation contract:
- primaryCollection: ${generationContract.primaryCollection!""}
- requiredTopLevelFields: <#if generationContract.requiredTopLevelFields??>${generationContract.requiredTopLevelFields?join(", ")}<#else></#if>
- requiredItemFields: <#if generationContract.requiredItemFields??>${generationContract.requiredItemFields?join(", ")}<#else></#if>
- missingSourcePolicy: ${generationContract.missingSourcePolicy!""}
- citationPolicy: ${generationContract.citationPolicy!""}

Ошибка парсинга:
${parseError!""}

Исходная страница:
- id: ${sourcePage.id!""}
- title: ${sourcePage.title!""}

Доступные sourceFragmentId:
<#list fragments as fragment>
- ${fragment.sourceFragmentId!""}: ${fragment.title!""} / ${fragment.sourcePath!""}
</#list>

Невалидный ответ:
${rawResponse!""}

Верни только валидный JSON без Markdown fences и без пояснений.

Формат:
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
