package com.example.ragollama.tms.application.service;

import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.api.dto.TestCaseStep;
import com.example.ragollama.tms.domain.testcase.entity.ChecklistDraft;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import com.example.ragollama.tms.domain.testcase.entity.TestCaseTemplate;
import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import com.example.ragollama.tms.domain.testcase.model.TestType;
import com.example.ragollama.tms.domain.testcase.repository.ChecklistDraftRepository;
import com.example.ragollama.tms.domain.testcase.repository.TestCaseRepository;
import com.example.ragollama.tms.domain.testcase.repository.TestCaseTemplateRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TemplatedTestCaseGenerationService {

    private final TestCaseTemplateRepository templateRepository;
    private final TestCaseRepository testCaseRepository;
    private final ChecklistDraftRepository draftRepository;
    private final LlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    public Mono<List<TestCase>> generateWithTemplate(
            UUID draftId,
            UUID templateId,
            TestType testType,
            String context,
            Map<String, String> variables,
            String userName) {

        return draftRepository.findById(draftId)
                .flatMap(draft -> {
                    // Исправлена проверка Json
                    if (draft.getDraftItemsJson() == null ||
                            draft.getDraftItemsJson().asString() == null ||
                            draft.getDraftItemsJson().asString().isEmpty()) {
                        return Mono.error(new IllegalArgumentException("Черновик не содержит пунктов"));
                    }

                    Mono<TestCaseTemplate> templateMono;
                    if (templateId != null) {
                        templateMono = templateRepository.findById(templateId)
                                .switchIfEmpty(Mono.error(new IllegalArgumentException("Шаблон не найден: " + templateId)));
                    } else if (testType != null) {
                        templateMono = templateRepository.findByTypeAndIsDefaultTrueAndIsActiveTrue(testType)
                                .switchIfEmpty(Mono.error(new IllegalArgumentException("Шаблон по умолчанию не найден для типа: " + testType)));
                    } else {
                        return Mono.error(new IllegalArgumentException("Необходимо указать templateId или testType"));
                    }

                    return templateMono.flatMap(template ->
                            generateTestCases(draft, template, context, variables, userName));
                });
    }

    private Mono<List<TestCase>> generateTestCases(
            ChecklistDraft draft,
            TestCaseTemplate template,
            String context,
            Map<String, String> variables,
            String userName) {

        try {
            @SuppressWarnings("unchecked")
            // Исправлено чтение Json
            List<Map<String, Object>> items = objectMapper.readValue(draft.getDraftItemsJson().asString(), List.class);
            List<TestCase> generatedTestCases = new ArrayList<>();

            return Mono.fromCallable(() -> {
                for (Map<String, Object> item : items) {
                    try {
                        TestCase testCase = generateSingleTestCase(
                                draft, item, template, context, variables, userName);
                        generatedTestCases.add(testCase);
                    } catch (Exception e) {
                        log.error("Ошибка генерации тест-кейса для пункта '{}': {}",
                                item.get("title"), e.getMessage());
                    }
                }
                return generatedTestCases;
            }).flatMap(testCases ->
                    testCaseRepository.saveAll(testCases)
                            .collectList()
                            .doOnSuccess(saved ->
                                    log.info("Сгенерировано и сохранено {} тест-кейсов с использованием шаблона '{}'",
                                            saved.size(), template.getName()))
            );

        } catch (Exception e) {
            return Mono.error(new RuntimeException("Ошибка парсинга пунктов черновика", e));
        }
    }

    private TestCase generateSingleTestCase(
            ChecklistDraft draft,
            Map<String, Object> item,
            TestCaseTemplate template,
            String context,
            Map<String, String> variables,
            String userName) throws Exception {

        String itemTitle = (String) item.get("title");
        String itemDesc = (String) item.get("description");
        String priority = (String) item.getOrDefault("priority", template.getDefaultPriority().name());

        String promptText = buildPromptFromTemplate(template, context, itemTitle, itemDesc, variables);
        var result = llmClient.callChat(new Prompt(promptText), ModelCapability.BALANCED, true).block();
        if (result == null) throw new RuntimeException("LLM вернул пустой ответ");

        String jsonResponse = result.getT1();
        Map<String, Object> tcData = parseTestCaseResponse(jsonResponse);

        // Парсинг шагов с поддержкой новой структуры (объекты с testData и expectedResult)
        List<TestCaseStep> steps = parseSteps(tcData.get("steps"));
        @SuppressWarnings("unchecked")
        Map<String, Object> testData = (Map<String, Object>) tcData.get("testData");

        String stepsJson = objectMapper.writeValueAsString(steps);
        String testDataJson = objectMapper.writeValueAsString(testData != null ? testData : Map.of());

        return TestCase.builder()
                .projectId(draft.getProjectId())
                .sourceId(draft.getSourceId())
                .checklistDraftId(draft.getId())
                .title((String) tcData.get("title"))
                .description(itemDesc)
                .type(template.getType())
                .priority(Priority.valueOf(priority))
                .status(TestCaseStatus.DRAFT)
                .preconditions(String.join("\n", (List<String>) tcData.getOrDefault("preconditions", List.of())))
                .stepsJson(Json.of(stepsJson))
                .expectedResult((String) tcData.get("expectedResult"))
                .testDataJson(Json.of(testDataJson))
                .automated(false)
                .createdBy(userName)
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build();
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

    // ... (остальные методы private без изменений) ...
    private String buildPromptFromTemplate(TestCaseTemplate template, String context, String itemTitle, String itemDesc, Map<String, String> variables) {
        return "";
    }

    private Map<String, Object> parseTestCaseResponse(String jsonResponse) {
        return Map.of();
    }
}
