package com.svedentsov.qa.shared.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.servers.Server;
import io.swagger.v3.oas.models.tags.Tag;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Configuration
public class OpenApiRussianLocalizationConfig {

    private static final Charset WINDOWS_1251 = Charset.forName("windows-1251");
    private static final Pattern CYRILLIC = Pattern.compile("\\p{IsCyrillic}");
    private static final Pattern LATIN_WORD = Pattern.compile("[A-Za-z]{3,}");
    private static final List<String> MOJIBAKE_MARKERS = List.of(
            "Ð", "Ñ", "Â", "Рђ", "Р‘", "Р’", "Р“", "Р”", "Р•", "Р–", "Р—", "Р", "Р™",
            "Рљ", "Р›", "Рњ", "Рќ", "Рћ", "Рџ", "Р°", "Р±", "РІ", "Рі", "Рґ", "Рµ",
            "Р¶", "Р·", "Рё", "Р№", "Рє", "Р»", "Рј", "РЅ", "Рѕ", "Рї", "СЂ", "СЃ",
            "С‚", "Сѓ", "С„", "С…", "С†", "С‡", "С€", "С‰", "СЊ", "С‹", "СЌ",
            "СЋ", "СЏ", "С‘", "С“", "Сћ"
    );

    private static final Map<String, String> TAG_NAMES = Map.ofEntries(
            Map.entry("Accessibility Agent (a11y)", "Аудит доступности"),
            Map.entry("Agent Discovery", "Поиск агентов"),
            Map.entry("Agent Doctor", "Диагностика агентов"),
            Map.entry("Agent Execution History", "История запусков агентов"),
            Map.entry("Agent Experience Memory", "Память опыта агентов"),
            Map.entry("Agent Learning", "Обучение агентов"),
            Map.entry("Agent Learning Journey", "Путь обучения агентов"),
            Map.entry("Agent Marketplace & Registry", "Каталог и реестр агентов"),
            Map.entry("Agent Monitoring", "Мониторинг агентов"),
            Map.entry("Agent Skill Curator", "Куратор навыков агентов"),
            Map.entry("Agent-TestCase Collaboration", "Совместная работа агентов и тест-кейсов"),
            Map.entry("AI Agent Testing", "Тестирование ИИ-агентов"),
            Map.entry("AI Chat", "ИИ-чат"),
            Map.entry("Analytics Agents API", "Аналитические агенты"),
            Map.entry("Approval Management", "Управление утверждениями"),
            Map.entry("Architecture Agents", "Архитектурные агенты"),
            Map.entry("Bug Analysis Agent", "Анализ баг-репортов"),
            Map.entry("Chat Controller", "Чат"),
            Map.entry("Chat Message Controller", "Сообщения чата"),
            Map.entry("Chat Session Controller", "Сессии чата"),
            Map.entry("Cognitive Engine API", "Когнитивный движок"),
            Map.entry("Compliance Agents", "Комплаенс"),
            Map.entry("Conversational Data Generation", "Диалоговая генерация данных"),
            Map.entry("Crawlers API", "Индексация источников"),
            Map.entry("Custom Agent Skill Bindings", "Навыки пользовательских агентов"),
            Map.entry("Custom Pipelines", "Пользовательские пайплайны"),
            Map.entry("Data Contract Agents", "Контракты данных"),
            Map.entry("Data Generation Agents", "Агенты генерации данных"),
            Map.entry("Document Controller", "Документы"),
            Map.entry("Duplicate Detection", "Поиск дубликатов"),
            Map.entry("E2E Flow Synthesizer Agent", "Синтез сквозных сценариев"),
            Map.entry("Engineering Intelligence Agents", "Инженерная аналитика"),
            Map.entry("Enrichment Progress", "Прогресс обогащения"),
            Map.entry("Executive Agents", "Исполнительные агенты"),
            Map.entry("Experiment Manager Agent", "Управление экспериментами"),
            Map.entry("Feedback API", "Обратная связь"),
            Map.entry("File Manager API", "Управление файлами"),
            Map.entry("Git Agents", "Git-агенты"),
            Map.entry("Governance Agents", "Управляющие агенты соответствия"),
            Map.entry("Integration & Bulk Operations", "Интеграции и массовые операции"),
            Map.entry("Integrations Config API", "Настройки интеграций"),
            Map.entry("Knowledge Base", "База знаний"),
            Map.entry("Knowledge Base Consistency", "Согласованность базы знаний"),
            Map.entry("Knowledge Gaps API", "Пробелы знаний"),
            Map.entry("Knowledge Graph Agents", "Граф знаний"),
            Map.entry("Knowledge Page Tree", "Дерево страниц базы знаний"),
            Map.entry("Knowledge Spaces", "Пространства базы знаний"),
            Map.entry("Knowledge Traceability", "Прослеживаемость знаний"),
            Map.entry("Merge", "Объединение"),
            Map.entry("MLOps Agents", "MLOps-агенты"),
            Map.entry("Notification Management", "Управление уведомлениями"),
            Map.entry("Observability Director", "Директор наблюдаемости"),
            Map.entry("OpenAPI Agents", "OpenAPI-агенты"),
            Map.entry("Optimization Agents", "Оптимизация RAG"),
            Map.entry("Performance Agents", "Производительность"),
            Map.entry("Pipeline Events", "События пайплайнов"),
            Map.entry("Pipeline Management", "Управление пайплайнами"),
            Map.entry("Pipeline Registry", "Реестр пайплайнов"),
            Map.entry("Pipeline Run Templates", "Шаблоны запуска пайплайнов"),
            Map.entry("Post-run review", "Ревью после запуска"),
            Map.entry("Prioritization Agent", "Приоритизация"),
            Map.entry("Project Management", "Управление проектами"),
            Map.entry("Prompt Category Manager", "Категории промптов"),
            Map.entry("Prompt Tester Agent", "Тестирование промптов"),
            Map.entry("QA Command Center", "Командный центр QA"),
            Map.entry("Quality Gate", "Контроль качества релиза"),
            Map.entry("RAG Controller", "RAG-запросы"),
            Map.entry("RAG Evaluation API", "Оценка RAG"),
            Map.entry("RAG Test Data Generator", "Генератор тестовых данных RAG"),
            Map.entry("Requirements", "Требования"),
            Map.entry("Resource Allocation Agent", "Распределение ресурсов"),
            Map.entry("Review API", "Ревью конвейеров"),
            Map.entry("SCA Agents", "SCA-анализ"),
            Map.entry("Security Agents", "Безопасность"),
            Map.entry("Self-Improvement Agent", "Самоулучшение агентов"),
            Map.entry("Skills", "Навыки"),
            Map.entry("Source Management", "Управление источниками"),
            Map.entry("Strategic Meta-Agents", "Стратегические мета-агенты"),
            Map.entry("System Prompt Manager", "Управление системными промптами"),
            Map.entry("Test Analysis & Generation Agents", "Анализ и генерация тестов"),
            Map.entry("Test Case Analysis", "Анализ тест-кейсов"),
            Map.entry("Test Case Comments", "Комментарии к тест-кейсам"),
            Map.entry("Test Case Generation", "Генерация тест-кейсов"),
            Map.entry("Test Case Management", "Управление тест-кейсами"),
            Map.entry("Test Case Search", "Поиск тест-кейсов"),
            Map.entry("Test Case Templates", "Шаблоны тест-кейсов"),
            Map.entry("Test Case Versions", "Версии тест-кейсов"),
            Map.entry("Test Coverage Agents", "Покрытие тестами"),
            Map.entry("Test DataOps Orchestrator", "Оркестратор тестовых данных"),
            Map.entry("Test Metrics API", "Метрики тестов"),
            Map.entry("Test Plans", "Планы тестирования"),
            Map.entry("Test Runs", "Тестовые прогоны"),
            Map.entry("TMS Project Analytics", "Аналитика проектов TMS"),
            Map.entry("User Prompt Manager", "Управление пользовательскими промптами"),
            Map.entry("UX/UI Agents", "UX/UI-аудит"),
            Map.entry("Visualization Agent", "Визуализация"),
            Map.entry("Workflow Execution", "Выполнение workflow"),
            Map.entry("Workflow Orchestrator", "Оркестратор workflow")
    );

    private static final Map<String, String> OPERATION_TEXTS = Map.ofEntries(
            Map.entry("Get requirement by id", "Получить требование по идентификатору"),
            Map.entry("Update requirement", "Обновить требование"),
            Map.entry("Delete requirement", "Удалить требование"),
            Map.entry("Reject requirement", "Отклонить требование"),
            Map.entry("Approve requirement", "Утвердить требование"),
            Map.entry("Move a page tree node", "Переместить узел дерева страниц"),
            Map.entry("Persist visible page tree order", "Сохранить видимый порядок дерева страниц"),
            Map.entry("List skills attached to a custom agent", "Получить навыки пользовательского агента"),
            Map.entry("Replace custom agent skill bindings", "Заменить привязки навыков пользовательского агента"),
            Map.entry("Update alert rule", "Обновить правило оповещения"),
            Map.entry("Delete alert rule", "Удалить правило оповещения"),
            Map.entry("Create a new requirement", "Создать новое требование"),
            Map.entry("Match single requirement with tests using AI", "Сопоставить одно требование с тестами с помощью ИИ"),
            Map.entry("Match requirements with test cases using AI", "Сопоставить требования с тест-кейсами с помощью ИИ"),
            Map.entry("Create link between test case and requirement", "Создать связь между тест-кейсом и требованием"),
            Map.entry("Evaluate link confidence with AI", "Оценить уверенность связи с помощью ИИ"),
            Map.entry("Extract requirements from text using AI", "Извлечь требования из текста с помощью ИИ"),
            Map.entry("Extract requirements from uploaded file using AI", "Извлечь требования из загруженного файла с помощью ИИ"),
            Map.entry("Extract requirements and match them with tests", "Извлечь требования и сопоставить их с тестами"),
            Map.entry("List workspace skills", "Получить список навыков рабочей области"),
            Map.entry("Create a manual skill", "Создать навык вручную"),
            Map.entry("List skill versions", "Получить версии навыка"),
            Map.entry("Create a new immutable skill version", "Создать новую неизменяемую версию навыка"),
            Map.entry("Archive a skill", "Архивировать навык"),
            Map.entry("Preview server-side skill import from URL", "Предпросмотреть серверный импорт навыка по URL"),
            Map.entry("Commit a previously previewed skill import", "Завершить предварительно проверенный импорт навыка"),
            Map.entry("Retry failed post-run review", "Повторить неудачное ревью после запуска"),
            Map.entry("Replay post-run review with explicit admin approval guard", "Повторить ревью после запуска с явным административным подтверждением"),
            Map.entry("Roll back a journey artifact through existing learning rollback", "Откатить артефакт пути обучения через существующий механизм отката"),
            Map.entry("Create a task-board follow-up for a journey artifact", "Создать задачу follow-up для артефакта пути обучения"),
            Map.entry("Archive a journey artifact through existing services", "Архивировать артефакт пути обучения через существующие сервисы"),
            Map.entry("Roll back a promoted/canary learning candidate", "Откатить продвинутого или канареечного кандидата обучения"),
            Map.entry("Reject a learning candidate with audit reason", "Отклонить кандидата обучения с причиной для аудита"),
            Map.entry("Promote a learning candidate", "Продвинуть кандидата обучения"),
            Map.entry("Evaluate a learning candidate against trajectory evidence", "Оценить кандидата обучения по доказательствам траектории"),
            Map.entry("Get knowledge page tree", "Получить дерево страниц базы знаний"),
            Map.entry("Create a page tree node", "Создать узел дерева страниц"),
            Map.entry("Reset anomaly baseline", "Сбросить базовую линию аномалий"),
            Map.entry("Check anomaly for metric value", "Проверить аномалию значения метрики"),
            Map.entry("Get alerts", "Получить оповещения"),
            Map.entry("Create alert", "Создать оповещение"),
            Map.entry("Resolve alert", "Закрыть оповещение"),
            Map.entry("Acknowledge alert", "Подтвердить оповещение"),
            Map.entry("Get alert rules", "Получить правила оповещений"),
            Map.entry("Create alert rule", "Создать правило оповещения"),
            Map.entry("Request changes for a skill proposal", "Запросить изменения по предложению навыка"),
            Map.entry("Reject a skill proposal", "Отклонить предложение навыка"),
            Map.entry("Approve a skill proposal", "Утвердить предложение навыка"),
            Map.entry("Apply an approved skill proposal through AgentSkillLibraryWriter", "Применить утвержденное предложение навыка через запись в библиотеку"),
            Map.entry("Extract a skill candidate from a persisted runtime trajectory", "Извлечь кандидата навыка из сохраненной runtime-траектории"),
            Map.entry("Run background curator scan once", "Однократно запустить фоновую проверку куратора"),
            Map.entry("Retrieve scoped experience memory for task context", "Получить память опыта в области контекста задачи"),
            Map.entry("List experience memory records", "Получить записи памяти опыта"),
            Map.entry("Create experience memory record", "Создать запись памяти опыта"),
            Map.entry("Reject experience memory", "Отклонить память опыта"),
            Map.entry("Mark experience memory stale", "Пометить память опыта как устаревшую"),
            Map.entry("Record experience memory feedback", "Сохранить обратную связь по памяти опыта"),
            Map.entry("Archive experience memory", "Архивировать память опыта"),
            Map.entry("Activate reviewed experience memory", "Активировать проверенную память опыта"),
            Map.entry("Extract experience memory from runtime trajectory", "Извлечь память опыта из runtime-траектории"),
            Map.entry("Run experience memory curator", "Запустить куратора памяти опыта"),
            Map.entry("Run Agent Doctor health scan", "Запустить диагностику здоровья агента"),
            Map.entry("Review Agent Doctor repair proposal", "Проверить предложение восстановления Agent Doctor"),
            Map.entry("Apply approved Agent Doctor repair state through safe boundary", "Применить утвержденное восстановление Agent Doctor через безопасную границу"),
            Map.entry("Verify Agent Doctor diagnosis after repair", "Проверить диагноз Agent Doctor после восстановления"),
            Map.entry("Dismiss Agent Doctor diagnosis", "Закрыть диагноз Agent Doctor"),
            Map.entry("Get skill detail with current version, files and bindings", "Получить детали навыка с текущей версией, файлами и привязками"),
            Map.entry("Update skill metadata", "Обновить метаданные навыка"),
            Map.entry("Get links for requirement", "Получить связи требования"),
            Map.entry("Get links for test case", "Получить связи тест-кейса"),
            Map.entry("Get all requirements for project", "Получить все требования проекта"),
            Map.entry("Get uncovered requirements", "Получить непокрытые требования"),
            Map.entry("Get traceability statistics", "Получить статистику прослеживаемости"),
            Map.entry("Get traceability matrix for project", "Получить матрицу прослеживаемости проекта"),
            Map.entry("Get matching task status", "Получить статус задачи сопоставления"),
            Map.entry("List skills actually used by an agent run", "Получить навыки, фактически использованные запуском агента"),
            Map.entry("List post-run review records", "Получить записи ревью после запуска"),
            Map.entry("Get post-run review details", "Получить детали ревью после запуска"),
            Map.entry("List post-run review audit events", "Получить аудит-события ревью после запуска"),
            Map.entry("Get post-run review diagnostics", "Получить диагностику ревью после запуска"),
            Map.entry("List Learning Journey events", "Получить события пути обучения"),
            Map.entry("Get Learning Journey health counters", "Получить счетчики здоровья пути обучения"),
            Map.entry("Get safe redacted artifact diff", "Получить безопасный обезличенный diff артефакта"),
            Map.entry("Get redacted Learning Journey artifact details", "Получить обезличенные детали артефакта пути обучения"),
            Map.entry("Get learning loop rollout flags, dashboard counters and alert hints", "Получить флаги rollout, счетчики и подсказки оповещений цикла обучения"),
            Map.entry("List agent learning candidates", "Получить кандидатов обучения агентов"),
            Map.entry("Get agent learning candidate", "Получить кандидата обучения агента"),
            Map.entry("List candidate audit events", "Получить аудит-события кандидата"),
            Map.entry("List candidate evaluation runs", "Получить запуски оценки кандидата"),
            Map.entry("Get redacted learning candidate details", "Получить обезличенные детали кандидата обучения"),
            Map.entry("Get agent metrics history", "Получить историю метрик агента"),
            Map.entry("SSE stream for agent events", "SSE-поток событий агента"),
            Map.entry("Get alert stats", "Получить статистику оповещений"),
            Map.entry("Get active executions", "Получить активные выполнения"),
            Map.entry("List skill proposals", "Получить предложения навыков"),
            Map.entry("Get skill proposal detail", "Получить детали предложения навыка"),
            Map.entry("Get Agent Skill Curator diagnostics", "Получить диагностику куратора навыков"),
            Map.entry("List skill candidates", "Получить кандидатов навыков"),
            Map.entry("Get skill candidate detail", "Получить детали кандидата навыка"),
            Map.entry("Get experience memory record", "Получить запись памяти опыта"),
            Map.entry("List experience memory audit events", "Получить аудит-события памяти опыта"),
            Map.entry("Get experience memory diagnostics", "Получить диагностику памяти опыта"),
            Map.entry("List Agent Doctor health scans", "Получить сканы здоровья Agent Doctor"),
            Map.entry("Get Agent Doctor scan detail", "Получить детали скана Agent Doctor"),
            Map.entry("Get Agent Doctor diagnostics", "Получить диагностику Agent Doctor"),
            Map.entry("List Agent Doctor diagnoses", "Получить диагнозы Agent Doctor"),
            Map.entry("Get Agent Doctor diagnosis detail", "Получить детали диагноза Agent Doctor"),
            Map.entry("Cancel matching task", "Отменить задачу сопоставления"),
            Map.entry("Delete link", "Удалить связь"),
            Map.entry("Delete a page tree node without deleting the underlying item", "Удалить узел дерева без удаления связанного объекта")
    );

    private static final Map<String, String> RESPONSE_DESCRIPTIONS = Map.ofEntries(
            Map.entry("OK", "Успешно"),
            Map.entry("Created", "Создано"),
            Map.entry("No Content", "Нет содержимого"),
            Map.entry("Bad Request", "Некорректный запрос"),
            Map.entry("Unauthorized", "Требуется авторизация"),
            Map.entry("Forbidden", "Доступ запрещен"),
            Map.entry("Not Found", "Не найдено"),
            Map.entry("Conflict", "Конфликт состояния"),
            Map.entry("Internal Server Error", "Внутренняя ошибка сервера")
    );

    private static final Map<String, String> PROPERTY_DESCRIPTIONS = Map.ofEntries(
            Map.entry("id", "Уникальный идентификатор записи."),
            Map.entry("name", "Название, отображаемое пользователю или оператору."),
            Map.entry("title", "Краткий заголовок сущности."),
            Map.entry("description", "Подробное текстовое описание."),
            Map.entry("status", "Текущий статус обработки или жизненного цикла."),
            Map.entry("type", "Тип сущности или операции."),
            Map.entry("code", "Машиночитаемый код для фильтрации, диагностики или интеграций."),
            Map.entry("message", "Сообщение для пользователя, журнала или диагностики."),
            Map.entry("reason", "Причина выбранного решения или состояния."),
            Map.entry("recommendation", "Рекомендованное действие или следующий шаг."),
            Map.entry("createdAt", "Дата и время создания записи."),
            Map.entry("updatedAt", "Дата и время последнего обновления записи."),
            Map.entry("createdBy", "Пользователь или процесс, создавший запись."),
            Map.entry("updatedBy", "Пользователь или процесс, последним обновивший запись."),
            Map.entry("startedAt", "Дата и время начала выполнения."),
            Map.entry("completedAt", "Дата и время завершения выполнения."),
            Map.entry("projectId", "Идентификатор проекта, к которому относится запись."),
            Map.entry("tenantId", "Идентификатор tenant-области для изоляции данных."),
            Map.entry("sessionId", "Идентификатор пользовательской или runtime-сессии."),
            Map.entry("runId", "Идентификатор запуска."),
            Map.entry("taskId", "Идентификатор задачи."),
            Map.entry("userId", "Идентификатор пользователя."),
            Map.entry("agentName", "Имя агента."),
            Map.entry("agentId", "Идентификатор агента."),
            Map.entry("modelName", "Имя используемой LLM-модели."),
            Map.entry("inputTokens", "Количество входных токенов."),
            Map.entry("outputTokens", "Количество выходных токенов."),
            Map.entry("totalTokens", "Общее количество затраченных токенов."),
            Map.entry("durationMs", "Длительность выполнения в миллисекундах."),
            Map.entry("metadata", "Дополнительные структурированные метаданные."),
            Map.entry("payload", "Полезная нагрузка запроса, ответа или события."),
            Map.entry("items", "Список вложенных элементов."),
            Map.entry("errors", "Список ошибок валидации или выполнения."),
            Map.entry("warnings", "Список предупреждений."),
            Map.entry("result", "Результат выполнения операции."),
            Map.entry("results", "Список результатов выполнения операции."),
            Map.entry("enabled", "Признак включения настройки или функции."),
            Map.entry("valid", "Признак успешной валидации.")
    );

    @Bean
    public OpenApiCustomizer russianOpenApiCustomizer() {
        return this::localize;
    }

    private void localize(OpenAPI openApi) {
        localizeServers(openApi);
        localizeTags(openApi);
        localizePaths(openApi);
        localizeSchemas(openApi);
    }

    private void localizeServers(OpenAPI openApi) {
        if (openApi.getServers() == null) {
            return;
        }
        for (Server server : openApi.getServers()) {
            String description = clean(server.getDescription());
            server.setDescription(isBlank(description) || isEnglishOnly(description)
                    ? "Сервер приложения"
                    : description);
        }
    }

    private void localizeTags(OpenAPI openApi) {
        if (openApi.getTags() == null) {
            return;
        }
        for (Tag tag : openApi.getTags()) {
            String originalName = clean(tag.getName());
            tag.setName(localizeTagName(originalName));
            tag.setDescription(localizeDescription(clean(tag.getDescription()), () ->
                    "Раздел API для операций группы «" + tag.getName() + "»."));
        }
    }

    private void localizePaths(OpenAPI openApi) {
        if (openApi.getPaths() == null) {
            return;
        }
        openApi.getPaths().forEach((path, pathItem) -> pathItem.readOperationsMap()
                .forEach((method, operation) -> localizeOperation(path, method, operation)));
    }

    private void localizeOperation(String path, PathItem.HttpMethod method, Operation operation) {
        operation.setSummary(localizeOperationText(clean(operation.getSummary()), path, method));
        operation.setDescription(localizeDescription(clean(operation.getDescription()), () ->
                "Операция " + method.name() + " для ресурса " + path + "."));
        if (operation.getTags() != null) {
            operation.setTags(operation.getTags().stream()
                    .map(this::clean)
                    .map(this::localizeTagName)
                    .toList());
        }
        if (operation.getParameters() != null) {
            for (Parameter parameter : operation.getParameters()) {
                parameter.setDescription(localizeParameterDescription(parameter));
            }
        }
        RequestBody requestBody = operation.getRequestBody();
        if (requestBody != null) {
            requestBody.setDescription(localizeDescription(clean(requestBody.getDescription()), () ->
                    "Тело запроса для операции " + method.name() + " " + path + "."));
        }
        if (operation.getResponses() != null) {
            operation.getResponses().forEach((code, response) -> localizeResponse(code, response));
        }
    }

    private String localizeOperationText(String value, String path, PathItem.HttpMethod method) {
        if (isBlank(value)) {
            return fallbackOperationSummary(path, method);
        }
        String translated = OPERATION_TEXTS.get(value);
        if (translated != null) {
            return translated;
        }
        return isEnglishOnly(value) ? fallbackOperationSummary(path, method) : value;
    }

    private String fallbackOperationSummary(String path, PathItem.HttpMethod method) {
        return switch (method) {
            case GET -> "Получить данные ресурса " + path;
            case POST -> "Создать или запустить операцию ресурса " + path;
            case PUT -> "Обновить ресурс " + path;
            case PATCH -> "Частично обновить ресурс " + path;
            case DELETE -> "Удалить или отменить ресурс " + path;
            default -> "Выполнить операцию " + method.name() + " для ресурса " + path;
        };
    }

    private String localizeParameterDescription(Parameter parameter) {
        String description = clean(parameter.getDescription());
        if (!isBlank(description) && !isEnglishOnly(description)) {
            return description;
        }
        String name = parameter.getName();
        String location = parameter.getIn();
        return "Параметр " + readableIdentifier(name) + " (" + name + ")"
                + (StringUtils.hasText(location) ? " в области " + location : "") + ".";
    }

    private void localizeResponse(String code, ApiResponse response) {
        String description = clean(response.getDescription());
        String translated = RESPONSE_DESCRIPTIONS.get(description);
        if (translated != null) {
            response.setDescription(translated);
        } else {
            response.setDescription(localizeDescription(description, () ->
                    "HTTP-ответ с кодом " + code + "."));
        }
    }

    private void localizeSchemas(OpenAPI openApi) {
        if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
            return;
        }
        Set<Schema<?>> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        openApi.getComponents().getSchemas().forEach((schemaName, schema) ->
                localizeSchema(schemaName, schema, seen));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void localizeSchema(String schemaName, Schema schema, Set<Schema<?>> seen) {
        if (schema == null || !seen.add(schema)) {
            return;
        }
        String description = clean(schema.getDescription());
        if (isBlank(description) || isEnglishOnly(description)) {
            schema.setDescription(schemaDescription(schemaName));
        } else {
            schema.setDescription(description);
        }
        Map<String, Schema> properties = schema.getProperties();
        if (properties != null) {
            properties.forEach((propertyName, propertySchema) -> {
                String propertyDescription = clean(propertySchema.getDescription());
                if (isBlank(propertyDescription) || isEnglishOnly(propertyDescription)) {
                    propertySchema.setDescription(propertyDescription(schemaName, propertyName));
                } else {
                    propertySchema.setDescription(propertyDescription);
                }
                localizeSchema(propertyName, propertySchema, seen);
            });
        }
        if (schema.getItems() != null) {
            localizeSchema(schemaName + "Item", schema.getItems(), seen);
        }
        localizeNestedSchemas(schemaName, schema.getAllOf(), seen);
        localizeNestedSchemas(schemaName, schema.getAnyOf(), seen);
        localizeNestedSchemas(schemaName, schema.getOneOf(), seen);
    }

    @SuppressWarnings("rawtypes")
    private void localizeNestedSchemas(String schemaName, List<Schema> schemas, Set<Schema<?>> seen) {
        if (schemas == null) {
            return;
        }
        for (Schema schema : schemas) {
            localizeSchema(schemaName, schema, seen);
        }
    }

    private String schemaDescription(String schemaName) {
        String readable = readableIdentifier(schemaName);
        if (schemaName.endsWith("Request")) {
            return "Схема запроса API «" + readable + "».";
        }
        if (schemaName.endsWith("Response")) {
            return "Схема ответа API «" + readable + "».";
        }
        if (schemaName.endsWith("Dto") || schemaName.endsWith("DTO")) {
            return "DTO «" + readable + "», используемый в API.";
        }
        if (schemaName.endsWith("Error")) {
            return "Схема ошибки «" + readable + "».";
        }
        if (schemaName.endsWith("Event")) {
            return "Схема события «" + readable + "».";
        }
        if (schemaName.endsWith("Result")) {
            return "Схема результата «" + readable + "».";
        }
        return "Схема данных «" + readable + "».";
    }

    private String propertyDescription(String schemaName, String propertyName) {
        String known = PROPERTY_DESCRIPTIONS.get(propertyName);
        if (known != null) {
            return known;
        }
        if (propertyName.endsWith("Id")) {
            return "Идентификатор: " + readableIdentifier(propertyName.substring(0, propertyName.length() - 2)) + ".";
        }
        if (propertyName.endsWith("At")) {
            return "Дата и время события: " + readableIdentifier(propertyName) + ".";
        }
        if (propertyName.startsWith("is") || propertyName.startsWith("has")) {
            return "Логический признак «" + readableIdentifier(propertyName) + "».";
        }
        return "Поле «" + readableIdentifier(propertyName) + "» схемы «" + readableIdentifier(schemaName) + "».";
    }

    private String localizeTagName(String value) {
        if (isBlank(value)) {
            return "Документация API";
        }
        String translated = TAG_NAMES.get(value);
        if (translated != null) {
            return translated;
        }
        return isEnglishOnly(value) ? "Раздел API «" + readableIdentifier(value) + "»" : value;
    }

    private String localizeDescription(String value, java.util.function.Supplier<String> fallback) {
        if (isBlank(value)) {
            return fallback.get();
        }
        return isEnglishOnly(value) ? fallback.get() : value;
    }

    private String clean(String value) {
        if (value == null) {
            return null;
        }
        String repaired = repairMojibake(value, StandardCharsets.ISO_8859_1);
        repaired = repairMojibake(repaired, WINDOWS_1251);
        return repaired.trim();
    }

    private String repairMojibake(String value, Charset sourceCharset) {
        if (!looksLikeMojibake(value) || !sourceCharset.newEncoder().canEncode(value)) {
            return value;
        }
        try {
            String decoded = new String(value.getBytes(sourceCharset), StandardCharsets.UTF_8);
            return scoreText(decoded) > scoreText(value) ? decoded : value;
        } catch (RuntimeException ignored) {
            return value;
        }
    }

    private boolean looksLikeMojibake(String value) {
        return MOJIBAKE_MARKERS.stream().anyMatch(value::contains);
    }

    private int scoreText(String value) {
        int cyrillicLetters = 0;
        for (int i = 0; i < value.length(); i++) {
            if (CYRILLIC.matcher(String.valueOf(value.charAt(i))).matches()) {
                cyrillicLetters++;
            }
        }
        int mojibakePenalty = MOJIBAKE_MARKERS.stream()
                .mapToInt(marker -> countOccurrences(value, marker))
                .sum() * 5;
        return cyrillicLetters - mojibakePenalty;
    }

    private int countOccurrences(String value, String marker) {
        int count = 0;
        int index = 0;
        while ((index = value.indexOf(marker, index)) >= 0) {
            count++;
            index += marker.length();
        }
        return count;
    }

    private boolean isEnglishOnly(String value) {
        return StringUtils.hasText(value)
                && LATIN_WORD.matcher(value).find()
                && !CYRILLIC.matcher(value).find();
    }

    private boolean isBlank(String value) {
        return !StringUtils.hasText(value);
    }

    private String readableIdentifier(String value) {
        if (!StringUtils.hasText(value)) {
            return "без названия";
        }
        String normalized = value
                .replace('_', ' ')
                .replace('-', ' ')
                .replaceAll("([a-zа-яё])([A-ZА-ЯЁ])", "$1 $2")
                .replaceAll("\\s+", " ")
                .trim();
        Map<String, String> replacements = new LinkedHashMap<>();
        replacements.put(" id", " идентификатор");
        replacements.put(" Id", " идентификатор");
        replacements.put(" dto", " DTO");
        replacements.put(" Dto", " DTO");
        String result = normalized;
        for (Map.Entry<String, String> replacement : replacements.entrySet()) {
            result = result.replace(replacement.getKey(), replacement.getValue());
        }
        return result.toLowerCase(Locale.ROOT);
    }
}
