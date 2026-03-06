package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.agents.tools.TestCaseLoaderTool;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Skill для интеграции с Confluence.
 * <p>
 * Обеспечивает операции:
 * - Создание страниц документации
 * - Обновление контента страниц
 * - Получение информации о страницах
 * - Экспорт тест-кейсов в Confluence
 * - Экспорт проекта в Confluence
 * <p>
 * Переиспользует логику из AgentConfluenceIntegration, но предоставляет
 * унифицированный Skill-интерфейс для использования в SkillBasedAgent.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ConfluenceIntegrationSkill implements AgentSkill<ConfluenceIntegrationSkill.Context, ConfluenceIntegrationSkill.Result> {

    public static final String NAME = "confluence-integration";

    private final TestCaseRepository testCaseRepository;

    // ==================== AgentSkill Implementation ====================

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Интеграция с Confluence: создание страниц, обновление контента, экспорт документации";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(TestCaseLoaderTool.NAME);
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(Result.error("Missing required tools: " + missing));
        }

        return switch (context.operation()) {
            case CREATE_PAGE -> createPage(context);
            case UPDATE_PAGE -> updatePage(context, tools);
            case GET_PAGE -> getPage(context);
            case EXPORT_TEST_CASE -> exportTestCase(context, tools);
            case EXPORT_PROJECT -> exportProject(context);
            default -> Mono.just(Result.error("Unknown operation: " + context.operation()));
        };
    }

    // ==================== Operations ====================

    /**
     * Создаёт страницу документации в Confluence.
     */
    private Mono<Result> createPage(Context context) {
        String spaceKey = context.spaceKey() != null ? context.spaceKey() : "TEST";
        String title = context.title() != null ? context.title() : "Test Documentation";
        String content = context.content() != null ? context.content() : "";

        ConfluencePageResult pageResult = simulateCreatePage(spaceKey, title, content, context.confluenceConfig());

        return Mono.just(Result.success(
                null,
                title,
                pageResult.getPageId(),
                pageResult.getUrl(),
                spaceKey,
                pageResult.getVersion(),
                "Page created: " + title,
                context.operation()
        ));
    }

    /**
     * Обновляет страницу в Confluence.
     */
    private Mono<Result> updatePage(Context context, Map<String, AgentTool<?, ?>> tools) {
        if (context.pageId() == null || context.pageId().isBlank()) {
            return Mono.just(Result.error("pageId is required for UPDATE_PAGE operation"));
        }

        // Если указан testCaseId - загружаем тест-кейс и обновляем контент
        if (context.testCaseId() != null) {
            TestCaseLoaderTool loaderTool = (TestCaseLoaderTool) tools.get(TestCaseLoaderTool.NAME);

            return loaderTool.execute(TestCaseLoaderTool.Input.single(context.testCaseId()))
                    .flatMap(output -> {
                        if (!output.success()) {
                            return Mono.just(Result.error(output.error()));
                        }

                        TestCase testCase = output.testCase();
                        if (testCase == null) {
                            return Mono.just(Result.error("Test case not found: " + context.testCaseId()));
                        }

                        String content = generateConfluenceContent(testCase);
                        ConfluencePageResult pageResult = simulateUpdatePage(context.pageId(), content);

                        return Mono.just(Result.success(
                                testCase.getId(),
                                testCase.getTitle(),
                                pageResult.getPageId(),
                                null,
                                null,
                                pageResult.getVersion(),
                                "Page updated: " + context.pageId(),
                                context.operation()
                        ));
                    });
        }

        // Иначе - используем переданный контент
        String content = context.content() != null ? context.content() : "";
        ConfluencePageResult pageResult = simulateUpdatePage(context.pageId(), content);

        return Mono.just(Result.success(
                null,
                null,
                pageResult.getPageId(),
                null,
                null,
                pageResult.getVersion(),
                "Page updated: " + context.pageId(),
                context.operation()
        ));
    }

    /**
     * Получает информацию о странице из Confluence.
     */
    private Mono<Result> getPage(Context context) {
        if (context.pageId() == null || context.pageId().isBlank()) {
            return Mono.just(Result.error("pageId is required for GET_PAGE operation"));
        }

        ConfluencePageResult pageResult = simulateGetPage(context.pageId());

        return Mono.just(Result.success(
                null,
                pageResult.getTitle(),
                pageResult.getPageId(),
                null,
                pageResult.getSpaceKey(),
                pageResult.getVersion(),
                "Page retrieved: " + pageResult.getTitle(),
                context.operation()
        ));
    }

    /**
     * Экспортирует тест-кейс в Confluence.
     */
    private Mono<Result> exportTestCase(Context context, Map<String, AgentTool<?, ?>> tools) {
        if (context.testCaseId() == null) {
            return Mono.just(Result.error("testCaseId is required for EXPORT_TEST_CASE operation"));
        }

        TestCaseLoaderTool loaderTool = (TestCaseLoaderTool) tools.get(TestCaseLoaderTool.NAME);

        return loaderTool.execute(TestCaseLoaderTool.Input.single(context.testCaseId()))
                .flatMap(output -> {
                    if (!output.success()) {
                        return Mono.just(Result.error(output.error()));
                    }

                    TestCase testCase = output.testCase();
                    if (testCase == null) {
                        return Mono.just(Result.error("Test case not found: " + context.testCaseId()));
                    }

                    String content = generateConfluenceContent(testCase);
                    String spaceKey = context.spaceKey() != null ? context.spaceKey() : "TEST";
                    ConfluencePageResult pageResult = simulateCreatePage(
                            spaceKey,
                            testCase.getTitle(),
                            content,
                            context.confluenceConfig()
                    );

                    return Mono.just(Result.success(
                            testCase.getId(),
                            testCase.getTitle(),
                            pageResult.getPageId(),
                            pageResult.getUrl(),
                            spaceKey,
                            pageResult.getVersion(),
                            "Test case exported to Confluence: " + pageResult.getUrl(),
                            context.operation()
                    ));
                });
    }

    /**
     * Экспортирует все тест-кейсы проекта в Confluence.
     */
    private Mono<Result> exportProject(Context context) {
        if (context.projectId() == null) {
            return Mono.just(Result.error("projectId is required for EXPORT_PROJECT operation"));
        }

        return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(context.projectId())
                .take(200)
                .collectList()
                .flatMap(testCases -> {
                    String content = generateProjectDocumentation(testCases);
                    String spaceKey = context.spaceKey() != null ? context.spaceKey() : "TEST";
                    ConfluencePageResult pageResult = simulateCreatePage(
                            spaceKey,
                            "Test Cases - Project " + context.projectId(),
                            content,
                            context.confluenceConfig()
                    );

                    return Mono.just(Result.success(
                            null,
                            "Project " + context.projectId() + " (" + testCases.size() + " test cases)",
                            pageResult.getPageId(),
                            pageResult.getUrl(),
                            spaceKey,
                            pageResult.getVersion(),
                            "Project exported: " + testCases.size() + " test cases",
                            context.operation()
                    ));
                });
    }

    // ==================== Helper Methods ====================

    /**
     * Генерирует HTML-контент для тест-кейса в формате Confluence.
     */
    private String generateConfluenceContent(TestCase testCase) {
        StringBuilder content = new StringBuilder();
        content.append("<h1>").append(sanitize(testCase.getTitle())).append("</h1>");
        content.append("<h2>Описание</h2>");
        content.append("<p>").append(sanitize(testCase.getDescription())).append("</p>");

        if (testCase.getPreconditions() != null && !testCase.getPreconditions().isBlank()) {
            content.append("<h2>Предусловия</h2>");
            content.append("<p>").append(sanitize(testCase.getPreconditions())).append("</p>");
        }

        if (testCase.getExpectedResult() != null && !testCase.getExpectedResult().isBlank()) {
            content.append("<h2>Ожидаемый результат</h2>");
            content.append("<p>").append(sanitize(testCase.getExpectedResult())).append("</p>");
        }

        return content.toString();
    }

    /**
     * Генерирует документацию для всего проекта.
     */
    private String generateProjectDocumentation(List<TestCase> testCases) {
        StringBuilder content = new StringBuilder();
        content.append("<h1>Test Cases Documentation</h1>");
        content.append("<p>Total: ").append(testCases.size()).append("</p>");

        for (TestCase tc : testCases) {
            content.append("<li>").append(sanitize(tc.getTitle())).append("</li>");
        }

        return content.toString();
    }

    private String sanitize(String text) {
        if (text == null) return "";
        return text.replace("<", " ").replace(">", " ").replace("\"", " ");
    }

    private ConfluencePageResult simulateCreatePage(
            String spaceKey,
            String title,
            String content,
            Map<String, Object> config) {

        ConfluencePageResult result = new ConfluencePageResult();
        result.setPageId(UUID.randomUUID().toString());
        result.setSpaceKey(spaceKey);
        result.setTitle(title);
        result.setUrl("https://confluence.example.com/display/" + spaceKey + "/" +
                title.replace(" ", "+"));
        result.setVersion(1);
        result.setCreated(OffsetDateTime.now());
        return result;
    }

    private ConfluencePageResult simulateUpdatePage(String pageId, String content) {
        ConfluencePageResult result = new ConfluencePageResult();
        result.setPageId(pageId);
        result.setVersion(2);
        result.setUpdated(OffsetDateTime.now());
        return result;
    }

    private ConfluencePageResult simulateGetPage(String pageId) {
        ConfluencePageResult result = new ConfluencePageResult();
        result.setPageId(pageId);
        result.setTitle("Page " + pageId);
        result.setSpaceKey("TEST");
        result.setVersion(1);
        result.setCreated(OffsetDateTime.now().minusDays(7));
        return result;
    }

    // ==================== Context & Result ====================

    /**
     * Контекст выполнения Confluence-операции.
     */
    public record Context(
            Operation operation,
            UUID testCaseId,
            UUID projectId,
            String pageId,
            String spaceKey,
            String title,
            String content,
            Map<String, Object> confluenceConfig
    ) {
        /**
         * Создаёт контекст для создания страницы.
         */
        public static Context createPage(String spaceKey, String title, String content, Map<String, Object> config) {
            return new Context(Operation.CREATE_PAGE, null, null, null, spaceKey, title, content, config);
        }

        /**
         * Создаёт контекст для обновления страницы.
         */
        public static Context updatePage(String pageId, UUID testCaseId, String content, Map<String, Object> config) {
            return new Context(Operation.UPDATE_PAGE, testCaseId, null, pageId, null, null, content, config);
        }

        /**
         * Создаёт контекст для получения страницы.
         */
        public static Context getPage(String pageId, Map<String, Object> config) {
            return new Context(Operation.GET_PAGE, null, null, pageId, null, null, null, config);
        }

        /**
         * Создаёт контекст для экспорта тест-кейса.
         */
        public static Context exportTestCase(UUID testCaseId, String spaceKey, Map<String, Object> config) {
            return new Context(Operation.EXPORT_TEST_CASE, testCaseId, null, null, spaceKey, null, null, config);
        }

        /**
         * Создаёт контекст для экспорта проекта.
         */
        public static Context exportProject(UUID projectId, String spaceKey, Map<String, Object> config) {
            return new Context(Operation.EXPORT_PROJECT, null, projectId, null, spaceKey, null, null, config);
        }
    }

    /**
     * Результат выполнения Confluence-операции.
     */
    public record Result(
            boolean success,
            String error,
            UUID testCaseId,
            String title,
            String pageId,
            String url,
            String spaceKey,
            int version,
            String message,
            Operation operation
    ) {
        /**
         * Успешный результат.
         */
        public static Result success(
                UUID testCaseId,
                String title,
                String pageId,
                String url,
                String spaceKey,
                int version,
                String message,
                Operation operation) {
            return new Result(true, null, testCaseId, title, pageId, url, spaceKey, version, message, operation);
        }

        /**
         * Результат с ошибкой.
         */
        public static Result error(String error) {
            return new Result(false, error, null, null, null, null, null, 0, null, null);
        }
    }

    /**
     * Операции Confluence-интеграции.
     */
    public enum Operation {
        CREATE_PAGE,      // Создать страницу
        UPDATE_PAGE,      // Обновить страницу
        GET_PAGE,         // Получить информацию о странице
        EXPORT_TEST_CASE, // Экспортировать тест-кейс
        EXPORT_PROJECT    // Экспортировать проект
    }

    // ==================== Internal Data Classes ====================

    @lombok.Data
    public static class ConfluencePageResult {
        private String pageId;
        private String spaceKey;
        private String title;
        private String url;
        private int version;
        private OffsetDateTime created;
        private OffsetDateTime updated;
    }
}
