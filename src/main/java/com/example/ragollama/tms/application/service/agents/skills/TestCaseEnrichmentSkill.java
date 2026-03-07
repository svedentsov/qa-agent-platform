package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.api.dto.TestCaseStep;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.domain.entity.DocumentRegistry;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.entity.TraceabilityLink;
import com.example.ragollama.tms.domain.repository.DocumentRegistryRepository;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.example.ragollama.tms.domain.repository.TraceabilityLinkRepository;
import com.example.ragollama.web.FileMetadata;
import com.example.ragollama.web.FileMetadataRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Skill для обогащения существующих тест-кейсов.
 * <p>
 * Анализирует title, description и другие поля тест-кейса,
 * использует контекст из прикреплённых файлов (через TraceabilityLink),
 * и генерирует детальные шаги, предусловия и ожидаемые результаты.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TestCaseEnrichmentSkill implements AgentSkill<TestCaseEnrichmentSkill.Context, TestCaseEnrichmentSkill.Result> {

    public static final String NAME = "test-case-enrichment";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final TestCaseRepository testCaseRepository;
    private final TraceabilityLinkRepository traceabilityLinkRepository;
    private final DocumentRegistryRepository documentRegistryRepository;
    private final FileMetadataRepository fileMetadataRepository;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Обогащает существующий тест-кейс детальными шагами на основе контекста из прикреплённых файлов";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(); // Не требует дополнительных Tools
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        return enrichTestCases(context)
                .map(this::buildResult)
                .onErrorResume(e -> {
                    log.error("TestCaseEnrichmentSkill failed: {}", e.getMessage(), e);
                    return Mono.just(Result.error("Enrichment failed: " + e.getMessage()));
                });
    }

    /**
     * Обогащает тест-кейсы детальными шагами.
     */
    private Mono<List<TestCase>> enrichTestCases(Context context) {
        List<UUID> testCaseIds = context.testCaseIds();

        log.info("TestCaseEnrichmentSkill: обогащение {} тест-кейсов", testCaseIds.size());

        return Flux.fromIterable(testCaseIds)
                .index()
                .concatMap(tuple -> {
                    long index = tuple.getT1();
                    UUID testCaseId = tuple.getT2();

                    log.info("[{}/{}] Обработка тест-кейса: {}", index + 1, testCaseIds.size(), testCaseId);

                    return enrichSingleTestCase(testCaseId, index + 1, testCaseIds.size())
                            .timeout(java.time.Duration.ofMinutes(2))
                            .doOnError(e -> log.error("[{}/{}] Ошибка при обработке {}: {}",
                                    index + 1, testCaseIds.size(), testCaseId, e.getMessage()))
                            .onErrorResume(e -> {
                                log.warn("[{}/{}] Пропускаем тест-кейс {} из-за ошибки",
                                        index + 1, testCaseIds.size(), testCaseId);
                                return Mono.empty();
                            });
                })
                .collectList()
                .doOnNext(saved -> log.info("Успешно обогащено {} тест-кейсов из {}",
                        saved.size(), testCaseIds.size()));
    }

    /**
     * Обогащает один тест-кейс.
     */
    private Mono<TestCase> enrichSingleTestCase(UUID testCaseId, long index, long total) {
        return testCaseRepository.findById(testCaseId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Test case not found: " + testCaseId)))
                .flatMap(testCase -> {
                    // Запоминаем исходное время обновления для отслеживания изменений
                    OffsetDateTime originalUpdatedAt = testCase.getUpdatedAt();
                    
                    // Загружаем связанные файлы
                    return loadLinkedFilesContent(testCaseId)
                            .collectList()
                            .flatMap(documents -> {
                                // Строим промпт и вызываем LLM
                                String prompt = buildEnrichmentPrompt(testCase, documents);
                                return llmClient.callForJson(prompt, ModelCapability.BALANCED)
                                        .flatMap(response -> updateTestCase(testCase, response))
                                        .flatMap(updated -> {
                                            // Проверяем, были ли изменения (updatedAt изменился)
                                            boolean wasUpdated = updated.getUpdatedAt() != null 
                                                    && !updated.getUpdatedAt().equals(originalUpdatedAt);
                                            
                                            if (wasUpdated) {
                                                return testCaseRepository.save(updated)
                                                        .doOnSuccess(saved -> log.info("[{}/{}] Сохранен тест-кейс '{}'",
                                                                index, total, saved.getTitle()));
                                            } else {
                                                log.info("[{}/{}] Тест-кейс '{}' не изменён (пустой ответ LLM)",
                                                        index, total, updated.getTitle());
                                                return Mono.just(updated);
                                            }
                                        });
                            });
                });
    }

    /**
     * Загружает содержимое файлов, связанных с тест-кейсом через TraceabilityLink.
     * <p>
     * Связи хранятся через DocumentRegistry, поэтому нужно:
     * 1. Получить ID из TraceabilityLink (это ID из document_registry)
     * 2. Найти DocumentRegistry по этому ID
     * 3. По externalId и sourceSystem загрузить оригинальный контент
     */
    private Flux<Document> loadLinkedFilesContent(UUID testCaseId) {
        return traceabilityLinkRepository
                .findOutgoingLinks(TraceabilityLink.EntityType.TEST_CASE, testCaseId)
                .filter(link -> link.getTargetEntityType() == TraceabilityLink.EntityType.DOCUMENT)
                .flatMap(link -> loadDocumentContent(link.getTargetEntityId()))
                .doOnNext(doc -> log.debug("Загружен документ: {}", doc.getMetadata().get("file_name")))
                .onErrorResume(e -> {
                    log.warn("Не удалось загрузить некоторые файлы для тест-кейса {}: {}",
                            testCaseId, e.getMessage());
                    return Flux.empty();
                });
    }

    /**
     * Загружает содержимое документа по ID из DocumentRegistry.
     */
    private Mono<Document> loadDocumentContent(UUID documentRegistryId) {
        return documentRegistryRepository.findById(documentRegistryId)
                .switchIfEmpty(Mono.fromRunnable(() ->
                        log.warn("Документ с ID {} не найден в document_registry", documentRegistryId)))
                .flatMap(this::resolveDocumentContent);
    }

    /**
     * Разрешает контент документа в зависимости от источника.
     */
    private Mono<Document> resolveDocumentContent(DocumentRegistry doc) {
        if (doc.getSourceSystem() == DocumentRegistry.SourceSystem.FILE) {
            // Для загруженных файлов - читаем содержимое через FileMetadata
            return loadFileContent(doc);
        } else if (doc.getSourceSystem() == DocumentRegistry.SourceSystem.KNOWLEDGE_BASE) {
            // Для страниц базы знаний - используем сохранённый контент
            return Mono.just(createDocumentFromRegistry(doc));
        } else {
            // Для других источников - используем сохранённый контент если есть
            if (doc.getContent() != null && !doc.getContent().isBlank()) {
                return Mono.just(createDocumentFromRegistry(doc));
            }
            log.debug("Документ {} не имеет контента", doc.getId());
            return Mono.empty();
        }
    }

    /**
     * Загружает содержимое файла через FileMetadata.
     */
    private Mono<Document> loadFileContent(DocumentRegistry doc) {
        try {
            UUID fileId = UUID.fromString(doc.getExternalId());
            return fileMetadataRepository.findById(fileId)
                    .switchIfEmpty(Mono.fromRunnable(() ->
                            log.warn("Файл с ID {} не найден в file_metadata", fileId)))
                    .flatMap(file -> readFileContent(file))
                    .map(content -> createDocument(doc, content));
        } catch (IllegalArgumentException e) {
            log.warn("Некорректный externalId для файла: {}", doc.getExternalId());
            return Mono.empty();
        }
    }

    /**
     * Читает содержимое файла с диска.
     */
    private Mono<String> readFileContent(FileMetadata file) {
        return Mono.fromCallable(() -> {
            try {
                return java.nio.file.Files.readString(java.nio.file.Path.of(file.getFilePath()));
            } catch (Exception e) {
                log.warn("Не удалось прочитать файл {}: {}", file.getFilePath(), e.getMessage());
                return null;
            }
        }).subscribeOn(reactor.core.scheduler.Schedulers.boundedElastic());
    }

    /**
     * Создаёт Document из DocumentRegistry с сохранённым контентом.
     */
    private Document createDocumentFromRegistry(DocumentRegistry doc) {
        return createDocument(doc, doc.getContent());
    }

    /**
     * Создаёт Document с метаданными.
     */
    private Document createDocument(DocumentRegistry doc, String content) {
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("source", doc.getTitle());
        metadata.put("file_name", doc.getTitle());
        metadata.put("document_id", doc.getId().toString());
        metadata.put("external_id", doc.getExternalId());
        metadata.put("source_system", doc.getSourceSystem().name());
        metadata.put("document_type", doc.getDocumentType().name());
        metadata.put("chunkId", "doc-" + doc.getId());
        metadata.put("doc_type", "linked_document");
        return new Document(content != null ? content : "", metadata);
    }

    /**
     * Строит промпт для обогащения тест-кейса.
     */
    private String buildEnrichmentPrompt(TestCase testCase, List<Document> documents) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Ты - эксперт по тестированию ПО. Твоя задача - обогатить существующий тест-кейс детальными шагами.\n\n");

        prompt.append("## Существующий тест-кейс:\n");
        prompt.append("**Заголовок:** ").append(testCase.getTitle()).append("\n");

        if (testCase.getDescription() != null && !testCase.getDescription().isBlank()) {
            prompt.append("**Описание:** ").append(testCase.getDescription()).append("\n");
        }

        if (testCase.getPreconditions() != null && !testCase.getPreconditions().isBlank()) {
            prompt.append("**Предусловия:** ").append(testCase.getPreconditions()).append("\n");
        }

        if (testCase.getExpectedResult() != null && !testCase.getExpectedResult().isBlank()) {
            prompt.append("**Ожидаемый результат:** ").append(testCase.getExpectedResult()).append("\n");
        }

        // Добавляем существующие шаги если есть
        if (testCase.getStepsJson() != null) {
            try {
                List<TestCaseStep> existingSteps = parseStepsFromJson(testCase.getStepsJson());
                if (!existingSteps.isEmpty()) {
                    prompt.append("**Существующие шаги:**\n");
                    for (int i = 0; i < existingSteps.size(); i++) {
                        TestCaseStep step = existingSteps.get(i);
                        prompt.append(String.format("%d. %s", i + 1, step.step()));
                        if (step.expectedResult() != null) {
                            prompt.append(" → ").append(step.expectedResult());
                        }
                        prompt.append("\n");
                    }
                }
            } catch (Exception e) {
                log.warn("Не удалось распарсить существующие шаги: {}", e.getMessage());
            }
        }

        prompt.append("\n");

        // Добавляем контекст из связанных файлов
        if (!documents.isEmpty()) {
            prompt.append("## Контекст из связанных документов:\n");
            for (Document doc : documents) {
                String fileName = (String) doc.getMetadata().get("file_name");
                prompt.append("### Документ: ").append(fileName != null ? fileName : "unknown").append("\n");
                prompt.append(doc.getText()).append("\n\n");
            }
        }

        prompt.append("## Задача:\n");
        prompt.append("Создай или обогати детальный тест-кейс в формате JSON.\n\n");

        prompt.append("ВАЖНО: Ответ должен быть ОДНИМ JSON ОБЪЕКТОМ (не массив!).\n\n");

        prompt.append("Требуемый формат ответа:\n");
        prompt.append("```json\n");
        prompt.append("{\n");
        prompt.append("  \"title\": \"Полное название тест-кейса\",\n");
        prompt.append("  \"description\": \"Детальное описание что и зачем проверяем\",\n");
        prompt.append("  \"preconditions\": [\"Предусловие 1\", \"Предусловие 2\"],\n");
        prompt.append("  \"steps\": [\n");
        prompt.append("    {\n");
        prompt.append("      \"step\": \"Описание действия\",\n");
        prompt.append("      \"testData\": \"Тестовые данные (опционально)\",\n");
        prompt.append("      \"expectedResult\": \"Ожидаемый результат шага\"\n");
        prompt.append("    }\n");
        prompt.append("  ],\n");
        prompt.append("  \"expectedResult\": \"Общий ожидаемый результат тест-кейса\"\n");
        prompt.append("}\n");
        prompt.append("```\n\n");

        prompt.append("Требования:\n");
        prompt.append("1. Шаги должны быть конкретными и воспроизводимыми\n");
        prompt.append("2. Используй контекст из связанных документов для создания реалистичных шагов\n");
        prompt.append("3. Каждый шаг должен иметь ожидаемый результат\n");
        prompt.append("4. Предусловия должны включать все необходимые настройки\n");
        prompt.append("5. Если существующие шаги уже хороши - можно их улучшить или дополнить\n\n");

        prompt.append("КРИТИЧЕСКИ ВАЖНО:\n");
        prompt.append("- Верни ТОЛЬКО один JSON объект (не массив!)\n");
        prompt.append("- Объект должен начинаться с { и заканчиваться }\n");
        prompt.append("- Не возвращай массив строк или массив объектов\n");
        prompt.append("- Не добавляй никакого текста до или после JSON\n");

        return prompt.toString();
    }

    /**
     * Обновляет тест-кейс на основе ответа LLM.
     * Сохраняет существующие значения полей, если они были заполнены.
     * 
     * @return Pair of (TestCase, wasUpdated) - тест-кейс и флаг, были ли изменения
     */
    @SuppressWarnings("unchecked")
    private Mono<TestCase> updateTestCase(TestCase testCase, String jsonResponse) {
        try {
            // Логируем сырой ответ для диагностики
            log.debug("Сырой ответ LLM (первые 500 символов): {}", 
                    jsonResponse != null && jsonResponse.length() > 500 
                            ? jsonResponse.substring(0, 500) + "..." 
                            : jsonResponse);
            
            // Проверяем на пустой или null ответ
            if (jsonResponse == null || jsonResponse.isBlank()) {
                log.warn("LLM вернул пустой ответ для тест-кейса {}. Пропускаем обновление.", testCase.getId());
                return Mono.just(testCase);
            }
            
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не найден JSON блок в ответе LLM для тест-кейса {}. Ответ: {}", 
                        testCase.getId(), 
                        jsonResponse.length() > 200 ? jsonResponse.substring(0, 200) + "..." : jsonResponse);
                // Возвращаем тест-кейс без изменений вместо ошибки
                return Mono.just(testCase);
            }

            // Парсим JSON - может быть объектом или массивом
            Map<String, Object> tcData;
            if (cleanedJson.trim().startsWith("[")) {
                // LLM вернул массив - используем JsonNode для гибкого парсинга
                com.fasterxml.jackson.databind.JsonNode rootNode = objectMapper.readTree(cleanedJson);
                if (!rootNode.isArray() || rootNode.isEmpty()) {
                    throw new IllegalArgumentException("LLM вернул пустой или некорректный массив");
                }
                
                com.fasterxml.jackson.databind.JsonNode firstElement = rootNode.get(0);
                if (firstElement.isObject()) {
                    // Массив объектов - берём первый элемент
                    tcData = objectMapper.convertValue(firstElement, new TypeReference<Map<String, Object>>() {});
                    log.debug("LLM вернул массив объектов, берём первый элемент");
                } else if (firstElement.isTextual() || firstElement.isValueNode()) {
                    // Массив строк - интерпретируем как список шагов
                    log.info("LLM вернул массив строк, интерпретируем как список шагов тест-кейса");
                    tcData = convertStringArrayToTestCase(rootNode, testCase);
                } else {
                    // Другой некорректный формат
                    log.warn("LLM вернул массив не-объектов: {}. Пробуем распарсить как объект.", 
                            firstElement.getNodeType());
                    throw new IllegalArgumentException(
                            "LLM вернул некорректный формат: массив неизвестного типа вместо объекта тест-кейса. " +
                            "Тип первого элемента: " + firstElement.getNodeType());
                }
            } else {
                tcData = objectMapper.readValue(cleanedJson, new TypeReference<>() {});
            }

            // Сохраняем существующие значения, если они были заполнены
            // Название (title) - сохраняем существующее если оно было
            String existingTitle = testCase.getTitle();
            String newTitle = (String) tcData.get("title");
            if (existingTitle != null && !existingTitle.isBlank()) {
                // Сохраняем существующее название
                log.debug("Сохраняем существующее название: {}", existingTitle);
            } else if (newTitle != null && !newTitle.isBlank()) {
                testCase.setTitle(newTitle);
            }

            // Описание (description) - сохраняем существующее если оно было
            String existingDescription = testCase.getDescription();
            String newDescription = (String) tcData.get("description");
            if (existingDescription != null && !existingDescription.isBlank()) {
                // Сохраняем существующее описание
                log.debug("Сохраняем существующее описание");
            } else if (newDescription != null && !newDescription.isBlank()) {
                testCase.setDescription(newDescription);
            }

            // Предусловия (preconditions) - сохраняем существующие если они были
            String existingPreconditions = testCase.getPreconditions();
            List<String> newPreconditions = parseStringList(tcData.get("preconditions"));
            if (existingPreconditions != null && !existingPreconditions.isBlank()) {
                // Сохраняем существующие предусловия
                log.debug("Сохраняем существующие предусловия");
            } else if (!newPreconditions.isEmpty()) {
                testCase.setPreconditions(String.join("\n", newPreconditions));
            }

            // Ожидаемый результат (expectedResult) - сохраняем существующий если он был
            String existingExpectedResult = testCase.getExpectedResult();
            String newExpectedResult = (String) tcData.get("expectedResult");
            if (existingExpectedResult != null && !existingExpectedResult.isBlank()) {
                // Сохраняем существующий ожидаемый результат
                log.debug("Сохраняем существующий ожидаемый результат");
            } else if (newExpectedResult != null && !newExpectedResult.isBlank()) {
                testCase.setExpectedResult(newExpectedResult);
            }

            // Шаги (steps) - всегда обновляем, это основная цель обогащения
            List<TestCaseStep> steps = parseSteps(tcData.get("steps"));
            if (!steps.isEmpty()) {
                String stepsJson;
                try {
                    stepsJson = objectMapper.writeValueAsString(steps);
                    testCase.setStepsJson(Json.of(stepsJson));
                } catch (JsonProcessingException e) {
                    log.warn("Ошибка сериализации шагов: {}", e.getMessage());
                }
            }

            testCase.setUpdatedAt(OffsetDateTime.now());

            return Mono.just(testCase);

        } catch (Exception e) {
            log.error("Ошибка обновления тест-кейса: {}", e.getMessage(), e);
            return Mono.error(new RuntimeException("Не удалось обновить тест-кейс: " + e.getMessage(), e));
        }
    }

    // ==================== Parsing Helpers ====================

    /**
     * Конвертирует массив строк (шагов) в структуру объекта тест-кейса.
     * Используется когда LLM возвращает только список шагов вместо полного объекта.
     */
    private Map<String, Object> convertStringArrayToTestCase(
            com.fasterxml.jackson.databind.JsonNode arrayNode, 
            TestCase existingTestCase) {
        
        Map<String, Object> tcData = new LinkedHashMap<>();
        
        // Сохраняем существующий title
        tcData.put("title", existingTestCase.getTitle());
        
        // Сохраняем существующее description
        tcData.put("description", existingTestCase.getDescription());
        
        // Сохраняем существующие preconditions
        tcData.put("preconditions", List.of());
        
        // Конвертируем массив строк в шаги
        List<Map<String, String>> steps = new ArrayList<>();
        for (int i = 0; i < arrayNode.size(); i++) {
            String stepText = arrayNode.get(i).asText();
            Map<String, String> step = new LinkedHashMap<>();
            step.put("step", stepText);
            step.put("expectedResult", ""); // LLM не предоставил ожидаемый результат
            steps.add(step);
        }
        tcData.put("steps", steps);
        
        // Сохраняем существующий expectedResult
        tcData.put("expectedResult", existingTestCase.getExpectedResult());
        
        log.info("Сконвертировано {} строк в шаги тест-кейса", steps.size());
        
        return tcData;
    }

    private List<TestCaseStep> parseStepsFromJson(Json stepsJson) {
        try {
            if (stepsJson == null) {
                return List.of();
            }
            return objectMapper.readValue(stepsJson.asString(), new TypeReference<List<TestCaseStep>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    @SuppressWarnings("unchecked")
    private List<String> parseStringList(Object data) {
        if (data == null) {
            return List.of();
        }
        if (data instanceof List<?> list) {
            return list.stream()
                    .filter(Objects::nonNull)
                    .map(Object::toString)
                    .collect(Collectors.toList());
        }
        return List.of();
    }

    @SuppressWarnings("unchecked")
    private List<TestCaseStep> parseSteps(Object stepsData) {
        if (stepsData == null) {
            return List.of();
        }

        List<TestCaseStep> steps = new ArrayList<>();

        if (stepsData instanceof List<?> stepsList) {
            for (Object stepObj : stepsList) {
                if (stepObj instanceof Map<?, ?> stepMap) {
                    String step = convertToString(stepMap.get("step"));
                    String testData = convertToString(stepMap.get("testData"));
                    String expectedResult = convertToString(stepMap.get("expectedResult"));
                    steps.add(new TestCaseStep(step, testData, expectedResult));
                } else if (stepObj instanceof String str) {
                    steps.add(new TestCaseStep(str));
                }
            }
        }

        return steps;
    }

    private String convertToString(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String str) {
            return str;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return value.toString();
        }
    }

    // ==================== Result Building ====================

    private Result buildResult(List<TestCase> testCases) {
        if (testCases == null) {
            testCases = List.of();
        }

        String summary = String.format("Обогащено %d тест-кейсов", testCases.size());

        List<UUID> testCaseIds = testCases.stream()
                .map(TestCase::getId)
                .toList();

        return new Result(
                true,
                null,
                testCaseIds,
                testCases.size(),
                summary
        );
    }

    // ==================== Context & Result ====================

    /**
     * Контекст для обогащения тест-кейсов.
     */
    public record Context(
            List<UUID> testCaseIds
    ) {
        /**
         * Создаёт контекст из списка ID тест-кейсов.
         */
        public static Context fromIds(List<UUID> testCaseIds) {
            return new Context(testCaseIds);
        }

        /**
         * Создаёт контекст из Map (для совместимости с AgentContext).
         */
        @SuppressWarnings("unchecked")
        public static Context fromMap(Map<String, Object> map) {
            List<String> idsStr = (List<String>) map.get("testCaseIds");
            if (idsStr == null || idsStr.isEmpty()) {
                throw new IllegalArgumentException("testCaseIds is required");
            }
            List<UUID> testCaseIds = idsStr.stream()
                    .map(UUID::fromString)
                    .toList();
            return new Context(testCaseIds);
        }
    }

    /**
     * Результат обогащения тест-кейсов.
     */
    public record Result(
            boolean success,
            String error,
            List<UUID> testCaseIds,
            int count,
            String summary
    ) {
        /**
         * Создаёт результат с ошибкой.
         */
        public static Result error(String error) {
            return new Result(false, error, List.of(), 0, "Ошибка: " + error);
        }

        /**
         * Проверяет наличие обогащённых тест-кейсов.
         */
        public boolean hasTestCases() {
            return testCaseIds != null && !testCaseIds.isEmpty();
        }
    }
}
