package com.example.ragollama.tms.application.service;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.model.Priority;
import com.example.ragollama.tms.domain.model.TestCaseStatus;
import com.example.ragollama.tms.domain.model.TestType;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import io.r2dbc.postgresql.codec.Json;
import com.fasterxml.jackson.databind.ObjectMapper;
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
public class TestCaseDraftAgent implements ToolAgent {

    public static final String SOURCE_CONTENT_KEY = "sourceContent";
    public static final String SOURCE_ID_KEY = "sourceId";
    public static final String PROJECT_ID_KEY = "projectId";

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final TestCaseRepository testCaseRepository;

    @Override
    public String getName() {
        return "test-case-draft-generator";
    }

    @Override
    public String getDescription() {
        return "Генерирует тест-кейсы (черновики) на основе требований. Создаёт тест-кейсы со статусом DRAFT.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(SOURCE_CONTENT_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String sourceContent = (String) context.payload().get(SOURCE_CONTENT_KEY);
        String sourceId = (String) context.payload().get(SOURCE_ID_KEY);
        String projectId = (String) context.payload().get(PROJECT_ID_KEY);

        log.info("TestCaseDraftAgent: генерация тест-кейсов для source={}, project={}", sourceId, projectId);

        return promptService.renderAsync("testCaseDraftPrompt",
                        Map.of("requirements", sourceContent))
                .flatMap(prompt -> llmClient.callChat(new Prompt(prompt), ModelCapability.BALANCED, true))
                .map(tuple -> parseDraftResponse(tuple.getT1()))
                .flatMap(draftItems -> createTestCases(draftItems, UUID.fromString(sourceId), UUID.fromString(projectId)))
                .onErrorResume(e -> {
                    log.error("Ошибка генерации тест-кейсов: {}", e.getMessage(), e);
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка генерации: " + e.getMessage(),
                            Map.of()
                    ));
                });
    }

    private Mono<AgentResult> createTestCases(List<DraftItem> draftItems, UUID sourceId, UUID projectId) {
        List<TestCase> testCases = new ArrayList<>();
        OffsetDateTime now = OffsetDateTime.now();

        for (DraftItem item : draftItems) {
            TestCase testCase = TestCase.builder()
                    .projectId(projectId)
                    .sourceId(sourceId)
                    .title(item.title())
                    .description(item.description())
                    .type(parseTestType(item.type()))
                    .priority(parsePriority(item.priority()))
                    .status(TestCaseStatus.DRAFT)
                    .stepsJson(Json.of("[]")) // Пустой массив шагов
                    .expectedResult("") // Пустой ожидаемый результат для черновика
                    .createdBy(getName())
                    .createdAt(now)
                    .updatedAt(now)
                    .build();
            testCases.add(testCase);
        }

        return testCaseRepository.saveAll(testCases)
                .collectList()
                .map(savedTestCases -> {
                    List<String> testCaseIds = savedTestCases.stream()
                            .map(tc -> tc.getId().toString())
                            .toList();

                    String summary = String.format("Создано %d тест-кейсов (черновиков)", savedTestCases.size());
                    log.info("{} для source={}", summary, sourceId);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "testCaseIds", testCaseIds,
                                    "sourceId", sourceId.toString(),
                                    "projectId", projectId.toString(),
                                    "itemCount", savedTestCases.size()
                            )
                    );
                });
    }

    private Priority parsePriority(String priority) {
        if (priority == null) {
            return Priority.MEDIUM;
        }
        try {
            return Priority.valueOf(priority.toUpperCase());
        } catch (IllegalArgumentException e) {
            return Priority.MEDIUM;
        }
    }

    private TestType parseTestType(String type) {
        if (type == null) {
            return TestType.POSITIVE; // Значение по умолчанию
        }
        try {
            return TestType.valueOf(type.toUpperCase());
        } catch (IllegalArgumentException e) {
            return TestType.POSITIVE;
        }
    }

    private List<DraftItem> parseDraftResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM");
                return List.of();
            }

            Map<String, Object> result = objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
            Object items = result.get("draftItems");

            return objectMapper.convertValue(items, new TypeReference<List<DraftItem>>() {
            });
        } catch (Exception e) {
            log.error("Ошибка парсинга ответа LLM: {}", e.getMessage(), e);
            throw new RuntimeException("Не удалось распарсить ответ", e);
        }
    }

    /**
     * Внутренний класс для парсинга ответа LLM.
     * Соответствует структуре пунктов чек-листа.
     */
    public record DraftItem(
            String id,
            String title,
            String description,
            String priority,
            String type
    ) {}
}
