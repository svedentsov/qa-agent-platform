package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.support.AgentPromptBuilder;
import com.example.ragollama.tms.application.service.agents.support.ChatAgentUtils;
import com.example.ragollama.tms.application.service.agents.support.dto.AssistantResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * L3 Specialist Agent: AI-powered Bot Assistant.
 * Интеллектуальный помощник для навигации по системе и ответов на вопросы.
 * 
 * Функциональность:
 * - Мгновенные ответы на вопросы о системе
 * - Навигация по документации
 * - Помощь в настройке тестирования
 * - Поддержка интеграций (Jira, Confluence)
 * - 24/7 поддержка пользователей
 */
@Slf4j
@Component
@AgentMetadata(
        name = "ai-bot-assistant",
        description = "AI-помощник для навигации и ответов на вопросы о системе",
        level = AgentLevel.L3,
        categories = {"SUPPORT", "AI", "CHAT"})
public class AIBotAssistant extends AbstractLlmAgent {

    // База знаний о системе
    private static final Map<String, String> KNOWLEDGE_BASE = new LinkedHashMap<>();

    static {
        KNOWLEDGE_BASE.put("test-execution", """
                Запуск тестов:
                
                1. Ручной запуск:
                   - Откройте Test Plan
                   - Нажмите "Start Run"
                   - Выполняйте тесты по очереди
                
                2. Автоматический запуск:
                   - Интегрируйте с CI/CD
                   - Настройте webhook
                   - Результаты загрузятся автоматически
                
                3. Статусы выполнения:
                   - PASSED - тест пройден
                   - FAILED - тест упал
                   - BLOCKED - тест заблокирован
                   - SKIPPED - тест пропущен
                """);

        KNOWLEDGE_BASE.put("jira-integration", """
                Интеграция с Jira:
                
                1. Настройка:
                   - Перейдите в Settings > Integrations
                   - Добавьте Jira connection
                   - Укажите URL и API token
                
                2. Связывание тестов:
                   - Добавьте Jira key в тест-кейс
                   - Используйте автоматический импорт
                
                3. Синхронизация:
                   - Статусы синхронизируются автоматически
                   - Дефекты создаются из failed тестов
                """);

        KNOWLEDGE_BASE.put("test-case-creation", """
                Создание тест-кейсов:
                
                1. Вручную:
                   - Нажмите "New Test Case"
                   - Заполните обязательные поля
                   - Добавьте шаги
                
                2. AI-генерация:
                   - Укажите требования
                   - Выберите тип генерации
                   - Одобрите результат
                
                3. Импорт:
                   - Из Jira (Issues)
                   - Из Confluence
                   - Из CSV/JSON файлов
                """);

        KNOWLEDGE_BASE.put("test-plan", """
                Test Plans (Тест-планы):
                
                1. Создание:
                   - Определите scope тестирования
                   - Выберите тест-кейсы
                   - Установите timeline
                
                2. Типы планов:
                   - Regression - регрессия
                   - Smoke - дымовое тестирование
                   - Feature - тестирование фичи
                   - Release - релизное тестирование
                
                3. Метрики:
                   - Coverage - покрытие
                   - Pass rate - процент прохода
                   - Duration - длительность
                """);

        KNOWLEDGE_BASE.put("ai-features", """
                AI-функции системы:
                
                1. Генерация тестов:
                   - Из требований
                   - Из user stories
                   - Из существующих тестов
                
                2. Анализ:
                   - Поиск дубликатов
                   - Кластеризация
                   - Анализ покрытия
                
                3. Умные теги:
                   - Автоматическая классификация
                   - Приоритизация
                """);

        KNOWLEDGE_BASE.put("filtering", """
                Фильтрация и поиск:
                
                1. Быстрые фильтры:
                   - По статусу
                   - По приоритету
                   - По тегам
                
                2. Расширенный поиск:
                   - По тексту
                   - По атрибутам
                   - По дате изменения
                
                3. Сохраненные фильтры:
                   - Создайте фильтр
                   - Сохраните для повторного использования
                   - Поделитесь с командой
                """);

        KNOWLEDGE_BASE.put("reports", """
                Отчеты:
                
                1. Стандартные отчеты:
                   - Test Execution Report
                   - Coverage Report
                   - Traceability Matrix
                
                2. Аналитика:
                   - Тренды качества
                   - Статистика по периодам
                   - Метрики команды
                
                3. Экспорт:
                   - PDF
                   - Excel
                   - HTML
                """);

        KNOWLEDGE_BASE.put("best-practices", """
                Лучшие практики:
                
                1. Организация:
                   - Группируйте тесты по функциональности
                   - Используйте теги для классификации
                   - Поддерживайте актуальность
                
                2. Написание тестов:
                   - Один тест - один сценарий
                   - Понятные названия
                   - Детальные шаги
                
                3. Поддержание:
                   - Регулярно удаляйте дубликаты
                   - Обновляйте при изменениях
                   - Анализируйте падения
                """);
    }

    public AIBotAssistant(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentPromptBuilder promptBuilder) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, promptBuilder);
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        String question = (String) context.getInput("question");
        String language = (String) context.getInputOrDefault("language", "ru");
        UUID projectId = extractProjectId(context);
        String userName = (String) context.getInputOrDefault("userName", "User");

        return processQuestion(question, language, projectId, userName, context);
    }

    private Mono<AgentResult> processQuestion(
            String question,
            String language,
            UUID projectId,
            String userName,
            AgentContext context) {

        return publishProgress(10, "Analyzing question", null, projectId)
                .then(Mono.defer(() -> Mono.just(ChatAgentUtils.identifyTopic(question))))
                .flatMap(topic -> publishProgress(40, "Searching knowledge base", null, projectId)
                        .then(Mono.defer(() -> findRelevantKnowledge(topic, question))))
                .flatMap(knowledge -> publishProgress(70, "Generating response", null, projectId)
                        .then(generateResponse(question, knowledge, language)))
                .flatMap(response -> publishProgress(95, "Finalizing", null, projectId)
                        .thenReturn(buildAssistantResponse(response, projectId, userName)));
    }

    private Mono<String> findRelevantKnowledge(String topic, String question) {
        String knowledge = KNOWLEDGE_BASE.get(topic);

        if (knowledge == null && question != null) {
            knowledge = KNOWLEDGE_BASE.values().stream()
                    .filter(v -> v.toLowerCase().contains(question.toLowerCase()))
                    .findFirst()
                    .orElse(null);
        }

        if (knowledge == null) {
            knowledge = """
                    Система управления тестированием (TMS) предоставляет:
                    
                    1. Управление тест-кейсами
                    2. Тест-планы и прогоны
                    3. AI-генерация тестов
                    4. Интеграции с Jira, Confluence
                    5. Отчетность и аналитика
                    
                    Задайте конкретный вопрос для получения детальной информации.
                    """;
        }

        return Mono.just(knowledge);
    }

    private Mono<AssistantResponse> generateResponse(
            String question,
            String knowledge,
            String language) {

        boolean isRu = ChatAgentUtils.isRussian(language);
        AssistantResponse response = new AssistantResponse();
        response.setQuestion(question);
        response.setLanguage(language);
        response.setAnswer(formatAnswer(question, knowledge, isRu));
        response.setSuggestions(generateSuggestions(question));
        response.setRelatedTopics(findRelatedTopics(question));
        response.setTimestamp(OffsetDateTime.now());

        return Mono.just(response);
    }

    private String formatAnswer(String question, String knowledge, boolean isRu) {
        return String.format("%s\n\n%s\n\n%s",
                isRu ? "👋 Здравствуйте! Вот что я нашёл по вашему вопросу:" : "👋 Hello! Here's what I found for your question:",
                knowledge,
                isRu ? "💡 Нужна дополнительная информация? Задайте уточняющий вопрос!" : "💡 Need more information? Ask a follow-up question!");
    }

    private List<String> generateSuggestions(String question) {
        if (question == null) {
            return List.of(
                    "Как создать тест-кейс?",
                    "Как настроить интеграцию с Jira?",
                    "Какие AI-функции доступны?"
            );
        }

        if (ChatAgentUtils.containsAny(question, "test", "тест")) {
            return List.of("Как запустить тесты?", "Как создать тест-план?", "Какие есть лучшие практики?");
        } else if (ChatAgentUtils.containsAny(question, "jira", "интеграция")) {
            return List.of("Как синхронизировать статусы?", "Как импортировать задачи из Jira?");
        } else if (ChatAgentUtils.containsAny(question, "ai", "ии")) {
            return List.of("Как сгенерировать тесты с AI?", "Как работает поиск дубликатов?");
        }

        return List.of("Какие есть типы тест-планов?", "Как создавать отчеты?", "Какие есть лучшие практики?");
    }

    private List<String> findRelatedTopics(String question) {
        if (question == null) {
            return List.of("test-case-creation", "test-execution", "ai-features");
        }

        if (ChatAgentUtils.containsAny(question, "jira")) {
            return List.of("test-execution", "reports");
        } else if (ChatAgentUtils.containsAny(question, "ai")) {
            return List.of("test-case-creation", "filtering");
        }

        return List.of("ai-features", "reports");
    }

    private AgentResult buildAssistantResponse(
            AssistantResponse response,
            UUID projectId,
            String userName) {

        return resultBuilder()
                .projectId(projectId)
                .message("AI Assistant response for: " + response.getQuestion())
                .data("question", response.getQuestion())
                .data("answer", response.getAnswer())
                .data("suggestions", response.getSuggestions())
                .data("relatedTopics", response.getRelatedTopics())
                .data("language", response.getLanguage())
                .data("userName", userName)
                .data("timestamp", response.getTimestamp().toString())
                .analyzedAt()
                .metric("responseGenerated", 1)
                .buildWithTiming();
    }
}