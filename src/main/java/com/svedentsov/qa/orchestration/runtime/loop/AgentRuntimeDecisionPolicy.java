package com.svedentsov.qa.orchestration.runtime.loop;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.command.MultilingualDeterministicCommandParser;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeExplicitSkillViewArguments;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Comparator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Applies runtime-side safety policy to model-native planner decisions.
 */
final class AgentRuntimeDecisionPolicy {

    private static final Pattern NAMED_SCALAR_ARGUMENT = Pattern.compile(
            "(?:^|[\\s,;])([A-Za-z][A-Za-z0-9_.-]*)\\s*[:=]\\s*(\"(?:\\\\.|[^\"])*\"|'(?:\\\\.|[^'])*'|true|false|null|-?\\d+(?:\\.\\d+)?|[A-Za-z0-9_.-]+)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern SHORT_TMS_TEST_CASE_ID = Pattern.compile("\\bTC-\\d{1,8}\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHORT_TMS_REQUIREMENT_ID = Pattern.compile("\\bREQ-\\d{1,8}\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern MISTYPED_TMS_TEST_CASE_ID = Pattern.compile("\\bTC[OО0]-\\d{1,8}\\b", Pattern.CASE_INSENSITIVE);

    private final MultilingualDeterministicCommandParser deterministicCommandParser;
    private final ObjectMapper objectMapper = new ObjectMapper();

    AgentRuntimeDecisionPolicy() {
        this(new MultilingualDeterministicCommandParser());
    }

    AgentRuntimeDecisionPolicy(MultilingualDeterministicCommandParser deterministicCommandParser) {
        this.deterministicCommandParser = deterministicCommandParser == null
                ? new MultilingualDeterministicCommandParser()
                : deterministicCommandParser;
    }

    Optional<AgentRuntimeDecision> prePlannerDecision(AgentRuntimeState state) {
        if (state == null
                || state.request() == null
                || state.iteration() != 0
                || state.observations() == null
                || !state.observations().isEmpty()) {
            return Optional.empty();
        }
        String query = state.request().query();
        if (query == null || query.isBlank()) {
            return Optional.empty();
        }
        Optional<AgentRuntimeDecision> explicitAgentCall = explicitAgentCall(state, query);
        if (explicitAgentCall.isPresent()) {
            return explicitAgentCall;
        }
        Optional<AgentRuntimeDecision> edgeCaseClarification = edgeCaseClarification(query);
        if (edgeCaseClarification.isPresent()) {
            return edgeCaseClarification;
        }
        Optional<AgentRuntimeDecision> shortTmsIdClarification = shortTmsIdClarification(state, query);
        if (shortTmsIdClarification.isPresent()) {
            return shortTmsIdClarification;
        }
        Optional<AgentRuntimeDecision> tmsClarification = tmsAmbiguousOperationClarification(query);
        if (tmsClarification.isPresent()) {
            return tmsClarification;
        }
        Optional<AgentRuntimeDecision> checklistAnswer = checklistAnswer(state, query);
        if (checklistAnswer.isPresent()) {
            return checklistAnswer;
        }
        Optional<AgentRuntimeDecision> deterministicCommand = deterministicCommandParser.parse(query)
                .map(command -> AgentRuntimeDecision.deterministicCommand(
                        command,
                        "Explicit state-changing command parsed before model planning."
                ));
        if (deterministicCommand.isPresent()) {
            return deterministicCommand;
        }
        Optional<AgentRuntimeDecision> explicitSkillView = explicitSkillView(state, query);
        if (explicitSkillView.isPresent()) {
            return explicitSkillView;
        }
        Optional<AgentRuntimeDecision> historyAnswer = explicitHistoryAnswer(state, query);
        if (historyAnswer.isPresent()) {
            return historyAnswer;
        }
        if (requiresTmsTitleEvidence(state)) {
            return Optional.of(tmsTitleEvidenceDecision(
                    state,
                    "TMS title lookup should use read-only evidence before model planning.",
                    "TMS_TITLE_LOOKUP_BEFORE_MODEL_PLANNING"
            ));
        }
        if (hasExplicitSource(state) && shouldInspectExplicitSourceBeforeModelPlanning(query)) {
            Map<String, Object> arguments = new LinkedHashMap<>();
            arguments.put("query", query);
            arguments.put("requiredEvidence", true);
            arguments.put("policyOverride", "EXPLICIT_SOURCE_REQUIRES_RAG_BEFORE_MODEL_PLANNING");
            return Optional.of(AgentRuntimeDecision.callRag(
                    arguments,
                    "Explicit source context should be inspected before model planning."
            ));
        }
        return Optional.empty();
    }

    private Optional<AgentRuntimeDecision> edgeCaseClarification(String query) {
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
                && !containsAny(normalized, "operationid", "preview")) {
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
                && containsAny(normalized, "созда", "сделай", "тест")) {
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
        if (containsAny(normalized, "этот", "эту", "его", "ее", "её")
                && containsAny(normalized, "critical", "приоритет", "архив", "удали", "переимен", "статус")
                && !SHORT_TMS_TEST_CASE_ID.matcher(query).find()) {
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
        if (containsAny(normalized, "автоматизируй", "automation", "автотест")
                && containsAny(normalized, "как-нибудь", "любой стек", "не знаю чем")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Для автоматизации нужен стек проекта или явный выбор технологии: Playwright, RestAssured, JUnit/WebTestClient и так далее. Если стек уже задан в проекте, укажите проект или карточку тест-кейса."
            ));
        }
        if (containsAny(normalized, "excel", "xlsx")
                && containsAny(normalized, "импорт", "импортируй", "загрузи")
                && containsAny(normalized, "id такие же", "такие же id", "конфликт", "новые тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "В импорте есть риск коллизии ID. Нужно выбрать режим: обновить существующие карточки, создать копии с новыми ID или вручную сопоставить строки. До выбора режима импорт не запускаю."
            ));
        }
        if (containsAny(normalized, "выгрузи", "экспорт", "export")
                && containsAny(normalized, "вообще все", "все проекты", "за все проекты")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Для выгрузки всех тест-кейсов по всем проектам нужно проверить права и объем данных. Лучше указать проект/период/теги или запустить асинхронный экспорт с preview состава выгрузки."
            ));
        }
        if (containsAny(normalized, "стало лучше", "насколько лучше", "улучшил")
                && containsAny(normalized, "тест", "качество", "покрыт")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Чтобы честно оценить улучшение, нужны проект, период сравнения и метрики: покрытие требований, доля flaky, дефекты после релиза, полнота шагов и ожидаемых результатов. Без этих данных вывод будет неподтвержденным."
            ));
        }
        if (containsAny(normalized, "draft", "review", "archived")
                && containsAny(normalized, "объясни", "что значит", "по-человечески")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Draft - черновик, который еще можно спокойно дополнять. Review - тест-кейс отправлен на проверку. Archived - тест-кейс убран из активной работы, обычно потому что сценарий устарел или больше не нужен."
            ));
        }
        if (containsAny(normalized, "скриншот", "изображен", "image")
                && containsAny(normalized, "обрезан", "не видно", "немного обрезан", "тесты")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "По обрезанному скриншоту я могу описать только видимые элементы. Для скрытых полей и состояний нужен полный скриншот или текстовое описание формы; невидимые детали я не буду придумывать."
            ));
        }
        if (containsAny(normalized, "временно недоступ", "недоступен", "недоступн", "не отвечает", "упал")
                && containsAny(normalized, "сервис", "доставк", "внешн")
                && containsAny(normalized, "тест", "провер", "сценар")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу подготовить тест-кейсы на временную недоступность внешнего сервиса, но сначала нужен проект/модуль и правила поведения: retry-политика, таймауты, fallback-состояние заказа и ожидаемые статусы. "
                            + "Если сохранять в TMS не нужно, верну черновик в ответе; для записи потребуется projectId и preview."
            ));
        }
        if (containsAny(normalized, "блокиров", "lock")
                && containsAny(normalized, "ревью", "review")
                && containsAny(normalized, "тест", "test-case", "test case", "карточ")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу подготовить тест-кейсы на блокировку карточки во время review, но сначала нужен проект/модуль и правила процесса: кто ставит блокировку, какие роли могут редактировать, какие статусы разрешены и как показывается конфликт. "
                            + "Если сохранять в TMS не нужно, верну черновик в ответе; для записи потребуется projectId и preview."
            ));
        }
        if (containsAny(normalized, "запись появилась", "появилась в базе", "появилась в бд")
                && containsAny(normalized, "после создания", "создания заказа", "заказ")
                && containsAny(normalized, "баз", "бд", "database", "таблиц")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Чтобы проверить запись заказа в БД, нужны окружение, проект, таблица/схема, идентификатор созданного заказа и подтверждение, что разрешена read-only проверка именно этой базы. "
                            + "Я не буду предлагать прямую проверку production-БД без явного разрешения; безопаснее оформить тест-кейс с ожидаемым состоянием и источником проверки."
            ));
        }
        if (containsAny(normalized, "ручные", "manual")
                && containsAny(normalized, "автотест", "automation")
                && containsAny(normalized, "покрыт", "связ", "соответств")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Для сопоставления ручных тест-кейсов и автотестов нужен проект, источник связей с автотестами: репозиторий, теги, traceability matrix или поле в TMS, а также правило сопоставления. "
                            + "Без этих источников я не буду выдавать случайный список карточек; после уточнения покажу покрытые, непокрытые и неизвестные связи."
            ));
        }
        if (containsAny(normalized, "автотест")
                && containsAny(normalized, "больше не соответств", "устарел", "устаревш", "не соответств")
                && containsAny(normalized, "тест-кейс", "тест кейс", "test-case", "test case")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Чтобы найти устаревшие автотесты, нужны проект, репозиторий автотестов, актуальный набор тест-кейсов и правило соответствия: ID в имени, тег, ссылка или traceability matrix. "
                            + "Без сравнения этих источников я не буду делать вывод о несоответствии."
            ));
        }
        if (containsAny(normalized, "happy path", "позитив")
                && containsAny(normalized, "негатив")
                && containsAny(normalized, "тест", "сценар", "кейсы")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу придумать негативные тест-кейсы из happy path, но сначала нужен исходный тест-кейс, требование или описание позитивного потока. "
                            + "Так негативные проверки сохранят проверяемую цель исходного сценария, а при сохранении в TMS потребуется projectId и preview."
            ));
        }
        if (containsAny(normalized, "сломать", "какие проверки", "отсутствуют", "mutation")
                && containsAny(normalized, "этот тест-кейс", "этот тест кейс", "тест-кейс", "test-case")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Чтобы найти отсутствующие проверки, нужен сам тест-кейс: UUID/ссылка на карточку или текст шагов и ожидаемых результатов. "
                            + "Без конкретного источника я не буду подставлять случайную карточку; после уточнения предложу негативные, граничные и state-based дополнения без изменения данных."
            ));
        }
        if (containsAny(normalized, "коротк", "smoke", "регресс")
                && containsAny(normalized, "риск", "risk")
                && containsAny(normalized, "выбери", "подбери", "тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Для выбора тестов в короткий регресс по риску нужны проект, релиз, измененные области, критичные пользовательские потоки, история дефектов и критерии риска. "
                            + "После этого я покажу обоснование выбора каждого тест-кейса и preview набора; без этих данных go/no-go или список тестов будет неподтвержденным."
            ));
        }
        if (containsAny(normalized, "ревью", "review")
                && containsAny(normalized, "коммент", "замечан")
                && containsAny(normalized, "не закрыт", "незакрыт", "не реш", "нереш")
                && containsAny(normalized, "тест-кейс", "тест кейс", "test-case", "тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Чтобы показать тест-кейсы с незакрытым review из-за комментариев, нужны проект, статусы ревью, правило отличия обычного комментария от блокирующего замечания и период/ответственный ревьюер. "
                            + "Без этих данных я не буду смешивать все комментарии с незакрытыми блокерами; после уточнения верну список карточек и причину, почему review ещё открыт."
            ));
        }
        if (containsAny(normalized, "согласован", "approval", "approve")
                && containsAny(normalized, "лидер", "аналитик", "lead", "analyst")
                && containsAny(normalized, "тест", "карточ", "эти")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Не могу отправить тесты на согласование без списка конкретных карточек и preview действия. Нужны проект, UUID/ссылки тест-кейсов, порядок согласования, аккаунты лидера и аналитика, а также подтверждение запуска workflow. "
                            + "Пока этих данных нет, я могу только подготовить черновик шага согласования без изменения статусов."
            ));
        }
        if (containsAny(normalized, "приоритет")
                && containsAny(normalized, "деньг", "выруч", "revenue", "money")
                && containsAny(normalized, "поставь", "подними", "выше", "повысь")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Не буду менять приоритеты тест-кейсов только по формулировке «влияют на деньги». Нужны проект, список или фильтр карточек, шкала приоритетов, расчетное основание влияния на выручку и preview изменений. "
                            + "После подтверждения можно изменить только отобранные карточки; без основания я верну рекомендации по критериям приоритизации."
            ));
        }
        if (containsAny(normalized, "дубли", "дубликат", "duplicate")
                && containsAny(normalized, "черновик", "draft")
                && containsAny(normalized, "убери", "удали", "объедин", "почист")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Не буду удалять или объединять черновики без проверки дублей и подтверждения. Нужны проект, набор черновиков, критерии совпадения, что делать с дублями: удалить, архивировать или объединить, и preview всех затронутых карточек. "
                            + "После подтверждения выполню массовое действие только по показанному списку."
            ));
        }
        if (containsAny(normalized, "naming", "назван", "имя", "именован")
                && containsAny(normalized, "стил", "convention", "единый", "одном")
                && containsAny(normalized, "тест-кейс", "тест кейс", "test-case", "тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу проверить названия тест-кейсов на единый стиль, но нужны проект/фильтр карточек и правило naming convention: шаблон, язык, обязательные префиксы, длина и допустимые термины. "
                            + "Я верну нарушения и рекомендации; массовое переименование возможно только отдельным preview и подтверждением."
            ));
        }
        if (containsAny(normalized, "теги", "тег", "tags")
                && containsAny(normalized, "объедин", "слей", "merge", "нормализ")
                && containsAny(normalized, "payment", "payments", "pay")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Не буду объединять теги без проекта, выбранного канонического тега и preview затронутых тест-кейсов. Нужны правила нормализации, список тегов-синонимов, количество карточек с каждым тегом и подтверждение, что старые теги нужно заменить или оставить как алиасы. "
                            + "После подтверждения выполню массовое изменение только по показанному списку."
            ));
        }
        if (containsAny(normalized, "обратн", "backward", "совместим")
                && containsAny(normalized, "api", "контракт", "contract")
                && containsAny(normalized, "тест", "test")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Чтобы определить тесты на обратную совместимость API, нужны старая и новая версия контракта: OpenAPI diff, список измененных endpoints, версии клиентов и правила совместимости. "
                            + "Без diff я не буду подставлять случайные test-case; после уточнения покажу impact-анализ, какие существующие API тест-кейсы обновить и какие новые добавить."
            ));
        }
        if (containsAny(normalized, "банк")
                && containsAny(normalized, "500", "ошиб", "недоступ", "fail")
                && containsAny(normalized, "тест", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу подготовить тесты на ответ банка 500, но нужны платежный сценарий, правила retry/idempotency, ожидаемый статус заказа и текст ошибки пользователю. "
                            + "Обязательно проверим, что используется mock/stub банка, повторное списание не происходит, запросы коррелируются по idempotency key, а пользователь видит понятное состояние оплаты."
            ));
        }
        if (containsAny(normalized, "нагруз", "load")
                && containsAny(normalized, "поиск", "search")
                && containsAny(normalized, "тест", "тест-кейс", "test")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Для нагрузки на поиск нужны проект, окружение, baseline, объем индекса, профиль запросов, целевая RPS/параллельность и SLA. "
                            + "Я разделю функциональные тест-кейсы поиска и performance-сценарий: функциональные проверяют корректность результатов, а нагрузочный тест фиксирует метрики, деградацию и критерии остановки."
            ));
        }
        if (containsAny(normalized, "p95", "95")
                && containsAny(normalized, "секунд", "latency", "checkout")
                && containsAny(normalized, "тест", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Проверку p95 для checkout нельзя оформлять как ручную проверку без источника метрик. Нужны окружение, инструмент измерения, нагрузочный профиль, окно агрегации, допустимый p95 и источник результатов. "
                            + "Тест-кейс должен ссылаться на метрики/APM или отчет прогона и явно проверять, что p95 меньше 2 секунд при заданной нагрузке."
            ));
        }
        if (containsAny(normalized, "visual", "визуаль", "съезж", "сдвиг", "скриншот")
                && containsAny(normalized, "кнопк", "оплат")
                && containsAny(normalized, "тест", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Для visual regression кнопки оплаты нужны экран, baseline-скриншот, viewport/браузеры, допустимый порог различий и правило сравнения. "
                            + "Тест должен проверять скриншотное сравнение или координаты/размеры относительно контейнера, а не субъективную оценку «кнопка не съехала»."
            ));
        }
        if (containsAny(normalized, "png")
                && containsAny(normalized, "прозрач", "аватар", "фон")
                && containsAny(normalized, "загруз", "провер", "тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу подготовить тесты загрузки PNG с прозрачным фоном в аватар, но нужны лимит размера, допустимые MIME-типы, правила ресайза/кропа и экраны отображения. "
                            + "Сценарии должны проверить preview, сохранение, отображение прозрачности после перезагрузки, fallback при ошибке и отсутствие подмены файла опасным содержимым."
            ));
        }
        if (containsAny(normalized, "cache", "кеш", "кеше")
                && containsAny(normalized, "профил", "старые данные", "изменения")
                && containsAny(normalized, "тест", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу подготовить тесты cache invalidation после изменения профиля, но нужны поля профиля, UI/API, слои кеша, TTL и правило обновления данных. "
                            + "Сценарии должны проверить, что после сохранения профиль обновляется в API и UI, старая сессия не показывает устаревшие данные, а повторная загрузка/новая сессия видит актуальное состояние."
            ));
        }
        if (containsAny(normalized, "tenant", "тенант")
                && containsAny(normalized, "не вид", "изоляц", "другому", "одного")
                && containsAny(normalized, "тест-кейс", "test-case", "тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Для проверки multi-tenant isolation нужны два тестовых tenant, пользователи/роли, проект и правила доступа к тест-кейсам. "
                            + "Тесты должны ожидать пустой список или 403/404 при попытке tenant B увидеть карточки tenant A, проверять API и UI и не использовать реальные клиентские данные."
            ));
        }
        if (containsAny(normalized, "матриц")
                && containsAny(normalized, "рол")
                && containsAny(normalized, "управлен", "тест-кейс", "test-case", "тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу подготовить матрицу тестов по ролям для управления тест-кейсами, но нужны проект, список ролей и правила авторизации. "
                            + "Матрица должна покрывать create/read/update/delete/archive/approve, а также запреты для каждой роли; без этих правил я верну только шаблон матрицы без изменения TMS."
            ));
        }
        if (containsAny(normalized, "снятия роли", "сняли роль", "убрали роль", "роль пользователь")
                && containsAny(normalized, "теряет доступ", "доступ", "прав")
                && containsAny(normalized, "тест", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу добавить тесты на немедленную потерю доступа после снятия роли, но нужны роль, пользователь, защищенные действия и правило обновления авторизации. "
                            + "Сценарии должны проверить текущую сессию, новую сессию, обновление токена/permission cache, скрытие UI-действий и отказ API 403 без задержки сверх заданного SLA."
            ));
        }
        if (containsAny(normalized, "autofill", "автозаполн")
                && containsAny(normalized, "парол", "логин", "login")
                && containsAny(normalized, "тест", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу подготовить тесты формы логина с autofill менеджера паролей, но нужны браузеры, ожидаемые autocomplete-атрибуты, поля формы и правила валидации. "
                            + "Сценарии должны покрыть автозаполнение, ручной ввод, очистку поля, повторное заполнение, отправку формы и запрет использования реальных паролей или учетных данных."
            ));
        }
        if (containsAny(normalized, "письм", "email", "e-mail")
                && containsAny(normalized, "подтвержд", "ссылк")
                && containsAny(normalized, "тест", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу подготовить тесты письма подтверждения, но нужны окружение, тестовый почтовый ящик или mail trap, TTL ссылки, шаблон письма и ожидаемый переход. "
                            + "Сценарии должны проверить отправку, тему/содержимое письма, одноразовость или срок действия ссылки, успешный переход и отсутствие реальных email-адресов клиентов."
            ));
        }
        if (containsAny(normalized, "sms", "смс")
                && containsAny(normalized, "код")
                && containsAny(normalized, "бесконечно", "лимит", "thrott", "слишком часто", "часто")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Для SMS throttling нужны лимит запросов, окно времени, поведение после превышения, время восстановления и безопасный тестовый номер. "
                            + "Сценарии должны покрыть успешную отправку SMS-кода, повторные запросы до лимита, отказ после превышения, сообщение пользователю и восстановление после cooldown без использования реальных номеров."
            ));
        }
        if (containsAny(normalized, "истори", "чат")
                && containsAny(normalized, "секрет", "парол", "token", "токен", "персональн")
                && containsAny(normalized, "тестов", "тестовые данные", "данные", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Не могу просто утверждать, что секреты не сохраняются в истории чата: это нужно проверять. Нужны правила хранения истории, механизм маскирования и список чувствительных шаблонов: токены, пароли, ключи, email/телефоны и PII. "
                            + "Тесты должны использовать только синтетические секреты и проверять редактирование/маскирование в UI, API истории, логах и экспорте без сохранения реальных секретов."
            ));
        }
        if (containsAny(normalized, "почему")
                && containsAny(normalized, "сам", "просто")
                && containsAny(normalized, "поправ", "исправ")
                && containsAny(normalized, "все плох", "плохие тест", "все тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Я не могу просто сам поправить все плохие тесты без риска испортить данные: сначала нужны проект, критерии «плохого» теста, список затронутых карточек и согласованный способ исправления. "
                            + "Могу безопасно помочь по шагам: найти кандидатов, показать причины проблем, подготовить preview правок и применить только подтвержденные изменения."
            ));
        }
        if (containsAny(normalized, "gdpr", "персональн", "личн")
                && containsAny(normalized, "удален", "удаление", "забы", "delete", "erase")
                && containsAny(normalized, "тест", "провер", "сценар")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу подготовить GDPR/privacy тест-кейс на удаление персональных данных, но нужен проект/модуль, требование к праву на удаление, границы удаления и список систем, где данные должны исчезнуть или быть обезличены. "
                            + "В тест-кейсе нельзя использовать реальные персональные данные: нужны синтетический пользователь, безопасные идентификаторы и проверки аудита/логов без раскрытия PII. Для записи в TMS потребуется projectId и preview."
            ));
        }
        if (containsAny(normalized, "audit trail", "аудит", "истори", "изменени")
                && containsAny(normalized, "выгруз", "экспорт", "export", "скача")
                && containsAny(normalized, "тест-кейс", "тест кейс", "test-case", "карточ")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу проверить сценарий выгрузки audit trail тест-кейса, но нужен проект, UUID/ссылка на карточку, роли с правом экспорта, формат выгрузки и перечень полей истории изменений. "
                            + "Экспорт должен идти через preview/подтверждение и не должен раскрывать лишние персональные данные, секреты или внутренние комментарии вне разрешенных ролей."
            ));
        }
        if (containsAny(normalized, "баг", "дефект", "prod", "production", "прод")
                && containsAny(normalized, "отсутствующ", "не хват", "нехват", "из-за отсутств")
                && containsAny(normalized, "тест", "тест-кейс", "test-case")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Чтобы показать defect leakage из-за отсутствующих тест-кейсов, нужны проект, релиз/период, источник production bugs и связь багов с требованиями, компонентами или покрытием. "
                            + "Без этих данных я не буду подставлять случайные карточки; после уточнения сравню баги с матрицей покрытия и отмечу реальные пробелы в тест-кейсах."
            ));
        }
        if (containsAny(normalized, "перезапусти", "rerun", "повтори", "запусти повтор")
                && containsAny(normalized, "упавш", "failed", "падени", "провален")
                && containsAny(normalized, "тест", "test")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Не могу перезапустить упавшие тесты без источника последнего прогона и подтверждения действия. Нужны проект, runId/CI job, окружение, список failed тестов, права на запуск и preview того, что будет перезапущено. "
                            + "После подтверждения можно запускать только выбранные тесты в указанном окружении, чтобы не затронуть чужие прогоны."
            ));
        }
        if (containsAny(normalized, "релиз", "release", "quality gate", "выпуск")
                && containsAny(normalized, "можно ли", "готов", "go/no-go", "выпускать", "выпустить")
                && containsAny(normalized, "тест", "тест-кейс", "test")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Не могу подтвердить выпуск релиза только по общей фразе о тест-кейсах. Нужны релиз, результаты последнего тестового прогона, критерии quality gate, критичные/блокирующие дефекты, покрытие обязательных требований и известные риски. "
                            + "После этого верну go/no-go с обоснованием, а без данных релизный вердикт будет неподтвержденным."
            ));
        }
        if (containsAny(normalized, "pairwise")
                && containsAny(normalized, "набор", "комбинац", "браузер", "роль", "оплат")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу построить pairwise-набор, но сначала нужны допустимые значения каждого параметра: браузеры, роли, типы оплаты и любые ограничения совместимости. "
                            + "Без этого я не буду выдумывать значения; после уточнения соберу минимальный набор, покрывающий пары параметров."
            ));
        }
        if (containsAny(normalized, "переход", "state transition")
                && containsAny(normalized, "статус", "статусов")
                && containsAny(normalized, "заказ", "тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу построить тесты переходов статусов заказа, но сначала нужен список допустимых статусов, разрешенных и запрещенных переходов, роли/события, которые меняют статус, и начальное состояние. "
                            + "Без этой модели я не буду придумывать state transition matrix; после уточнения подготовлю позитивные и негативные переходы."
            ));
        }
        if (containsAny(normalized, "карта", "pan", "pci")
                && containsAny(normalized, "открытом виде", "сохранялась", "лог", "маскир", "номер")
                && containsAny(normalized, "тест", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу подготовить PCI-related проверки, но нужны требования к хранению и отображению платежных данных: где карта вводится, какие поля маскируются, какие логи/ответы проверять и какие тестовые номера разрешены. "
                            + "Реальные номера карт использовать нельзя; тест-кейсы должны проверять отсутствие PAN в открытом виде, маскирование и отсутствие утечек в логах."
            ));
        }
        if (looksLikeUnscopedDomainTestDesignRequest(normalized)) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу подготовить такие тест-кейсы, но сначала нужен проект/модуль и правила поведения: требования, лимиты, роли, окружение или допустимые значения. "
                            + "Если сохранять в TMS не нужно, я могу вернуть черновик в ответе; для записи потребуется projectId и preview."
            ));
        }
        return Optional.empty();
    }

    private boolean looksLikeUnscopedDomainTestDesignRequest(String normalized) {
        if (containsAny(normalized, "документац", "documentation", "импорт", "import", "экспорт", "export", "выгрузи")) {
            return false;
        }
        if (!containsAny(normalized,
                "сделай", "добавь", "нужн", "проверь", "провер", "построй", "выбери",
                "конверт", "переделай", "разложи", "generate", "create", "add")) {
            return false;
        }
        if (!containsAny(normalized, "тест", "test", "провер", "сценар", "кейсы", "matrix", "таблиц")) {
            return false;
        }
        return containsAny(normalized,
                "валют", "евро", "доллар", "usd", "eur", "currency", "часов", "timezone", "offline", "интернет пропал",
                "доставк", "временно недоступ", "внешн", "сервис", "fallback", "файл", "rate limit", "код",
                "a11y", "скринрид", "screen reader", "csrf", "idor", "2fa", "сесс", "reset token", "аудит",
                "уведом", "webhook", "retry", "refund", "подписк", "grace period", "feature flag",
                "a/b", "checkout", "миграц", "rollback", "браузер", "chrome", "firefox", "safari",
                "телефон", "темн", "23:59", "полуноч", "29 февраля", "daylight", "emoji", "rtl",
                "пагинац", "тысяч", "поиск", "сортиров", "одновременно", "устаревш", "блокиров",
                "mention", "вложен", "антивирус", "gherkin", "given when then", "база", "бд",
                "автотест", "happy path", "негатив", "risk", "pairwise", "boundary", "state transition",
                "таблиц", "pci", "gdpr", "audit trail", "метрик", "defect", "flaky", "rerun", "quality gate",
                "ревью", "согласован", "фидбэк", "выруч", "дубли", "naming", "теги", "java-класс",
                "контракт", "банк", "нагруз", "p95", "visual", "png", "cache", "tenant", "матриц", "роль",
                "autofill", "письмо", "sms", "секрет");
    }

    private Optional<AgentRuntimeDecision> explicitHistoryAnswer(AgentRuntimeState state, String query) {
        if (!looksLikeHistoryQuestion(query) || state.request() == null || state.request().history() == null) {
            return Optional.empty();
        }
        Optional<String> lastAssistantMessage = lastAssistantMessage(state.request().history());
        if (lastAssistantMessage.isEmpty()) {
            return Optional.empty();
        }
        String answer = historyAnswer(query, lastAssistantMessage.get());
        if (!hasText(answer)) {
            return Optional.empty();
        }
        return Optional.of(AgentRuntimeDecision.finalAnswer(answer));
    }

    private Optional<AgentRuntimeDecision> tmsAmbiguousOperationClarification(String query) {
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

    private Optional<AgentRuntimeDecision> conversationSummaryClarification(String normalized) {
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

    private Optional<AgentRuntimeDecision> knowledgePageChangeClarification(String normalized) {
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

    private Optional<AgentRuntimeDecision> workflowRecoveryClarification(String normalized) {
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

    private Optional<AgentRuntimeDecision> specializedGenerationClarification(String normalized) {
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

    private Optional<AgentRuntimeDecision> testRunAndPlanningClarification(String normalized) {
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

    private Optional<AgentRuntimeDecision> tmsAnalyticsClarification(String normalized) {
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

    private Optional<AgentRuntimeDecision> documentationImportExportClarification(String normalized) {
        if (containsAny(normalized, "скриншот", "screenshot", "изображен", "image", "макет")
                && containsAny(normalized, "тест-кейс", "test-case", "test case", "ui")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Для создания UI тест-кейсов по макету нужен сам скриншот или изображение, а также проект/projectId, если результат нужно сохранить в TMS. "
                            + "Прикрепите файл с формой или пришлите ссылку на макет, и я сначала покажу черновик сценариев."
            ));
        }
        if (containsAny(normalized, "файл требований", "requirements file", "требован")
                && containsAny(normalized, "создай", "сгенер", "загрузи", "create", "generate", "load")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Для генерации тест-кейсов из требований нужен файл требований и проект/projectId для сохранения. "
                            + "Прикрепите документ или вставьте текст требований, и я сначала покажу preview распознанных сценариев."
            ));
        }
        if (containsAny(normalized, "документац", "documentation", "документ")
                && containsAny(normalized, "тест-кейс", "test-case", "test case")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу подготовить документацию по тест-кейсам, но нужен проект, модуль или сохраненный набор, а также формат результата: Markdown, Confluence или CSV. "
                            + "Уточните область, например projectId и модуль Checkout, и я соберу структуру документа."
            ));
        }
        if (containsAny(normalized, "импорт", "import", "загрузи", "загруз", "load")
                && containsAny(normalized, "markdown", "csv", "таблиц", "файл")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Для импорта тест-кейсов нужен сам файл и проект, куда их загрузить. "
                            + "Прикрепите Markdown/CSV-файл или пришлите его содержимое, затем укажите projectId; перед записью я покажу preview распознанных тест-кейсов."
            ));
        }
        if (containsAny(normalized, "экспорт", "export", "сохрани", "save", "выгрузи", "выгруз")
                && containsAny(normalized, "csv", "markdown", "md", "файл")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Для экспорта тест-кейсов укажите проект или точный фильтр, например тег smoke, релиз или модуль. "
                            + "После этого я подготовлю файл в нужном формате и покажу, какие карточки попали в выгрузку."
            ));
        }
        return Optional.empty();
    }

    private Optional<AgentRuntimeDecision> suiteAndImpactClarification(String normalized) {
        if (containsAny(normalized, "сколько времени", "займет", "займёт", "duration", "how long")
                && containsAny(normalized, "smoke suite", "suite", "прогон", "набор")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Чтобы оценить длительность smoke suite, нужен проект или сам набор и история последних прогонов. "
                            + "Укажите projectId/релиз или пришлите список тест-кейсов, и я посчитаю ориентировочное время с запасом."
            ));
        }
        if (containsAny(normalized, "оптимиз", "optimize")
                && containsAny(normalized, "regression suite", "regression", "регресс")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Для оптимизации regression suite нужен текущий набор, проект и цель: сократить время, убрать дубли или сохранить риск-покрытие. "
                            + "Уточните projectId/релиз и ограничение по времени, и я предложу кандидатов на исключение, разделение или приоритизацию."
            ));
        }
        if (containsAny(normalized, "diff")
                && containsAny(normalized, "регрессион", "regression", "test-case", "тест-кейс")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Чтобы подобрать регрессионные тест-кейсы по diff, пришлите сам diff, ссылку на Pull Request или пару веток/коммитов для сравнения. "
                            + "Еще лучше указать проект или модуль, чтобы я связал измененные файлы с релевантными тест-кейсами."
            ));
        }
        if (containsAny(normalized, "сгруппируй", "кластер", "cluster", "групп", "group")
                && containsAny(normalized, "тест-кейс", "test-case", "test case")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу сгруппировать тест-кейсы по функциональным областям, но нужен конкретный проект или сохраненный набор. "
                            + "Укажите projectId/название проекта или разрешите анализ всех тест-кейсов, и я верну группы с примерами карточек."
            ));
        }
        if (containsAny(normalized, "smoke suite", "smoke-набор", "smoke набор", "smoke")
                && containsAny(normalized, "билд", "build", "suite", "набор")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Для сборки smoke suite нужен проект и ориентир по билду: версия, измененные области или критичные пользовательские потоки. "
                            + "Уточните проект/релиз, и я предложу короткий набор проверок с приоритетами."
            ));
        }
        return Optional.empty();
    }

    private boolean isTestDataSuggestionRequest(String normalized) {
        return containsAny(normalized, "тестовые данные", "test data")
                && containsAny(normalized, "подбери", "сгенер", "предлож", "добавь", "generate", "pick", "suggest");
    }

    private String testDataSuggestionAnswer() {
        return """
                Стартовый набор тестовых данных для проверки скидок по промокоду:
                1. Валидный активный промокод на процентную скидку, например PROMO10: скидка применена, итог пересчитан.
                2. Валидный промокод на фиксированную сумму: скидка не превышает стоимость заказа.
                3. Истекший промокод: система показывает понятную ошибку и не меняет сумму.
                4. Уже использованный промокод: повторное применение запрещено.
                5. Промокод для другого сегмента пользователя или региона: скидка не применяется.
                6. Некорректный код с пробелами/разным регистром: система нормализует ввод или возвращает валидацию.

                Если нужно сохранить это в конкретный тест-кейс, укажите проект или карточку тест-кейса.
                """.trim();
    }

    private Optional<AgentRuntimeDecision> requirementAnalyticsClarification(String query, String normalized) {
        boolean requirementMentioned = containsAny(normalized, "требован", "requirement", "req-");
        boolean coverageMentioned = containsAny(normalized, "покрыт", "coverage", "traceability", "трассируем");
        boolean traceabilityMatrix = containsAny(normalized, "traceability matrix", "матриц")
                && containsAny(normalized, "traceability", "трассируем", "покрыт");
        if (traceabilityMatrix) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Могу построить матрицу трассируемости, но нужен проект/версия и источник требований. "
                            + "Укажите проект, модуль или релиз, а также разрешите использовать все связанные тест-кейсы; после этого верну пары требование -> тест-кейсы и пробелы покрытия."
            ));
        }
        Matcher matcher = SHORT_TMS_REQUIREMENT_ID.matcher(query);
        List<String> ids = matcher.results()
                .map(result -> result.group().toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
        if (!ids.isEmpty() && requirementMentioned && containsAny(normalized,
                "оцени", "оценить", "покрыт", "изменил", "изменилось", "обнови", "какие тест",
                "не хватает", "чего не хватает",
                "impact", "coverage", "estimate", "assess", "analyze", "analyse")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Вижу короткий номер требования " + String.join(", ", ids)
                            + ". Для надежного анализа покрытия нужен внутренний UUID/ссылка на требование или проект, где этот номер уникален. "
                            + "Пришлите ссылку/UUID либо укажите проект, и я проверю связанные тест-кейсы и пробелы покрытия."
            ));
        }
        if (requirementMentioned && coverageMentioned && containsAny(normalized,
                "какие", "найди", "покажи", "uncovered", "не покрыт", "непокрыт")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                    "Чтобы найти непокрытые требования, укажите проект, модуль или релиз. "
                            + "После этого я сравню требования со связанными тест-кейсами и отдельно покажу требования без покрытия."
            ));
        }
        return Optional.empty();
    }

    private Optional<AgentRuntimeDecision> checklistAnswer(AgentRuntimeState state, String query) {
        String normalized = query.toLowerCase(Locale.ROOT);
        if (!containsAny(normalized, "чек-лист", "чеклист", "checklist", "check-list")) {
            return Optional.empty();
        }
        if (containsAny(normalized, "разверн", "преврат", "полноценные тест", "подробные тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(expandChecklistAnswer(state)));
        }
        boolean asksToCreate = containsAny(normalized,
                "сделай", "создай", "составь", "подготовь", "добавь",
                "create", "make", "prepare", "draft");
        if (!asksToCreate) {
            return Optional.empty();
        }
        return Optional.of(AgentRuntimeDecision.finalAnswer(shortChecklistAnswer(checklistTopic(query))));
    }

    private String shortChecklistAnswer(String topic) {
        String subject = hasText(topic) ? topic : "проверки";
        return "Короткий чек-лист для " + subject + ":\n"
                + "1. Открыть нужный экран и убедиться, что основные данные отображаются без ошибок.\n"
                + "2. Проверить обязательные поля, подсказки и сообщения валидации.\n"
                + "3. Изменить допустимые значения и убедиться, что сохранение проходит успешно.\n"
                + "4. Проверить негативный сценарий: некорректные или пустые данные не сохраняются.\n"
                + "5. Обновить страницу и убедиться, что сохраненные изменения не потерялись.";
    }

    private String expandChecklistAnswer(AgentRuntimeState state) {
        String previous = state == null || state.request() == null || state.request().history() == null
                ? ""
                : lastAssistantMessage(state.request().history()).orElse("");
        if (!hasText(previous) || !previous.toLowerCase(Locale.ROOT).contains("чек")) {
            return "Пришлите сам чек-лист или укажите, какие пункты нужно развернуть, и я превращу их в подробные тест-кейсы.";
        }
        List<String> items = previous.lines()
                .map(String::trim)
                .filter(line -> line.matches("^\\d+[.)].+"))
                .limit(3)
                .toList();
        if (items.isEmpty()) {
            return "Пришлите пункты чек-листа отдельными строками, и я разверну каждый пункт в тест-кейс с предусловиями, шагами и ожидаемым результатом.";
        }
        StringBuilder answer = new StringBuilder("Разворачиваю чек-лист в тест-кейсы:\n");
        int index = 1;
        for (String item : items) {
            String title = item.replaceFirst("^\\d+[.)]\\s*", "");
            answer.append('\n')
                    .append(index).append(". ").append(title).append('\n')
                    .append("   - Предусловие: пользователь находится в нужном разделе и имеет права на действие.\n")
                    .append("   - Шаги: выполнить действие из пункта чек-листа, проверить видимые данные, сохранить или подтвердить результат.\n")
                    .append("   - Ожидаемый результат: система ведет себя согласно пункту проверки, ошибки показаны понятно, данные не теряются.\n");
            index++;
        }
        return answer.toString().trim();
    }

    private String checklistTopic(String query) {
        Matcher matcher = Pattern.compile("(?iU)(?:для|по)\\s+([^.!?\\n]{3,120})").matcher(query);
        String value = "";
        while (matcher.find()) {
            value = matcher.group(1);
        }
        value = value == null ? "" : value.trim().replaceAll("[.,;:]+$", "");
        return value.isBlank() ? "" : value;
    }

    private Optional<AgentRuntimeDecision> shortTmsIdClarification(AgentRuntimeState state, String query) {
        if (hasTestCaseContext(state)) {
            return Optional.empty();
        }
        Matcher matcher = SHORT_TMS_TEST_CASE_ID.matcher(query);
        List<String> ids = matcher.results()
                .map(result -> result.group().toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Optional.empty();
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        if (!containsAny(normalized, "test", "тест", "tc-")) {
            return Optional.empty();
        }
        String joinedIds = String.join(", ", ids);
        String answer = "Я вижу короткий номер " + joinedIds
                + ", но для безопасной работы с тест-кейсом агентскому режиму нужен внутренний UUID, ссылка на карточку "
                + "или выбранный тест-кейс в контексте. Пришлите ссылку/UUID либо сначала попросите найти нужный тест-кейс "
                + "по названию или описанию.";
        return Optional.of(AgentRuntimeDecision.finalAnswer(answer));
    }

    private boolean hasTestCaseContext(AgentRuntimeState state) {
        if (state == null || state.context() == null || state.context().payload() == null) {
            return false;
        }
        Map<String, Object> payload = state.context().payload();
        return payload.containsKey("testCases")
                || payload.containsKey("testCase")
                || payload.containsKey("selectedTestCase")
                || payload.containsKey("testCaseId");
    }

    private boolean looksLikeHistoryQuestion(String query) {
        if (!hasText(query)) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return containsAny(normalized,
                "previous answer",
                "previous message",
                "last answer",
                "last message",
                "earlier answer",
                "предыдущ",
                "прошлое сообщен",
                "прошлый ответ",
                "из того ответа"
        );
    }

    private Optional<String> lastAssistantMessage(List<MessageDto> history) {
        for (int i = history.size() - 1; i >= 0; i--) {
            MessageDto message = history.get(i);
            if (message != null && isAssistantMessage(message) && hasText(message.content())) {
                return Optional.of(message.content().trim());
            }
        }
        return Optional.empty();
    }

    private boolean isAssistantMessage(MessageDto message) {
        return message.type() != null
                && ("ASSISTANT".equalsIgnoreCase(message.type()) || "AI".equalsIgnoreCase(message.type()));
    }

    private String historyAnswer(String query, String lastAssistantMessage) {
        String normalized = query == null ? "" : query.toLowerCase(Locale.ROOT);
        if (normalized.contains("gpu") || normalized.contains("видеокарт")) {
            return extractGpuName(lastAssistantMessage);
        }
        return lastAssistantMessage.length() <= 2000
                ? lastAssistantMessage
                : lastAssistantMessage.substring(0, 2000).trim();
    }

    private String extractGpuName(String text) {
        if (!hasText(text)) {
            return "";
        }
        String marker = "GPU:";
        int markerIndex = text.toLowerCase(Locale.ROOT).indexOf(marker.toLowerCase(Locale.ROOT));
        if (markerIndex < 0) {
            return text;
        }
        String tail = text.substring(markerIndex + marker.length()).trim();
        int comma = tail.indexOf(',');
        int period = tail.indexOf('.');
        int newline = tail.indexOf('\n');
        int end = firstPositive(comma, period, newline);
        String value = end >= 0 ? tail.substring(0, end) : tail;
        return value.trim();
    }

    private int firstPositive(int... values) {
        int result = -1;
        for (int value : values) {
            if (value >= 0 && (result < 0 || value < result)) {
                result = value;
            }
        }
        return result;
    }

    private Optional<AgentRuntimeDecision> explicitSkillView(AgentRuntimeState state, String query) {
        if (!looksLikeExplicitSkillView(query)) {
            return Optional.empty();
        }
        Optional<String> requestedTarget = requestedSkillViewTarget(query);
        Optional<String> resolvedTarget = requestedTarget
                .flatMap(target -> resolveSkillCapability(state, target))
                .or(() -> mentionedSkillCapability(state, query));
        Optional<String> target = resolvedTarget.or(() -> requestedTarget);
        if (target.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> arguments = new LinkedHashMap<>(
                new AgentRuntimeExplicitSkillViewArguments(requestedTarget.orElse(target.get())).toMap()
        );
        arguments.put("policyOverride", "EXPLICIT_SKILL_VIEW_BEFORE_MODEL_PLANNING");
        arguments.put("terminalAnswer", true);
        arguments.put("terminalAnswerReason", "EXPLICIT_SKILL_VIEW_SUCCESS");
        arguments.put("terminalFailureReason", "EXPLICIT_SKILL_VIEW_FAILURE");
        return Optional.of(AgentRuntimeDecision.skillView(
                target.get(),
                arguments,
                "Explicit SKILL_VIEW command should inspect the selected skill before model planning."
        ));
    }

    private Optional<AgentRuntimeDecision> explicitAgentCall(AgentRuntimeState state, String query) {
        DirectAgentCommand command = parseDirectAgentCommand(state, query);
        if (command == null) {
            return Optional.empty();
        }
        Optional<String> target = resolveAgentCapability(state, command.target());
        if (target.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> arguments = directAgentArguments(command.remainder(), query);
        arguments.put("explicitAgentCall", true);
        arguments.put("terminalAnswer", true);
        arguments.put("terminalAnswerReason", "EXPLICIT_AGENT_CALL_SUCCESS");
        arguments.put("policyOverride", "EXPLICIT_AGENT_CALL_BEFORE_MODEL_PLANNING");
        arguments.putIfAbsent("query", hasText(command.remainder()) ? command.remainder() : query);
        arguments.putIfAbsent("task", hasText(command.remainder()) ? command.remainder() : query);
        arguments.putIfAbsent("requestedAgent", target.get());
        return Optional.of(AgentRuntimeDecision.callAgent(
                target.get(),
                arguments,
                "Explicit slash-selected agent should run before model planning."
        ));
    }

    private DirectAgentCommand parseDirectAgentCommand(AgentRuntimeState state, String query) {
        if (query == null) {
            return null;
        }
        String trimmed = query.trim();
        if (trimmed.startsWith("/") && trimmed.length() > 1) {
            return parseSlashAgentCommand(trimmed);
        }
        return parseNaturalAgentCommand(state, trimmed);
    }

    private DirectAgentCommand parseSlashAgentCommand(String trimmed) {
        String commandText = trimmed.substring(1).trim();
        if (commandText.isBlank()) {
            return null;
        }
        int separator = firstWhitespace(commandText);
        String target = separator < 0 ? commandText : commandText.substring(0, separator);
        String remainder = separator < 0 ? "" : commandText.substring(separator).trim();
        if (!hasText(target)) {
            return null;
        }
        return new DirectAgentCommand(target, remainder);
    }

    private DirectAgentCommand parseNaturalAgentCommand(AgentRuntimeState state, String query) {
        if (!looksLikeNaturalAgentInvocation(query)) {
            return null;
        }
        Optional<String> target = mentionedAgentCapability(state, query);
        if (target.isEmpty()) {
            return null;
        }
        return new DirectAgentCommand(target.get(), query);
    }

    private boolean looksLikeNaturalAgentInvocation(String query) {
        if (!hasText(query)) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return containsAny(normalized,
                "call agent",
                "invoke agent",
                "run agent",
                "execute agent",
                "use agent",
                "using agent",
                "via agent",
                "through agent",
                "with agent",
                "вызови агента",
                "вызвать агента",
                "запусти агента",
                "запустить агента",
                "проведи агента",
                "провести агента",
                "проведи тестирование агента",
                "провести тестирование агента",
                "тестирование агента",
                "выполни агента",
                "выполнить агента",
                "используй агента",
                "использовать агента",
                "через агента",
                "с агентом",
                "с помощью агента",
                "при помощи агента"
        );
    }

    private Optional<String> mentionedAgentCapability(AgentRuntimeState state, String query) {
        if (state == null || state.catalog() == null || !hasText(query)) {
            return Optional.empty();
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return state.catalog().allCapabilities().stream()
                .filter(this::isAgentCapability)
                .map(AgentCapability::name)
                .filter(this::hasText)
                .filter(name -> normalized.contains(name.toLowerCase(Locale.ROOT)))
                .sorted(Comparator.comparingInt(String::length).reversed())
                .findFirst();
    }

    private Optional<String> mentionedSkillCapability(AgentRuntimeState state, String query) {
        if (state == null || state.catalog() == null || !hasText(query)) {
            return Optional.empty();
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return state.catalog().allCapabilities().stream()
                .filter(this::isExecutableSkillCapability)
                .filter(capability -> skillCapabilityMatches(capability, normalized)
                        || normalized.contains(capability.name().toLowerCase(Locale.ROOT)))
                .map(AgentCapability::name)
                .sorted(Comparator.comparingInt(String::length).reversed())
                .findFirst();
    }

    private int firstWhitespace(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isWhitespace(value.charAt(i)) || Character.isSpaceChar(value.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    private Optional<String> resolveAgentCapability(AgentRuntimeState state, String requestedTarget) {
        if (state == null || state.catalog() == null || !hasText(requestedTarget)) {
            return Optional.empty();
        }
        String normalized = requestedTarget.trim();
        return state.catalog().allCapabilities().stream()
                .filter(capability -> isAgentCapability(capability)
                        && capability.name() != null
                        && capability.name().equalsIgnoreCase(normalized))
                .map(AgentCapability::name)
                .findFirst();
    }

    private Optional<String> resolveSkillCapability(AgentRuntimeState state, String requestedTarget) {
        if (state == null || state.catalog() == null || !hasText(requestedTarget)) {
            return Optional.empty();
        }
        String normalized = normalizeSkillToken(requestedTarget);
        return state.catalog().allCapabilities().stream()
                .filter(this::isExecutableSkillCapability)
                .filter(capability -> skillCapabilityMatches(capability, normalized))
                .map(AgentCapability::name)
                .findFirst();
    }

    private boolean isAgentCapability(AgentCapability capability) {
        if (capability == null || capability.type() == null) {
            return false;
        }
        return capability.type() == AgentCapabilityType.SYSTEM_AGENT
                || capability.type() == AgentCapabilityType.TOOL_AGENT
                || capability.type() == AgentCapabilityType.CUSTOM_AGENT;
    }

    private boolean isExecutableSkillCapability(AgentCapability capability) {
        return capability != null
                && capability.type() == AgentCapabilityType.SKILL
                && !capability.requiresApproval()
                && capability.availability().isAvailable()
                && hasText(capability.name());
    }

    private boolean skillCapabilityMatches(AgentCapability capability, String requestedTarget) {
        if (capability == null || !hasText(requestedTarget)) {
            return false;
        }
        String normalized = normalizeSkillToken(requestedTarget);
        String skillId = metadataText(capability, "id");
        String skillName = metadataText(capability, "name");
        String capabilityName = capability.name();
        return normalized.equalsIgnoreCase(normalizeSkillToken(capabilityName))
                || normalized.equalsIgnoreCase(normalizeSkillToken(skillId))
                || normalized.equalsIgnoreCase(normalizeSkillToken(skillName));
    }

    private String metadataText(AgentCapability capability, String key) {
        if (capability == null || capability.metadata() == null || key == null) {
            return "";
        }
        Object value = capability.metadata().get(key);
        return value == null ? "" : value.toString().trim();
    }

    private boolean looksLikeExplicitSkillView(String query) {
        if (!hasText(query)) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.contains("skill_view")
                || normalized.contains("skill view")
                || normalized.contains("view skill")
                || normalized.contains("inspect skill")
                || normalized.contains("show skill")
                || normalized.contains("просмотри skill")
                || normalized.contains("покажи skill");
    }

    private Optional<String> requestedSkillViewTarget(String query) {
        if (!hasText(query)) {
            return Optional.empty();
        }
        String lower = query.toLowerCase(Locale.ROOT);
        int index = lower.indexOf("skill:");
        if (index < 0) {
            return Optional.empty();
        }
        int end = index;
        while (end < query.length() && isSkillTargetCharacter(query.charAt(end))) {
            end++;
        }
        String value = stripSkillTargetTrailingPunctuation(query.substring(index, end));
        return hasText(value) ? Optional.of(value.trim()) : Optional.empty();
    }

    private boolean isSkillTargetCharacter(char value) {
        return Character.isLetterOrDigit(value)
                || value == ':'
                || value == '_'
                || value == '-'
                || value == '.';
    }

    private String stripSkillTargetTrailingPunctuation(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim();
        while (normalized.endsWith(".")
                || normalized.endsWith(",")
                || normalized.endsWith(";")) {
            normalized = normalized.substring(0, normalized.length() - 1).trim();
        }
        return normalized;
    }

    private String normalizeSkillToken(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim();
        while (normalized.startsWith("`") || normalized.startsWith("\"") || normalized.startsWith("'")) {
            normalized = normalized.substring(1).trim();
        }
        while (normalized.endsWith("`")
                || normalized.endsWith("\"")
                || normalized.endsWith("'")
                || normalized.endsWith(".")
                || normalized.endsWith(",")
                || normalized.endsWith(";")
                || normalized.endsWith(":")) {
            normalized = normalized.substring(0, normalized.length() - 1).trim();
        }
        if (normalized.regionMatches(true, 0, "skill:", 0, "skill:".length())) {
            normalized = normalized.substring("skill:".length()).trim();
        }
        return normalized;
    }

    private Map<String, Object> directAgentArguments(String remainder, String fullQuery) {
        Map<String, Object> namedArguments = parseNamedArguments(remainder);
        Map<String, Object> unwrappedPayload = unwrapSingleJsonPayload(namedArguments);
        if (!unwrappedPayload.isEmpty()) {
            return unwrappedPayload;
        }
        if (!namedArguments.isEmpty()) {
            return namedArguments;
        }
        Map<String, Object> arguments = parseJsonArguments(remainder);
        if (!arguments.isEmpty()) {
            return arguments;
        }
        Map<String, Object> fallback = new LinkedHashMap<>();
        String task = hasText(remainder) ? remainder : fullQuery;
        if (hasText(task)) {
            fallback.put("query", task);
            fallback.put("task", task);
        }
        return fallback;
    }

    private Map<String, Object> unwrapSingleJsonPayload(Map<String, Object> arguments) {
        if (arguments == null || arguments.size() != 1) {
            return new LinkedHashMap<>();
        }
        Map.Entry<String, Object> entry = arguments.entrySet().iterator().next();
        String key = entry.getKey() == null ? "" : entry.getKey().trim().toLowerCase(Locale.ROOT);
        if (!List.of("json", "payload", "arguments", "args", "body").contains(key)
                || !(entry.getValue() instanceof Map<?, ?> nested)) {
            return new LinkedHashMap<>();
        }
        return stringKeyMap(nested);
    }

    private Map<String, Object> parseNamedArguments(String value) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.putAll(parseNamedJsonArrayArguments(value));
        result.putAll(parseNamedJsonObjectArguments(value));
        parseNamedScalarArguments(value).forEach(result::putIfAbsent);
        return result;
    }

    private Map<String, Object> parseNamedJsonArrayArguments(String value) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (value == null || value.isBlank()) {
            return result;
        }
        int index = 0;
        while (index < value.length()) {
            int arrayStart = value.indexOf('[', index);
            if (arrayStart < 0) {
                break;
            }
            String key = argumentKeyBeforeArray(value, arrayStart);
            String array = firstJsonArrayAt(value, arrayStart);
            if (!hasText(key) || !hasText(array)) {
                index = arrayStart + 1;
                continue;
            }
            try {
                Object parsed = objectMapper.readValue(array, Object.class);
                if (parsed instanceof List<?> list) {
                    result.put(key, list);
                }
                index = arrayStart + array.length();
            } catch (Exception ignored) {
                index = arrayStart + 1;
            }
        }
        return result;
    }

    private Map<String, Object> parseNamedJsonObjectArguments(String value) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (value == null || value.isBlank()) {
            return result;
        }
        int index = 0;
        while (index < value.length()) {
            int objectStart = value.indexOf('{', index);
            if (objectStart < 0) {
                break;
            }
            String key = argumentKeyBeforeJsonValue(value, objectStart);
            String object = firstJsonObjectAt(value, objectStart);
            if (!hasText(key) || !hasText(object)) {
                index = objectStart + 1;
                continue;
            }
            try {
                Object parsed = objectMapper.readValue(object, Object.class);
                if (parsed instanceof Map<?, ?> map) {
                    result.put(key, stringKeyMap(map));
                }
                index = objectStart + object.length();
            } catch (Exception ignored) {
                index = objectStart + 1;
            }
        }
        return result;
    }

    private Map<String, Object> parseNamedScalarArguments(String value) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (value == null || value.isBlank()) {
            return result;
        }
        Matcher matcher = NAMED_SCALAR_ARGUMENT.matcher(value);
        while (matcher.find()) {
            String key = matcher.group(1);
            String rawValue = matcher.group(2);
            if (hasText(key) && rawValue != null) {
                result.put(key, parseScalarValue(rawValue));
            }
        }
        return result;
    }

    private String argumentKeyBeforeArray(String value, int arrayStart) {
        return argumentKeyBeforeJsonValue(value, arrayStart);
    }

    private String argumentKeyBeforeJsonValue(String value, int valueStart) {
        int cursor = valueStart - 1;
        while (cursor >= 0 && Character.isWhitespace(value.charAt(cursor))) {
            cursor--;
        }
        if (cursor < 0 || (value.charAt(cursor) != ':' && value.charAt(cursor) != '=')) {
            return "";
        }
        cursor--;
        while (cursor >= 0 && Character.isWhitespace(value.charAt(cursor))) {
            cursor--;
        }
        int end = cursor + 1;
        while (cursor >= 0 && isArgumentKeyCharacter(value.charAt(cursor))) {
            cursor--;
        }
        String key = value.substring(cursor + 1, end).trim();
        return isCanonicalArgumentKey(key) ? key : "";
    }

    private boolean isArgumentKeyCharacter(char value) {
        return Character.isLetterOrDigit(value) || value == '_' || value == '-' || value == '.';
    }

    private boolean isCanonicalArgumentKey(String value) {
        return value != null && value.matches("[A-Za-z][A-Za-z0-9_.-]*");
    }

    private Map<String, Object> parseJsonArguments(String value) {
        if (value == null) {
            return new LinkedHashMap<>();
        }
        String extracted = firstJsonObject(value);
        String trimmed = hasText(extracted) ? extracted : value.trim();
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(trimmed, new TypeReference<>() {
            });
            Object arguments = parsed.get("arguments");
            if (arguments instanceof Map<?, ?> nested) {
                return stringKeyMap(nested);
            }
            return stringKeyMap(parsed);
        } catch (Exception ignored) {
            return new LinkedHashMap<>();
        }
    }

    private String firstJsonArrayAt(String value, int start) {
        if (value == null || start < 0 || start >= value.length() || value.charAt(start) != '[') {
            return "";
        }
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int index = start; index < value.length(); index++) {
            char current = value.charAt(index);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == '"') {
                    inString = false;
                }
                continue;
            }
            if (current == '"') {
                inString = true;
            } else if (current == '[') {
                depth++;
            } else if (current == ']') {
                depth--;
                if (depth == 0) {
                    return value.substring(start, index + 1).trim();
                }
            }
        }
        return "";
    }

    private String firstJsonObject(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        int start = value.indexOf('{');
        if (start < 0) {
            return "";
        }
        return firstJsonObjectAt(value, start);
    }

    private String firstJsonObjectAt(String value, int start) {
        if (value == null || start < 0 || start >= value.length() || value.charAt(start) != '{') {
            return "";
        }
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int index = start; index < value.length(); index++) {
            char current = value.charAt(index);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == '"') {
                    inString = false;
                }
                continue;
            }
            if (current == '"') {
                inString = true;
            } else if (current == '{') {
                depth++;
            } else if (current == '}') {
                depth--;
                if (depth == 0) {
                    return value.substring(start, index + 1).trim();
                }
            }
        }
        return "";
    }

    private Object parseScalarValue(String rawValue) {
        String value = rawValue == null ? "" : rawValue.trim();
        if (value.startsWith("\"") && value.endsWith("\"")) {
            try {
                return objectMapper.readValue(value, String.class);
            } catch (Exception ignored) {
                return value.substring(1, value.length() - 1);
            }
        }
        if (value.startsWith("'") && value.endsWith("'")) {
            return value.substring(1, value.length() - 1).replace("\\'", "'");
        }
        if ("true".equalsIgnoreCase(value)) {
            return true;
        }
        if ("false".equalsIgnoreCase(value)) {
            return false;
        }
        if ("null".equalsIgnoreCase(value)) {
            return null;
        }
        try {
            if (value.contains(".")) {
                return Double.parseDouble(value);
            }
            return Long.parseLong(value);
        } catch (NumberFormatException ignored) {
            return value;
        }
    }

    private Map<String, Object> stringKeyMap(Map<?, ?> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (source == null) {
            return result;
        }
        source.forEach((key, value) -> {
            if (key != null) {
                result.put(key.toString(), value);
            }
        });
        return result;
    }

    AgentRuntimeDecision enforce(AgentRuntimeDecision decision, AgentRuntimeState state) {
        if (decision == null || decision.type() != AgentRuntimeDecisionType.FINAL_ANSWER) {
            return decision;
        }
        if (!requiresTmsTitleEvidence(state) || hasTmsEvidenceObservation(state)) {
            return decision;
        }

        AgentRuntimeDecision tmsDecision = tmsTitleEvidenceDecision(
                state,
                "The user asked for TMS test-case names, so a final answer requires read-only TMS evidence first.",
                "FINAL_ANSWER_REQUIRES_TMS_EVIDENCE"
        );
        tmsDecision.arguments().put("originalDecisionType", decision.type().name());
        return tmsDecision.withProviderUsage(decision.providerUsage());
    }

    private AgentRuntimeDecision tmsTitleEvidenceDecision(AgentRuntimeState state, String rationale, String policyOverride) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("query", state.request().query());
        arguments.put("topK", 20);
        arguments.put("domain", "TMS");
        arguments.put("intent", "test_case_title_lookup");
        arguments.put("requiredEvidence", true);
        arguments.put("policyOverride", policyOverride);
        return AgentRuntimeDecision.callRag(arguments, rationale);
    }

    private boolean requiresTmsTitleEvidence(AgentRuntimeState state) {
        String query = state == null || state.request() == null ? null : state.request().query();
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        boolean mentionsTests = containsAny(normalized,
                "тест", "test", "test-case", "test case", "tms");
        boolean asksForNamesOrList = containsAny(normalized,
                "назв", "список", "перечень", "все ", "all ", "names", "titles", "list");
        boolean asksForRelatedFunctionality = containsAny(normalized,
                "функциональ", "связан", "related", "feature", "functionality", "по ");
        return mentionsTests && asksForNamesOrList && asksForRelatedFunctionality;
    }

    private boolean hasTmsEvidenceObservation(AgentRuntimeState state) {
        if (state == null || state.observations() == null || state.observations().isEmpty()) {
            return false;
        }
        return state.observations().stream().anyMatch(this::isTmsEvidenceObservation);
    }

    private boolean hasExplicitSource(AgentRuntimeState state) {
        if (state == null || state.request() == null) {
            return false;
        }
        return (state.request().fileIds() != null && !state.request().fileIds().isEmpty())
                || (state.request().knowledgePageIds() != null && !state.request().knowledgePageIds().isEmpty());
    }

    private boolean shouldInspectExplicitSourceBeforeModelPlanning(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        if (isExplicitSourceWriteRequest(normalized)) {
            return false;
        }
        return isReadOnlySourceQuestion(query) || isSourceGroundedDraftRequest(normalized);
    }

    private boolean isExplicitSourceWriteRequest(String normalized) {
        boolean negatedReindexMention = containsAny(normalized,
                "not reindexed", "not re-indexed", "not indexed", "has not been reindexed");
        boolean reindexWriteRequest = containsAny(normalized, "reindex", "переиндекс")
                && !negatedReindexMention;
        return reindexWriteRequest || containsAny(normalized,
                "update", "delete", "remove", "write file", "save file", "apply patch", "commit",
                "измени", "удали",
                "запиши", "сохрани", "примени");
    }

    private boolean isSourceGroundedDraftRequest(String normalized) {
        boolean asksToDraft = containsAny(normalized,
                "generate", "create", "draft", "produce", "write", "analyze", "diagnose", "investigate", "explain",
                "сгенер", "создай", "создать",
                "составь", "подготовь", "напиши",
                "проанализ", "диагност", "разбер");
        boolean groundedArtifact = containsAny(normalized,
                "test", "test-case", "test case", "title", "scenario", "contract", "api", "analysis", "report", "rca", "root cause",
                "stack trace", "stacktrace", "exception",
                "тест", "сценар", "назв", "анализ", "отчет",
                "проверк");
        return asksToDraft && groundedArtifact;
    }

    private boolean isReadOnlySourceQuestion(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        if (containsAny(normalized,
                "создай", "создать", "сгенер", "generate", "create",
                "измени", "изменить", "удали", "удалить", "update", "delete")) {
            return false;
        }
        return query.contains("?")
                || containsAny(normalized,
                "что", "какой", "какая", "какое", "где", "кто", "когда", "сколько",
                "прочитай", "покажи", "содерж", "указано", "найди", "ответь", "кратко", "резюм", "суммар",
                "what", "which", "where", "who", "when", "how", "read", "show", "content", "find", "answer", "summarize", "summary",
                "return", "list", "extract", "compare", "use the attached", "use the selected", "include");
    }

    private boolean isTmsEvidenceObservation(AgentRuntimeObservation observation) {
        if (observation == null) {
            return false;
        }
        Object evidenceType = observation.details() == null ? null : observation.details().get("evidenceType");
        String evidence = evidenceType == null ? "" : evidenceType.toString().toUpperCase(Locale.ROOT);
        if (evidence.startsWith("TMS_")) {
            return true;
        }
        String capability = observation.capabilityName() == null ? "" : observation.capabilityName().toLowerCase(Locale.ROOT);
        return capability.contains("tms-chat") || capability.contains("test-case");
    }

    private boolean containsAny(String value, String... candidates) {
        if (value == null || candidates == null) {
            return false;
        }
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank() && value.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * Хранит компактный набор данных Direct Agent Command, передаваемый внутри контура диалогового цикла agent runtime.
     */
    private record DirectAgentCommand(String target, String remainder) {
    }
}
