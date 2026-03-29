package com.svedentsov.rag.tms.agent.skills;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.rag.shared.llm.UnifiedLlmClient;
import com.svedentsov.rag.shared.util.JsonExtractorUtil;
import com.svedentsov.rag.tms.agent.tools.AgentTool;
import com.svedentsov.rag.tms.api.dto.TestCaseStep;
import com.svedentsov.rag.tms.domain.integration.entity.DocumentRegistry;
import com.svedentsov.rag.tms.domain.integration.repository.DocumentRegistryRepository;
import com.svedentsov.rag.tms.domain.testcase.entity.TestCase;
import com.svedentsov.rag.tms.domain.testcase.repository.TestCaseRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Skill для оценки уверенности связи между тест-кейсом и документом.
 * <p>
 * Использует LLM для анализа семантического соответствия и возвращает
 * оценку уверенности, тип связи и обоснование.
 */
@Slf4j
@Component
public class DocumentLinkConfidenceSkill extends AbstractSkill<DocumentLinkConfidenceSkill.Context> {

    public static final String NAME = "document-link-confidence-evaluation";
    private static final String TEMPLATE_NAME = "document-link-confidence-prompt";

    private final TestCaseRepository testCaseRepository;
    private final DocumentRegistryRepository documentRepository;
    private final KnowledgePageRepository knowledgePageRepository;

    public DocumentLinkConfidenceSkill(
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            TestCaseRepository testCaseRepository,
            DocumentRegistryRepository documentRepository,
            KnowledgePageRepository knowledgePageRepository) {
        super(llmClient, objectMapper, jsonExtractorUtil);
        this.testCaseRepository = testCaseRepository;
        this.documentRepository = documentRepository;
        this.knowledgePageRepository = knowledgePageRepository;
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Оценивает уверенность связи между тест-кейсом и документом";
    }

    @Override
    public Mono<AgentSkillResult> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        log.info("Оценка связи: тест-кейс={}, документ={}",
                context.testCaseId(), context.documentId());

        return Mono.zip(
                        testCaseRepository.findById(context.testCaseId()),
                        getDocumentContent(context.documentId())
                )
                .flatMap(tuple -> {
                    TestCase testCase = tuple.getT1();
                    DocumentContent documentContent = tuple.getT2();
                    return performEvaluation(testCase, documentContent);
                })
                .switchIfEmpty(Mono.just(AgentSkillResult.failure(NAME,
                        "Тест-кейс или документ не найдены")));
    }

    private Mono<DocumentContent> getDocumentContent(UUID documentId) {
        return documentRepository.findById(documentId)
                .flatMap(doc -> {
                    if (doc.getSourceSystem() == DocumentRegistry.SourceSystem.KNOWLEDGE_BASE) {
                        try {
                            UUID knowledgePageId = UUID.fromString(doc.getExternalId());
                            return knowledgePageRepository.findById(knowledgePageId)
                                    .map(kp -> new DocumentContent(
                                            doc.getId(),
                                            doc.getTitle(),
                                            kp.getContent(),
                                            doc.getSourceSystem().name()
                                    ))
                                    .defaultIfEmpty(new DocumentContent(
                                            doc.getId(),
                                            doc.getTitle(),
                                            null,
                                            doc.getSourceSystem().name()
                                    ));
                        } catch (IllegalArgumentException e) {
                            return Mono.just(new DocumentContent(
                                    doc.getId(),
                                    doc.getTitle(),
                                    null,
                                    doc.getSourceSystem().name()
                            ));
                        }
                    }
                    return Mono.just(new DocumentContent(
                            doc.getId(),
                            doc.getTitle(),
                            null,
                            doc.getSourceSystem().name()
                    ));
                });
    }

    private Mono<AgentSkillResult> performEvaluation(TestCase testCase, DocumentContent document) {
        Map<String, Object> testCaseMap = toTestCaseMap(testCase);
        Map<String, Object> documentMap = toDocumentMap(document);

        Map<String, Object> templateParams = new HashMap<>();
        templateParams.put("testCase", testCaseMap);
        templateParams.put("document", documentMap);

        log.info("Оценка связи: Тест-кейс: id={}, title='{}'", testCase.getId(), testCase.getTitle());
        log.info("Оценка связи: Документ: id={}, title='{}', source={}",
                document.id(), document.title(), document.sourceSystem());
        log.debug("Оценка связи: Содержимое тест-кейса: {}", testCaseMap);
        log.debug("Оценка связи: Содержимое документа (первые 500 символов): {}",
                document.content() != null && document.content().length() > 500
                        ? document.content().substring(0, 500) + "..."
                        : document.content());

        long startTime = System.currentTimeMillis();

        return callLlmWithTemplateForJsonWithTokenUsageCircuitBreaker(TEMPLATE_NAME, templateParams)
                .flatMap(response -> {
                    long durationMs = System.currentTimeMillis() - startTime;
                    log.info("LLM call completed: inputTokens={}, outputTokens={}, durationMs={}", response.promptTokens(), response.completionTokens(), durationMs);
                    log.info("LLM response: {}", response.text());

                    return parseEvaluationResponse(response.text());
                })
                .onErrorResume(e -> {
                    log.error("Ошибка при оценке связи: {}", e.getMessage(), e);
                    return Mono.just(AgentSkillResult.failure(NAME, "Ошибка оценки: " + e.getMessage()));
                });
    }

    private Mono<AgentSkillResult> parseEvaluationResponse(String jsonResponse) {
        try {
            String cleanedJson = extractJson(jsonResponse);
            if (cleanedJson.isEmpty()) {
                return Mono.just(AgentSkillResult.failure(NAME,
                        "Не удалось извлечь JSON из ответа"));
            }

            Map<String, Object> result = objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });

            float confidence = ((Number) result.getOrDefault("confidence", 0.5f)).floatValue();
            String linkType = (String) result.getOrDefault("linkType", "RELATED");
            String reason = (String) result.getOrDefault("reason", "");
            String evidence = (String) result.getOrDefault("evidence", "");

            // Используем HashMap вместо Map.of(), так как он не принимает null
            Map<String, Object> data = new HashMap<>();
            data.put("confidence", confidence);
            data.put("linkType", linkType != null ? linkType : "RELATED");
            data.put("reason", reason != null ? reason : "");
            data.put("evidence", evidence != null ? evidence : "");

            log.info("Результат оценки: confidence={}%, linkType='{}', reason='{}', evidence='{}'",
                    Math.round(confidence * 100),
                    data.get("linkType"),
                    data.get("reason"),
                    data.get("evidence"));

            return Mono.just(AgentSkillResult.success(NAME, data));

        } catch (Exception e) {
            log.error("Ошибка парсинга ответа LLM: {}", e.getMessage(), e);
            return Mono.just(AgentSkillResult.failure(NAME, "Ошибка парсинга: " + e.getMessage()));
        }
    }

    private Map<String, Object> toTestCaseMap(TestCase tc) {
        List<String> steps = new ArrayList<>();
        if (tc.getStepsJson() != null && tc.getStepsJson().asString() != null) {
            try {
                List<TestCaseStep> stepObjects = objectMapper.readValue(
                        tc.getStepsJson().asString(),
                        objectMapper.getTypeFactory().constructCollectionType(List.class, TestCaseStep.class)
                );
                steps = stepObjects.stream()
                        .map(TestCaseStep::step)
                        .filter(Objects::nonNull)
                        .toList();
            } catch (Exception e) {
                log.debug("Не удалось распарсить шаги тест-кейса {}: {}", tc.getId(), e.getMessage());
            }
        }

        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", tc.getId().toString());
        map.put("title", tc.getTitle());
        map.put("description", tc.getDescription());
        map.put("preconditions", tc.getPreconditions());
        map.put("expectedResult", tc.getExpectedResult());
        map.put("steps", steps);
        return map;
    }

    private Map<String, Object> toDocumentMap(DocumentContent doc) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", doc.id().toString());
        map.put("title", doc.title());
        map.put("content", doc.content() != null ? truncateContent(doc.content(), 3000) : "");
        map.put("sourceSystem", doc.sourceSystem());
        return map;
    }

    private String truncateContent(String content, int maxLength) {
        if (content == null) return "";
        if (content.length() <= maxLength) return content;
        return content.substring(0, maxLength) + "...";
    }

    // ==================== Context ====================

    public record Context(
            UUID testCaseId,
            UUID documentId
    ) {
        @SuppressWarnings("unchecked")
        public static Context fromMap(Map<String, Object> map) {
            UUID testCaseId = map.containsKey("testCaseId")
                    ? UUID.fromString((String) map.get("testCaseId")) : null;
            UUID documentId = map.containsKey("documentId")
                    ? UUID.fromString((String) map.get("documentId")) : null;

            return new Context(testCaseId, documentId);
        }
    }

    // ==================== Helper record ====================

    private record DocumentContent(
            UUID id,
            String title,
            String content,
            String sourceSystem
    ) {
    }
}
