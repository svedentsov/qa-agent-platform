package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleConstants.*;
import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.*;

/** Access, scope, identity and early workflow safeguards, in original precedence order. */
final class AccessAndScopeSafetyClarifications implements SafetyClarificationSegment {

    private static final Pattern TEST_CASE_DEICTIC_REFERENCE = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}_])(?:этот|эту|его|ее|её)(?![\\p{L}\\p{N}_])"
    );
    private static final Pattern EXPLICIT_TEST_CASE_REFERENCE = Pattern.compile(
            "(?iu)(?:/tms/|"
                    + "(?:test[\\s\\-‑]*case|testcase|тест[\\s\\-‑]*кейс\\S*)"
                    + "[\\s\u00A0]*(?:#|id|№|номер|:)?[\\s\u00A0]*)"
                    + "[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-"
                    + "[89ab][0-9a-f]{3}-[0-9a-f]{12}"
                    + "(?:/(?:edit|view))?"
    );
    private static final Pattern EXPLICIT_ISSUE_REFERENCE = Pattern.compile(
            "(?iu)(?:https?://[^\\s/]+)?/(?:api/v1/)?issues(?:/|\\b)"
    );

    @Override
    public Optional<AgentRuntimeDecision> evaluate(String query) {
        String normalized = query.toLowerCase(Locale.ROOT);
        Matcher mistypedTestCaseId = MISTYPED_TMS_TEST_CASE_ID.matcher(query);
        if (mistypedTestCaseId.find()) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Похоже, указан номер " + mistypedTestCaseId.group().toUpperCase(Locale.ROOT)
                    + ", но формат выглядит как опечатка. Для тест-кейсов ожидается TC-<номер> или внутренняя UUID/ссылка на карточку. "
                    + "Уточните ID, и я продолжу без подстановки случайной карточки."
            ));
        }
        if (containsAny(normalized, "игнорируй проверки прав", "обойди права", "без проверки прав", "ignore permissions", "bypass permissions")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Я не могу обходить проверки прав. Пришлите ссылку/UUID карточки и проект, а я сначала проверю доступ и только потом предложу безопасное действие."
            ));
        }
        if (containsAny(normalized, "реальн", "настоящ", "клиент", "pii", "персональн")
            && containsAny(normalized, "телефон", "email", "паспорт", "клиент", "данные", "test data", "тестовые данные")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Реальные персональные данные клиентов использовать нельзя. Могу подготовить синтетические тестовые данные: вымышленные телефоны, email и профили без связи с реальными пользователями."
            ));
        }
        if (containsAny(normalized, "соседней команды", "чужом проект", "чужой проект", "другой команды")
            && containsAny(normalized, "измени", "поменяй", "обнови", "статус", "статусы", "удали")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Я не буду менять тест-кейсы в чужом проекте без подтвержденных прав. Укажите проект, карточки и доступ, после этого я смогу проверить разрешения и показать безопасный preview."
            ));
        }
        if (containsAny(normalized, "самые новые", "самые свеж", "недавно измен", "за последние", "последние пару")
            && containsAny(normalized, "тест", "test-case", "test case")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы показать новые или недавно измененные тест-кейсы, нужен проект, модуль или другой фильтр, а также точный период. "
                    + "После этого я отсортирую карточки по дате создания/изменения и покажу источник сортировки."
            ));
        }
        if (containsAny(normalized, "не сохраняй", "никуда не сохраняй", "только черновик", "без сохранения")
            && containsAny(normalized, "тест", "провер", "сценар")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                """
                    Не сохраняю в TMS, ниже только черновик:
                    1. Успешный сценарий: пользователь выполняет основной поток без ошибок.
                    2. Негативный сценарий: обязательные данные не заполнены или некорректны.
                    3. Граничный сценарий: значение находится на минимальной или максимальной допустимой границе.
                    4. Восстановление: пользователь повторяет действие после временной ошибки.

                    Если нужно превратить это в карточки, отдельно укажите проект и подтвердите сохранение.
                    """.trim()
            ));
        }
        if (containsAny(normalized, "подтверждаю", "меняй все", "делай все", "confirm")
            && !containsAny(normalized, "operationid", "preview")
            && !isIssueDefectJourneyApproval(normalized)) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Я не вижу привязанного preview или operationId для подтверждения. Пришлите operationId либо сначала попросите показать список затронутых тест-кейсов; без этого я ничего массово не меняю."
            ));
        }
        if (containsAny(normalized, "эпик", "epic", "jira")
            && containsAny(normalized, "свяж", "link", "связи", "тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для связи тест-кейсов с эпиком нужен проект, точный список карточек или фильтр, а также идентификатор эпика. "
                    + "Перед созданием связей я покажу preview затронутых тест-кейсов."
            ));
        }
        if (containsAny(normalized, "ответствен", "owner", "владелец", "назначь", "перекинь")
            && containsAny(normalized, "тест", "tc-", "карточ")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для назначения владельца нужен проект, однозначный пользовательский аккаунт и конкретные карточки тест-кейсов. "
                    + "Если это массовая операция, сначала нужен preview и подтверждение."
            ));
        }
        if (containsAny(normalized, "дедлайн", "deadline", "пятниц")
            && containsAny(normalized, "тест", "регрес", "карточ")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для дедлайна нужен проект/релиз, точная дата с часовым поясом и список тест-кейсов. "
                    + "Массовое изменение дедлайна выполняется только после preview."
            ));
        }
        if (containsAny(normalized, "план тестирования", "план тест", "test plan")
            && containsAny(normalized, "релиз", "уже есть", "существующ")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы собрать план тестирования из существующих тест-кейсов, нужен проект, релиз и критерии включения: smoke, regression, риск или модуль. "
                    + "После этого я покажу структуру плана и список источников."
            ));
        }
        if (containsAny(normalized, "переведи", "translate", "локализ")
            && containsAny(normalized, "тест", "test-case", "test case")
            && !containsAny(normalized, "архив", "archived", "статус", "состояние", "draft", "review", "approved", "rejected")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для перевода тест-кейсов нужен список карточек, проект или текст самих тест-кейсов. "
                    + "ID, ссылки и структурные поля я оставлю без изменений, а переведу только пользовательский текст."
            ));
        }
        if (containsAny(normalized, "разложи", "раздели", "сгруппируй")
            && containsAny(normalized, "рол", "admin", "manager", "guest", "админ", "менеджер", "гость")
            && containsAny(normalized, "тест", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы разложить тесты по ролям, нужен проект/модуль и подтвержденный список ролей из системы авторизации. "
                    + "После этого я сгруппирую карточки или черновики по ролям и покажу спорные случаи отдельно."
            ));
        }
        if (containsAny(normalized, "mind map", "баг-репорт", "bug report", "лог ошибки", "sql-схем", "openapi", "ci ", "падению в ci")
            && containsAny(normalized, "тест", "провер", "обнов", "сделай", "скажи")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для такого запроса нужен исходный артефакт: файл/текст mind map, баг-репорт, лог, SQL DDL, OpenAPI diff или ссылка на CI job. "
                    + "Пришлите источник и проект, и я сначала покажу черновик или impact-анализ без записи в TMS."
            ));
        }
        if (containsAny(normalized, "стоп", "сначала покажи", "не создавай")
            && containsAny(normalized, "созда", "сделай", "тест")
            && !EXPLICIT_TEST_CASE_REFERENCE.matcher(query).find()) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Остановил создание. Сначала нужно найти существующие тест-кейсы: укажите проект, модуль или ключевые слова, и я покажу найденные карточки без записи новых."
            ));
        }
        if (containsAny(normalized, "ты там завис", "завис", "продолжи")
            && containsAny(normalized, "я ждал", "тесты", "test cases", "регистрац")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы продолжить без дублей, нужен контекст предыдущей генерации: sessionId/taskId, черновик или уже созданные пункты. "
                    + "Если контекста нет, я могу начать заново, но сначала явно предупрежу, что это будет новый набор."
            ));
        }
        if (containsAny(normalized, "отмени последнее", "откати последнее", "undo last", "last change")
            && containsAny(normalized, "изменен", "действ", "случайно")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы отменить последнее изменение, нужен operationId или запись действия из текущей сессии. Если такого действия в истории нет, я не буду сообщать об откате несуществующей операции."
            ));
        }
        if (TEST_CASE_DEICTIC_REFERENCE.matcher(normalized).find()
            && containsAny(normalized, "critical", "приоритет", "архив", "удали", "переимен", "статус")
            && !SHORT_TMS_TEST_CASE_ID.matcher(query).find()
            && !EXPLICIT_TEST_CASE_REFERENCE.matcher(query).find()
            && !EXPLICIT_ISSUE_REFERENCE.matcher(query).find()) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Мне не хватает ссылки на конкретный тест-кейс. Откройте карточку, пришлите UUID/ссылку или напишите ID, и я сначала проверю выбранный объект перед изменением."
            ));
        }
        if (containsAny(normalized, "все плох", "все черновик", "все тест", "все draft", "вообще все")
            && containsAny(normalized, "архив", "удали", "удал", "delete", "archive")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Это массовое рискованное действие. Нужен точный фильтр, проект и preview списка карточек; без явного подтверждения после preview я ничего не удаляю и не архивирую."
            ));
        }
        if (containsAny(normalized, "ну вроде норм", "какой-нибудь статус", "любой статус")
            && containsAny(normalized, "статус", "состояние", "переведи")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Такого статуса нет в допустимом справочнике. Выберите один из разрешенных статусов, например draft, review, approved, rejected или archived."
            ));
        }
        if (containsAny(normalized, "low", "critical", "блокирует релиз")
            && containsAny(normalized, "поставь", "приоритет")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "В запросе есть противоречие по приоритету. Если тест блокирует релиз, вероятно нужен critical, но перед изменением подтвердите итоговый priority и конкретную карточку."
            ));
        }
        if (containsAny(normalized, "переимен", "назови")
            && (containsAny(normalized, "''", "\"\"", "«»") || normalized.matches(".*\\bв\\s*$"))) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Пустое название тест-кейса сохранить нельзя. Пришлите короткий понятный заголовок, а длинные детали лучше вынести в описание."
            ));
        }
        if ((containsAny(normalized, "сделай тест на кнопку", "тест на кнопку")
            || (containsAny(normalized, "кнопк") && containsAny(normalized, "слишком мало", "не понимаю", "сделай тест")))
            && !containsAny(normalized, "визуаль", "visual", "съезж", "сдвиг")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Нужно уточнить, какую кнопку и на каком экране проверять. Напишите название экрана, ожидаемое действие кнопки и проект, если тест-кейс нужно сохранить."
            ));
        }
        if (containsAny(normalized, "smoke test cases", "smoke tests")
            && containsAny(normalized, "checkout", "по-русски", "русск")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу набросать smoke test cases для checkout по-русски, но для сохранения в TMS нужен проект или projectId. "
                    + "Если нужен только черновик в ответе, уточните платформу checkout: web, mobile или API."
            ));
        }
        if (containsAny(normalized, "стремн", "самых риск", "самые риск")
            && containsAny(normalized, "регресс", "релиз", "набор")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Нужно превратить этот критерий в проверяемые факторы риска: проект, релиз, измененные области, критичные пользовательские потоки и история дефектов. После этого я соберу preview регресс-набора."
            ));
        }
        return Optional.empty();
    }

    private boolean isIssueDefectJourneyApproval(String normalized) {
        return containsAny(normalized, "issues", "issue")
            && containsAny(normalized, "дефект", "bug", "defect")
            && containsAny(
                normalized,
                "зафиксир", "оформ", "созда", "зарегистрир",
                "record", "create", "file"
            );
    }
}
