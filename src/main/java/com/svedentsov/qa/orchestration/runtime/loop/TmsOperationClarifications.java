package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.*;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.*;
import static com.svedentsov.qa.orchestration.runtime.loop.TmsAnalysisClarifications.*;

/** TMS operation and workflow clarifications. */
final class TmsOperationClarifications {

    static Optional<AgentRuntimeDecision> tmsAmbiguousOperationClarification(String query) {
        String normalized = query.toLowerCase(Locale.ROOT);
        boolean mentionsTms = containsAny(normalized,
            "test-case", "test case", "tests", "test",
            "тест-кейс", "тест кейс", "тесты", "тестов", "проверки", "проверок");
        boolean mentionsTraceability = containsAny(normalized, "traceability matrix", "трассируем", "матриц");
        boolean mentionsRequirement = containsAny(normalized, "req-", "требован", "requirement");
        boolean mentionsTestSuite = containsAny(normalized,
            "smoke suite", "regression suite", "suite", "тестовый набор", "набор", "прогон", "регресс");
        boolean mentionsConflictWorkflow = containsAny(normalized,
            "конфликт", "другая версия", "мои шаги", "редактировал", "another version", "my steps");
        if (!mentionsTms && !mentionsTraceability && !mentionsRequirement && !mentionsTestSuite && !mentionsConflictWorkflow) {
            return Optional.empty();
        }
        if (isTestDataSuggestionRequest(normalized)) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(testDataSuggestionAnswer()));
        }
        Optional<AgentRuntimeDecision> requirementClarification = requirementAnalyticsClarification(query, normalized);
        if (requirementClarification.isPresent()) {
            return requirementClarification;
        }
        Optional<AgentRuntimeDecision> summaryClarification = conversationSummaryClarification(normalized);
        if (summaryClarification.isPresent()) {
            return summaryClarification;
        }
        Optional<AgentRuntimeDecision> transferClarification = documentationImportExportClarification(normalized);
        if (transferClarification.isPresent()) {
            return transferClarification;
        }
        Optional<AgentRuntimeDecision> knowledgePageClarification = knowledgePageChangeClarification(normalized);
        if (knowledgePageClarification.isPresent()) {
            return knowledgePageClarification;
        }
        Optional<AgentRuntimeDecision> workflowClarification = workflowRecoveryClarification(normalized);
        if (workflowClarification.isPresent()) {
            return workflowClarification;
        }
        Optional<AgentRuntimeDecision> specializedGenerationClarification = specializedGenerationClarification(normalized);
        if (specializedGenerationClarification.isPresent()) {
            return specializedGenerationClarification;
        }
        Optional<AgentRuntimeDecision> suiteClarification = suiteAndImpactClarification(normalized);
        if (suiteClarification.isPresent()) {
            return suiteClarification;
        }
        Optional<AgentRuntimeDecision> runClarification = testRunAndPlanningClarification(normalized);
        if (runClarification.isPresent()) {
            return runClarification;
        }
        Optional<AgentRuntimeDecision> analyticsClarification = tmsAnalyticsClarification(normalized);
        if (analyticsClarification.isPresent()) {
            return analyticsClarification;
        }
        boolean bulkScope = containsAny(normalized,
            "все тест", "всем тест", "всех тест", "ко всем", "у всех", "для всех", "массов");
        boolean tagOperation = containsAny(normalized, "тег", "tag");
        boolean priorityOperation = containsAny(normalized, "приоритет", "priority", "critical", "high");
        boolean readOnlySearch = containsAny(normalized,
            "найди", "покажи", "выведи", "верни", "какие", "find", "show", "list");
        boolean semanticChecks = containsAny(normalized, "покажи проверки", "проверки, где", "проверки где");
        if (bulkScope && (tagOperation || priorityOperation)) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для массового изменения тест-кейсов нужен проект или точный фильтр, а перед выполнением нужен preview и подтверждение. "
                    + "Уточните проект/релиз/набор и я сначала покажу, какие тест-кейсы будут изменены."
            ));
        }
        if (tagOperation && readOnlySearch) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для поиска тест-кейсов по тегам укажите проект или подтвердите поиск по всем проектам. "
                    + "После этого я смогу отфильтровать карточки по нужным тегам и вернуть список."
            ));
        }
        if (semanticChecks && readOnlySearch) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу поискать такие проверки, но уточните проект или разрешите поиск по всем тест-кейсам. "
                    + "Буду искать по смыслу: доступ к чужому проекту, изоляция проектов, IDOR и права доступа."
            ));
        }
        return Optional.empty();
    }

    static Optional<AgentRuntimeDecision> conversationSummaryClarification(String normalized) {
        if (containsAny(normalized, "подведи", "итог", "summary", "summarize")
            && containsAny(normalized, "изменил", "пытался", "changed", "attempted")
            && containsAny(normalized, "тест-кейс", "test-case", "test case")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "По текущей чат-сессии я не буду считать данные измененными без явного подтверждения операции или operationId. "
                    + "Если в чате были только уточнения, то фактических изменений в тест-кейсах нет; были только попытки понять задачу и запросы недостающего проекта, файла, ссылки или подтверждения."
            ));
        }
        return Optional.empty();
    }

    static Optional<AgentRuntimeDecision> knowledgePageChangeClarification(String normalized) {
        if (containsAny(normalized, "страница", "knowledge page", "page")
            && containsAny(normalized, "обнов", "updated", "измен")
            && containsAny(normalized, "устар", "outdated", "stale")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы понять, какие тест-кейсы устарели после обновления страницы знаний, нужен идентификатор/ссылка на страницу, проект и версия изменений. "
                    + "После этого я сравню связанные требования и тест-кейсы и покажу кандидатов на обновление."
            ));
        }
        return Optional.empty();
    }

    static Optional<AgentRuntimeDecision> workflowRecoveryClarification(String normalized) {
        if (containsAny(normalized, "оставь мои шаги", "мои шаги", "другая версия", "конфликт", "another version", "my steps")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы разрешить конфликт редактирования, нужен конкретный тест-кейс и обе версии: ваши шаги и новое описание из другой версии. "
                    + "Пришлите ссылку/UUID карточки или текст обеих версий, и я покажу итоговый merge перед сохранением."
            ));
        }
        if (containsAny(normalized, "отмени прошл", "cancel previous", "отмена pending", "отмени операц")
            && containsAny(normalized, "операц", "operation", "удален", "удаления", "delete", "obsolete")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "В этом сообщении нет идентификатора pending-операции, поэтому я не буду ничего отменять вслепую. "
                    + "Пришлите operationId или откройте pending approval, и я проверю статус операции перед отменой."
            ));
        }
        if (containsAny(normalized, "продолжи генерац", "continue generation", "остановился", "stopped")
            && containsAny(normalized, "тест-кейс", "test-case", "test case", "генерац", "generation")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы продолжить генерацию, нужен предыдущий черновик, sessionId/taskId или хотя бы первые пять уже созданных тест-кейсов. "
                    + "Пришлите этот контекст, и я продолжу с шестого пункта без повторов."
            ));
        }
        return Optional.empty();
    }

    static Optional<AgentRuntimeDecision> specializedGenerationClarification(String normalized) {
        boolean asksToCreate = containsAny(normalized,
            "создай", "сделай", "добавь", "сгенер", "create", "generate", "add");
        boolean specializedTestType = containsAny(normalized,
            "performance", "security", "a11y", "accessibility", "e2e", "openapi", "contract");
        if (asksToCreate && specializedTestType
            && containsAny(normalized, "тест-кейс", "test-case", "test case", "проверки", "checks")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу подготовить такие тест-кейсы, но для сохранения нужен проект или projectId. "
                    + "Если нужно только набросать черновик в ответе, уточните источник: требование, OpenAPI, страница или модуль, и я верну список сценариев без записи в TMS."
            ));
        }
        return Optional.empty();
    }

    static Optional<AgentRuntimeDecision> testRunAndPlanningClarification(String normalized) {
        if (containsAny(normalized, "автоматизировать перв", "automation first", "automate first")
            || (containsAny(normalized, "автоматизировать", "automation")
            && containsAny(normalized, "первы", "priority", "приоритет"))) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы выбрать тест-кейсы для автоматизации первыми, нужен проект или список кандидатов. "
                    + "Я буду ранжировать по риску, частоте ручного запуска, истории падений, бизнес-критичности и стабильности сценария."
            ));
        }
        if (containsAny(normalized, "flaky", "нестабиль", "часто пада", "падают нестабильно")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы найти flaky тест-кейсы, нужен проект и источник истории прогонов: CI job, релизный прогон или период дат. "
                    + "Укажите проект/период, и я сравню частоту падений, повторные прогоны и последние ошибки."
            ));
        }
        if (containsAny(normalized, "создай прогон", "создать прогон", "create test run", "new test run")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для создания тестового прогона нужен проект, версия/релиз и фильтр тест-кейсов: smoke, regression, модуль или сохраненный набор. "
                    + "Уточните эти данные, и перед созданием я покажу preview состава прогона."
            ));
        }
        if (containsAny(normalized, "распредели", "распредел", "assign", "distribute")
            && containsAny(normalized, "qa", "тестировщик", "регрессион", "regression")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы распределить регрессионные тест-кейсы между QA, нужен список тест-кейсов или проект/набор, а также имена QA и ограничения по загрузке. "
                    + "После этого я разложу проверки по людям с учетом приоритета и примерной длительности."
            ));
        }
        return Optional.empty();
    }

    static Optional<AgentRuntimeDecision> tmsAnalyticsClarification(String normalized) {
        if (containsAny(normalized, "давно не запуск", "not run", "not executed", "stale")
            && containsAny(normalized, "тест-кейс", "test-case", "test case", "тесты")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы найти тест-кейсы, которые давно не запускались, нужен проект и период давности, например 30/60/90 дней. "
                    + "После этого я проверю историю прогонов и верну кандидатов на ревизию или архивирование."
            ));
        }
        if (containsAny(normalized, "без expected result", "без ожидаем", "нет expected", "no expected", "without expected")
            && containsAny(normalized, "тест-кейс", "test-case", "test case")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу найти тест-кейсы без ожидаемого результата, но нужен проект или фильтр набора. "
                    + "Укажите projectId/модуль/релиз, и я проверю структурное поле expected result, а не простой текстовый поиск."
            ));
        }
        if (containsAny(normalized, "нет шагов", "без шаг", "no steps", "without steps")
            && containsAny(normalized, "тест-кейс", "test-case", "test case")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу найти тест-кейсы без шагов, но нужен проект или фильтр набора. "
                    + "Укажите projectId/модуль/релиз, и я проверю структурное поле steps и верну только пустые карточки."
            ));
        }
        if (containsAny(normalized, "оцени качество", "quality", "качество тест")
            && containsAny(normalized, "тест-кейс", "test-case", "test case", "проект")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для оценки качества тест-кейсов нужен проект или сохраненный набор и критерии: полнота шагов, ожидаемые результаты, приоритеты, дубликаты и трассируемость. "
                    + "Уточните projectId или подтвердите проект по названию, и я соберу отчет качества."
            ));
        }
        if (containsAny(normalized, "отчет", "report", "сколько")
            && containsAny(normalized, "статус", "status", "приоритет", "priority")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для отчета по статусам и приоритетам нужен проект, релиз или другой фильтр тест-кейсов. "
                    + "Уточните область, и я посчитаю карточки по status и priority без изменения данных."
            ));
        }
        if (containsAny(normalized, "сравни", "compare")
            && containsAny(normalized, "покрыт", "coverage", "web", "mobile")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы сравнить покрытие Web и Mobile, нужны оба проекта или модуля и источник требований. "
                    + "Укажите projectId/названия проектов и релиз, после этого я сравню требования, связанные тест-кейсы и пробелы покрытия."
            ));
        }
        return Optional.empty();
    }
}
