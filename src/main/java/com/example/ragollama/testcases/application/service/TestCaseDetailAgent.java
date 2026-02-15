package com.example.ragollama.testcases.application.service;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.testcases.api.dto.TestCaseStep;
import com.example.ragollama.testcases.domain.entity.TestCase;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class TestCaseDetailAgent implements ToolAgent {

    public static final String DRAFT_ITEMS_KEY = "draftItems";
    public static final String SOURCE_CONTENT_KEY = "sourceContent";
    public static final String PROJECT_ID_KEY = "projectId";
    public static final String SOURCE_ID_KEY = "sourceId";
    public static final String DRAFT_ID_KEY = "draftId";

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "test-case-detail-generator";
    }

    @Override
    public String getDescription() {
        return "Превращает черновик чек-листа в детальные тест-кейсы. Этап 2 workflow.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(DRAFT_ITEMS_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> draftItems = (List<Map<String, Object>>) context.payload().get(DRAFT_ITEMS_KEY);
        String sourceContent = (String) context.payload().get(SOURCE_CONTENT_KEY);
        String projectId = (String) context.payload().get(PROJECT_ID_KEY);
        String sourceId = (String) context.payload().get(SOURCE_ID_KEY);
        String draftId = (String) context.payload().get(DRAFT_ID_KEY);

        log.info("TestCaseDetailAgent: детализация {} пунктов черновика {}", draftItems.size(), draftId);

        return generateTestCasesForItems(draftItems, sourceContent, projectId, sourceId, draftId)
                .map(testCases -> {
                    String summary = String.format("Создано %d тест-кейсов", testCases.size());
                    log.info("{} из черновика {}", summary, draftId);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "testCases", testCases,
                                    "count", testCases.size()
                            )
                    );
                })
                .onErrorResume(e -> {
                    log.error("Ошибка детализации тест-кейсов: {}", e.getMessage(), e);
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка детализации: " + e.getMessage(),
                            Map.of()
                    ));
                });
    }

    private Mono<List<TestCase>> generateTestCasesForItems(
            List<Map<String, Object>> items, String sourceContent,
            String projectId, String sourceId, String draftId) {

        return Mono.fromCallable(() -> {
            List<TestCase> testCases = new java.util.ArrayList<>();

            for (Map<String, Object> item : items) {
                String itemTitle = (String) item.get("title");
                String itemDesc = (String) item.get("description");
                String priority = (String) item.getOrDefault("priority", "MEDIUM");

                try {
                    TestCase testCase = generateSingleTestCase(
                            itemTitle, itemDesc, sourceContent,
                            projectId, sourceId, draftId, priority
                    );
                    testCases.add(testCase);
                } catch (Exception e) {
                    log.error("Ошибка генерации тест-кейса для '{}': {}", itemTitle, e.getMessage());
                }
            }

            return testCases;
        }).flatMap(Mono::just);
    }

    private TestCase generateSingleTestCase(String itemTitle, String itemDesc, String sourceContent,
                                            String projectId, String sourceId, String draftId, String priority) throws Exception {
        String promptText = promptService.render("testCaseDetailPrompt", Map.of(
                "checklist_item", itemTitle + ": " + itemDesc,
                "feature_description", sourceContent,
                "context", "Создано из чек-листа"
        ));

        var result = llmClient.callChat(new Prompt(promptText), ModelCapability.BALANCED, true).block();
        if (result == null) {
            throw new RuntimeException("LLM вернул пустой ответ");
        }

        String jsonResponse = result.getT1();
        Map<String, Object> tcData = parseAndValidateTestCaseResponse(jsonResponse);

        TestCase.TestType type = parseTestType((String) tcData.get("type"));
        TestCase.Priority testPriority = parsePriority(priority);

        // Парсинг шагов с поддержкой новой структуры (объекты с testData и expectedResult)
        List<TestCaseStep> steps = parseSteps(tcData.get("steps"));
        @SuppressWarnings("unchecked")
        List<String> preconditions = (List<String>) tcData.getOrDefault("preconditions", List.of());
        @SuppressWarnings("unchecked")
        Map<String, Object> testData = (Map<String, Object>) tcData.get("testData");

        String stepsJson;
        String testDataJson;
        String tagsJson = "[]";
        try {
            stepsJson = objectMapper.writeValueAsString(steps);
            testDataJson = objectMapper.writeValueAsString(testData);
        } catch (Exception e) {
            throw new RuntimeException("Ошибка сериализации JSON полей", e);
        }

        return TestCase.builder()
                .projectId(UUID.fromString(projectId))
                .sourceId(UUID.fromString(sourceId))
                .checklistDraftId(UUID.fromString(draftId))
                .title((String) tcData.get("title"))
                .description(itemDesc)
                .type(type)
                .priority(testPriority)
                .status(TestCase.TestCaseStatus.DRAFT)
                .preconditions(String.join("\n", preconditions))
                .stepsJson(Json.of(stepsJson))
                .expectedResult((String) tcData.get("expectedResult"))
                .testDataJson(Json.of(testDataJson))
                .tagsJson(Json.of(tagsJson))
                .automated(false)
                .createdBy("test-case-detail-agent")
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build();
    }

    private Map<String, Object> parseAndValidateTestCaseResponse(String jsonResponse) {
        if (jsonResponse == null || jsonResponse.trim().isEmpty()) {
            throw new IllegalArgumentException("Пустой ответ от LLM");
        }
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                throw new IllegalArgumentException("Не найден JSON блок в ответе LLM");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> result = objectMapper.readValue(cleanedJson, Map.class);
            return result;
        } catch (Exception e) {
            throw new RuntimeException("Не удалось распарсить тест-кейс: " + e.getMessage(), e);
        }
    }

    private TestCase.TestType parseTestType(String typeStr) {
        try {
            return TestCase.TestType.valueOf(typeStr.toUpperCase());
        } catch (Exception e) {
            return TestCase.TestType.POSITIVE;
        }
    }

    private TestCase.Priority parsePriority(String priorityStr) {
        try {
            return TestCase.Priority.valueOf(priorityStr.toUpperCase());
        } catch (Exception e) {
            return TestCase.Priority.MEDIUM;
        }
    }

    /**
     * Парсит шаги из ответа LLM, поддерживая как новый формат (объекты),
     * так и старый формат (строки) для обратной совместимости.
     */
    @SuppressWarnings("unchecked")
    private List<TestCaseStep> parseSteps(Object stepsData) {
        if (stepsData == null) {
            return List.of();
        }

        List<TestCaseStep> steps = new ArrayList<>();

        if (stepsData instanceof List<?>) {
            List<Object> stepsList = (List<Object>) stepsData;

            for (Object stepObj : stepsList) {
                if (stepObj instanceof Map<?, ?>) {
                    // Новый формат: объект с полями step, testData, expectedResult
                    Map<String, Object> stepMap = (Map<String, Object>) stepObj;
                    String step = (String) stepMap.get("step");
                    String testData = (String) stepMap.get("testData");
                    String expectedResult = (String) stepMap.get("expectedResult");
                    steps.add(new TestCaseStep(step, testData, expectedResult));
                } else if (stepObj instanceof String) {
                    // Старый формат: просто строка
                    steps.add(new TestCaseStep((String) stepObj));
                }
            }
        }

        return steps;
    }
}
