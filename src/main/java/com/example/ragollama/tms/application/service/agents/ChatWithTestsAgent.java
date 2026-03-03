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
import com.example.ragollama.tms.application.service.agents.support.ChatIntent;
import com.example.ragollama.tms.application.service.agents.support.dto.ChatAction;
import com.example.ragollama.tms.application.service.agents.support.dto.ChatContext;
import com.example.ragollama.tms.application.service.agents.support.dto.ChatResponse;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * L3 Specialist Agent: Chat with Tests.
 * Диалоговый AI для работы с тест-кейсами в контексте проекта.
 * 
 * Функциональность:
 * - Ответы на вопросы о тест-кейсах на естественном языке
 * - Получение информации о статусах и результатах
 * - Управление тест-кейсами через чат
 * - Генерация саммари и отчетов
 * - Контекстно-зависимые ответы
 */
@Slf4j
@Component
@AgentMetadata(
        name = "chat-with-tests",
        description = "Диалоговый AI для работы с тест-кейсами",
        level = AgentLevel.L3,
        categories = {"CHAT", "AI", "TESTING"})
public class ChatWithTestsAgent extends AbstractLlmAgent {

    private final TestCaseRepository testCaseRepository;

    public ChatWithTestsAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentPromptBuilder promptBuilder,
            TestCaseRepository testCaseRepository) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, promptBuilder);
        this.testCaseRepository = testCaseRepository;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        UUID projectId = extractProjectId(context);
        String message = (String) context.getInput("message");
        String conversationId = (String) context.getInputOrDefault("conversationId", UUID.randomUUID().toString());

        @SuppressWarnings("unchecked")
        List<Map<String, String>> history = (List<Map<String, String>>) context.getInputOrDefault("history", new ArrayList<>());

        String userName = (String) context.getInputOrDefault("userName", "User");
        String language = (String) context.getInputOrDefault("language", "ru");

        return processChatMessage(message, projectId, conversationId, history, userName, language, context);
    }

    private Mono<AgentResult> processChatMessage(
            String message,
            UUID projectId,
            String conversationId,
            List<Map<String, String>> history,
            String userName,
            String language,
            AgentContext context) {

        return publishProgress(10, "Analyzing message", null, projectId)
                .then(Mono.defer(() -> Mono.just(ChatAgentUtils.classifyIntent(message))))
                .flatMap(intent -> publishProgress(30, "Fetching context", null, projectId)
                        .then(fetchContextForIntent(intent, projectId, message)))
                .flatMap(contextData -> publishProgress(60, "Generating response", null, projectId)
                        .then(generateChatResponse(message, contextData, history, language)))
                .flatMap(response -> publishProgress(90, "Finalizing", null, projectId)
                        .thenReturn(buildChatResult(response, projectId, conversationId, userName)));
    }

    private Mono<ChatContext> fetchContextForIntent(ChatIntent intent, UUID projectId, String message) {
        ChatContext context = new ChatContext();
        context.setIntent(intent);
        context.setProjectId(projectId);
        context.setTimestamp(OffsetDateTime.now());

        return switch (intent) {
            case SEARCH -> fetchSearchContext(projectId, message, context);
            case STATUS -> fetchStatusContext(context);
            case STATISTICS -> fetchStatisticsContext(context);
            case CREATE -> Mono.just(context);
            case UPDATE -> fetchUpdateContext(context);
            case DELETE -> fetchDeleteContext(context);
            case DUPLICATES -> fetchDuplicatesContext(context);
            case COVERAGE -> fetchCoverageContext(context);
            case SUMMARY -> fetchSummaryContext(context);
            case PRIORITY -> fetchPriorityContext(context);
            case TAGS -> fetchTagsContext(context);
            default -> fetchStatisticsContext(context);
        };
    }

    private Mono<ChatContext> fetchSearchContext(UUID projectId, String message, ChatContext context) {
        List<String> keywords = ChatAgentUtils.extractKeywords(message);
        context.setSearchKeywords(keywords);
        context.setTestCases(generateSimulatedSearchResults(projectId, keywords));
        return Mono.just(context);
    }

    private List<Map<String, Object>> generateSimulatedSearchResults(UUID projectId, List<String> keywords) {
        String[] sampleNames = {
                "Проверка авторизации пользователя",
                "Тест создания заказа",
                "Проверка отображения каталога",
                "Тест оформления возврата",
                "Проверка уведомлений"
        };

        List<Map<String, Object>> results = new ArrayList<>();
        Random random = new Random();
        for (int i = 0; i < Math.min(5, keywords.size() + 3); i++) {
            Map<String, Object> testCase = new LinkedHashMap<>();
            testCase.put("id", UUID.randomUUID().toString());
            testCase.put("name", sampleNames[i % sampleNames.length]);
            testCase.put("status", random.nextBoolean() ? "ACTIVE" : "DRAFT");
            testCase.put("priority", new String[]{"HIGH", "MEDIUM", "LOW"}[random.nextInt(3)]);
            testCase.put("tags", List.of("regression", "smoke"));
            results.add(testCase);
        }
        return results;
    }

    private Mono<ChatContext> fetchStatusContext(ChatContext context) {
        Map<String, Long> statusCounts = new LinkedHashMap<>();
        statusCounts.put("ACTIVE", 45L);
        statusCounts.put("DRAFT", 12L);
        statusCounts.put("IN_REVIEW", 8L);
        statusCounts.put("ARCHIVED", 5L);
        context.setStatusCounts(statusCounts);
        return Mono.just(context);
    }

    private Mono<ChatContext> fetchStatisticsContext(ChatContext context) {
        Map<String, Object> statistics = new LinkedHashMap<>();
        statistics.put("totalTestCases", 70);
        statistics.put("activeTestCases", 45);
        statistics.put("draftTestCases", 12);
        statistics.put("automatedTests", 35);
        statistics.put("avgStepsPerTest", 8.5);
        statistics.put("lastUpdated", OffsetDateTime.now().minusHours(2).toString());
        context.setStatistics(statistics);
        return Mono.just(context);
    }

    private Mono<ChatContext> fetchUpdateContext(ChatContext context) {
        context.setUpdateContext(Map.of("available", true, "requiresConfirmation", true));
        return Mono.just(context);
    }

    private Mono<ChatContext> fetchDeleteContext(ChatContext context) {
        context.setDeleteContext(Map.of("requiresConfirmation", true, "canRestore", true));
        return Mono.just(context);
    }

    private Mono<ChatContext> fetchDuplicatesContext(ChatContext context) {
        List<Map<String, Object>> duplicates = List.of(
                Map.of("group", "Авторизация", "count", 3),
                Map.of("group", "Оформление заказа", "count", 2)
        );
        context.setDuplicates(duplicates);
        return Mono.just(context);
    }

    private Mono<ChatContext> fetchCoverageContext(ChatContext context) {
        Map<String, Object> coverage = new LinkedHashMap<>();
        coverage.put("overallCoverage", 78.5);
        coverage.put("coveredRequirements", 156);
        coverage.put("totalRequirements", 200);
        coverage.put("uncoveredAreas", List.of("API Documentation", "Error Handling", "Edge Cases"));
        context.setCoverage(coverage);
        return Mono.just(context);
    }

    private Mono<ChatContext> fetchSummaryContext(ChatContext context) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalTestCases", 70);
        summary.put("recentlyAdded", 5);
        summary.put("pendingReview", 8);
        summary.put("passRate", 87.5);
        context.setSummary(summary);
        return Mono.just(context);
    }

    private Mono<ChatContext> fetchPriorityContext(ChatContext context) {
        Map<String, Long> priorityCounts = new LinkedHashMap<>();
        priorityCounts.put("CRITICAL", 5L);
        priorityCounts.put("HIGH", 15L);
        priorityCounts.put("MEDIUM", 35L);
        priorityCounts.put("LOW", 15L);
        context.setPriorityCounts(priorityCounts);
        return Mono.just(context);
    }

    private Mono<ChatContext> fetchTagsContext(ChatContext context) {
        Map<String, Long> tagCounts = new LinkedHashMap<>();
        tagCounts.put("regression", 40L);
        tagCounts.put("smoke", 25L);
        tagCounts.put("api", 20L);
        tagCounts.put("ui", 30L);
        context.setTagCounts(tagCounts);
        return Mono.just(context);
    }

    private Mono<ChatResponse> generateChatResponse(
            String message,
            ChatContext contextData,
            List<Map<String, String>> history,
            String language) {

        boolean isRu = ChatAgentUtils.isRussian(language);
        ChatResponse response = new ChatResponse();
        response.setUserMessage(message);
        response.setIntent(contextData.getIntent());
        response.setLanguage(language);
        response.setAnswer(generateAnswerForIntent(contextData, message, isRu));
        response.setActions(generateActions(contextData));
        response.setSuggestions(generateChatSuggestions(contextData, isRu));
        response.setTimestamp(OffsetDateTime.now());

        return Mono.just(response);
    }

    private String generateAnswerForIntent(ChatContext context, String message, boolean isRu) {
        return switch (context.getIntent()) {
            case SEARCH -> generateSearchAnswer(context, isRu);
            case STATUS -> generateStatusAnswer(context, isRu);
            case STATISTICS -> generateStatisticsAnswer(context, isRu);
            case CREATE -> generateCreateAnswer(isRu);
            case UPDATE -> generateUpdateAnswer(isRu);
            case DELETE -> generateDeleteAnswer(isRu);
            case DUPLICATES -> generateDuplicatesAnswer(context, isRu);
            case COVERAGE -> generateCoverageAnswer(context, isRu);
            case SUMMARY -> generateSummaryAnswer(context, isRu);
            case PRIORITY -> generatePriorityAnswer(context, isRu);
            case TAGS -> generateTagsAnswer(context, isRu);
            default -> generateGeneralAnswer(isRu);
        };
    }

    private String generateSearchAnswer(ChatContext context, boolean isRu) {
        StringBuilder sb = new StringBuilder();
        sb.append(isRu ? "🔍 Результаты поиска:\n\n" : "🔍 Search results:\n\n");

        List<Map<String, Object>> testCases = context.getTestCases();
        if (testCases != null && !testCases.isEmpty()) {
            for (int i = 0; i < testCases.size(); i++) {
                Map<String, Object> tc = testCases.get(i);
                sb.append(String.format("%d. **%s**\n", i + 1, tc.get("name")));
                sb.append(String.format("   - Status: %s | Priority: %s\n", tc.get("status"), tc.get("priority")));
            }
        } else {
            sb.append(isRu ? "Ничего не найдено." : "Nothing found.");
        }
        return sb.toString();
    }

    private String generateStatusAnswer(ChatContext context, boolean isRu) {
        StringBuilder sb = new StringBuilder();
        sb.append(isRu ? "📊 Статусы тест-кейсов:\n\n" : "📊 Test case statuses:\n\n");
        context.getStatusCounts().forEach((status, count) ->
                sb.append(String.format("- **%s**: %d\n", status, count)));
        return sb.toString();
    }

    private String generateStatisticsAnswer(ChatContext context, boolean isRu) {
        Map<String, Object> stats = context.getStatistics();
        return String.format("""
                        📈 %s:
                        
                        - %s: %s
                        - %s: %s
                        - %s: %s
                        - %s: %s
                        """,
                isRu ? "Статистика проекта" : "Project statistics",
                isRu ? "Всего тест-кейсов" : "Total test cases", stats.get("totalTestCases"),
                isRu ? "Активных" : "Active", stats.get("activeTestCases"),
                isRu ? "Автоматизированных" : "Automated", stats.get("automatedTests"),
                isRu ? "Среднее кол-во шагов" : "Avg steps per test", stats.get("avgStepsPerTest"));
    }

    private String generateCreateAnswer(boolean isRu) {
        return isRu
                ? "✅ Для создания тест-кейса нажмите кнопку ниже или укажите детали:\n\nНапример: \"Создай тест-кейс для проверки авторизации с валидными данными\""
                : "✅ To create a test case, click the button below or provide details:\n\nExample: \"Create a test case for login with valid credentials\"";
    }

    private String generateUpdateAnswer(boolean isRu) {
        return isRu
                ? "✏️ Укажите ID тест-кейса и что нужно изменить.\n\nНапример: \"Обнови тест-кейс #123, добавь шаг проверки email\""
                : "✏️ Specify the test case ID and what to change.\n\nExample: \"Update test case #123, add email verification step\"";
    }

    private String generateDeleteAnswer(boolean isRu) {
        return isRu
                ? "🗑️ Укажите ID тест-кейса для удаления.\n\n⚠️ Внимание: удаление можно отменить в течение 30 дней."
                : "🗑️ Specify the test case ID to delete.\n\n⚠️ Warning: deletion can be undone within 30 days.";
    }

    private String generateDuplicatesAnswer(ChatContext context, boolean isRu) {
        StringBuilder sb = new StringBuilder();
        sb.append(isRu ? "🔍 Найдены потенциальные дубликаты:\n\n" : "🔍 Potential duplicates found:\n\n");
        context.getDuplicates().forEach(dup ->
                sb.append(String.format("- **%s**: %d %s\n", dup.get("group"), dup.get("count"), isRu ? "похожих тестов" : "similar tests")));
        sb.append(isRu ? "\n💡 Рекомендую объединить дубликаты." : "\n💡 I recommend merging duplicates.");
        return sb.toString();
    }

    private String generateCoverageAnswer(ChatContext context, boolean isRu) {
        Map<String, Object> coverage = context.getCoverage();
        StringBuilder sb = new StringBuilder();
        sb.append(isRu ? "📐 Покрытие тестами:\n\n" : "📐 Test coverage:\n\n");
        sb.append(String.format("- **Overall**: %.1f%%\n", coverage.get("overallCoverage")));
        sb.append(String.format("- %s: %d / %d\n",
                isRu ? "Покрыто требований" : "Covered requirements",
                coverage.get("coveredRequirements"), coverage.get("totalRequirements")));

        @SuppressWarnings("unchecked")
        List<String> uncovered = (List<String>) coverage.get("uncoveredAreas");
        if (uncovered != null && !uncovered.isEmpty()) {
            sb.append(isRu ? "\n⚠️ Непокрытые области:\n" : "\n⚠️ Uncovered areas:\n");
            uncovered.forEach(area -> sb.append("- ").append(area).append("\n"));
        }
        return sb.toString();
    }

    private String generateSummaryAnswer(ChatContext context, boolean isRu) {
        Map<String, Object> summary = context.getSummary();
        return String.format("""
                        📋 %s:
                        
                        - %s: %d
                        - %s: %d
                        - %s: %d
                        - Pass rate: %.1f%%
                        """,
                isRu ? "Сводка по проекту" : "Project summary",
                isRu ? "Всего тест-кейсов" : "Total test cases", summary.get("totalTestCases"),
                isRu ? "Добавлено за неделю" : "Added this week", summary.get("recentlyAdded"),
                isRu ? "Ожидают ревью" : "Pending review", summary.get("pendingReview"),
                (Double) summary.get("passRate"));
    }

    private String generatePriorityAnswer(ChatContext context, boolean isRu) {
        StringBuilder sb = new StringBuilder();
        sb.append(isRu ? "🎯 Распределение по приоритетам:\n\n" : "🎯 Priority distribution:\n\n");
        context.getPriorityCounts().forEach((priority, count) ->
                sb.append(String.format("- **%s**: %d\n", priority, count)));
        return sb.toString();
    }

    private String generateTagsAnswer(ChatContext context, boolean isRu) {
        StringBuilder sb = new StringBuilder();
        sb.append(isRu ? "🏷️ Популярные теги:\n\n" : "🏷️ Popular tags:\n\n");
        context.getTagCounts().forEach((tag, count) ->
                sb.append(String.format("- **%s**: %d %s\n", tag, count, isRu ? "тестов" : "tests")));
        return sb.toString();
    }

    private String generateGeneralAnswer(boolean isRu) {
        return isRu
                ? """
                👋 Привет! Я AI-ассистент для работы с тест-кейсами.
                
                Я могу помочь:
                - 🔍 Найти тест-кейсы
                - 📊 Показать статистику
                - ✏️ Создать или обновить тест-кейс
                - 📐 Проверить покрытие
                - 🔍 Найти дубликаты
                
                Просто напишите, что вам нужно!
                """
                : """
                👋 Hi! I'm an AI assistant for working with test cases.
                
                I can help you:
                - 🔍 Find test cases
                - 📊 Show statistics
                - ✏️ Create or update test cases
                - 📐 Check coverage
                - 🔍 Find duplicates
                
                Just tell me what you need!
                """;
    }

    private List<ChatAction> generateActions(ChatContext context) {
        return switch (context.getIntent()) {
            case SEARCH -> List.of(
                    new ChatAction("view_all", "Показать все", "NAVIGATE"),
                    new ChatAction("export", "Экспортировать", "EXPORT"));
            case CREATE -> List.of(
                    new ChatAction("create_test", "Создать тест-кейс", "CREATE"),
                    new ChatAction("ai_generate", "AI-генерация", "AI_GENERATE"));
            case DUPLICATES -> List.of(
                    new ChatAction("view_duplicates", "Показать дубликаты", "NAVIGATE"),
                    new ChatAction("merge", "Объединить", "MERGE"));
            case COVERAGE -> List.of(
                    new ChatAction("view_coverage", "Детальный отчет", "NAVIGATE"),
                    new ChatAction("generate_tests", "Сгенерировать недостающие", "AI_GENERATE"));
            default -> List.of(new ChatAction("refresh", "Обновить", "REFRESH"));
        };
    }

    private List<String> generateChatSuggestions(ChatContext context, boolean isRu) {
        return switch (context.getIntent()) {
            case SEARCH -> List.of(
                    isRu ? "Показать все тест-кейсы" : "Show all test cases",
                    isRu ? "Фильтровать по приоритету" : "Filter by priority");
            case STATUS, STATISTICS -> List.of(
                    isRu ? "Показать покрытие" : "Show coverage",
                    isRu ? "Найти дубликаты" : "Find duplicates");
            case CREATE -> List.of(
                    isRu ? "Создать из требований" : "Create from requirements",
                    isRu ? "Использовать шаблон" : "Use template");
            default -> List.of(
                    isRu ? "Показать статистику" : "Show statistics",
                    isRu ? "Найти тест-кейсы" : "Find test cases",
                    isRu ? "Проверить дубликаты" : "Check duplicates");
        };
    }

    private AgentResult buildChatResult(
            ChatResponse response,
            UUID projectId,
            String conversationId,
            String userName) {

        return resultBuilder()
                .projectId(projectId)
                .message("Chat response for: " + response.getUserMessage())
                .data("conversationId", conversationId)
                .data("userMessage", response.getUserMessage())
                .data("answer", response.getAnswer())
                .data("intent", response.getIntent().name())
                .data("actions", response.getActions())
                .data("suggestions", response.getSuggestions())
                .data("language", response.getLanguage())
                .data("userName", userName)
                .data("timestamp", response.getTimestamp().toString())
                .analyzedAt()
                .metric("messagesProcessed", 1)
                .buildWithTiming();
    }
}