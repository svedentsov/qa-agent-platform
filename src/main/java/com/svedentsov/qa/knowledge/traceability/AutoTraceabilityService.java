package com.svedentsov.qa.knowledge.traceability;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Сервис для автоматического установления связей между документами и тест-кейсами.
 * Использует AI для семантического сопоставления и оценки схожести.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AutoTraceabilityService {

    private final KnowledgeTestRelationRepository relationRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final TestCaseRepository testCaseRepository;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    private static final float CONFIDENCE_THRESHOLD = 0.7f;
    private static final int BATCH_SIZE = 10;

    /**
     * Автоматически определяет и создаёт связи между документом и тест-кейсами.
     *
     * @param knowledgePageId ID страницы базы знаний
     * @param projectId       ID проекта для поиска тест-кейсов (опционально)
     * @return список созданных связей
     */
    @Transactional
    public Flux<KnowledgeTestRelation> autoLinkKnowledgePageToTestCases(
            UUID knowledgePageId,
            UUID projectId
    ) {
        log.info("Автоматическое связывание документа {} с тест-кейсами проекта {}",
                knowledgePageId, projectId);

        return resolvePagesForAutoLink(knowledgePageId)
                .flatMapMany(pages -> {
                    if (pages.isEmpty()) {
                        return Flux.empty();
                    }
                    // Получаем тест-кейсы проекта
                    Flux<TestCase> testCasesFlux = projectId != null
                            ? testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                            : testCaseRepository.findAll();

                    return testCasesFlux
                            .collectList()
                            .flatMapMany(testCases -> Flux.fromIterable(pages)
                                    .flatMap(page -> analyzeAndCreateLinks(page, testCases)));
                });
    }

    /**
     * Автоматически связывает все непокрытые документы с тест-кейсами.
     *
     * @param projectId ID проекта
     * @return общее количество созданных связей
     */
    @Transactional
    public Mono<Integer> autoLinkAllUncoveredPages(UUID projectId) {
        log.info("Массовое автоматическое связывание для проекта {}", projectId);

        return knowledgePageRepository.findTraceabilityCandidatePages()
                .collectList()
                .flatMap(pages -> {
                    // Фильтруем непокрытые документы
                    return relationRepository.findAll()
                            .map(KnowledgeTestRelation::getKnowledgePageId)
                            .collect(Collectors.toSet())
                            .flatMap(coveredPageIds -> {
                                List<KnowledgePage> uncoveredPages = pages.stream()
                                        .filter(p -> !coveredPageIds.contains(p.getId()))
                                        .collect(Collectors.toList());

                                return processPagesInBatches(uncoveredPages, projectId);
                            });
                });
    }

    private Mono<List<KnowledgePage>> resolvePagesForAutoLink(UUID knowledgePageId) {
        return knowledgePageRepository.findById(knowledgePageId)
                .flatMap(page -> knowledgePageRepository.findTestModelPagesBySourcePageId(page.getId())
                        .collectList()
                        .flatMap(pageFragments -> {
                            if (!pageFragments.isEmpty()) {
                                return Mono.just(pageFragments);
                            }
                            if ("FULL_FILE".equalsIgnoreCase(page.getSourceFragmentType())
                                    && page.getSourceFileId() != null) {
                                return knowledgePageRepository.findTestModelPagesBySourceFileId(page.getSourceFileId())
                                        .collectList()
                                        .map(fileFragments -> fileFragments.isEmpty() ? List.of(page) : fileFragments);
                            }
                            return Mono.just(List.of(page));
                        }))
                .defaultIfEmpty(List.of());
    }

    /**
     * Анализирует схожесть документа и тест-кейсов, создаёт связи.
     */
    private Flux<KnowledgeTestRelation> analyzeAndCreateLinks(
            KnowledgePage page,
            List<TestCase> testCases
    ) {
        if (testCases.isEmpty()) {
            log.warn("Нет тест-кейсов для анализа связей с документом {}", page.getId());
            return Flux.empty();
        }

        // Подготавливаем данные для AI-анализа
        String documentContent = truncateContent(buildDocumentPromptContent(page), 2000);
        String testCasesSummary = buildTestCasesSummary(testCases);

        Map<String, Object> promptParams = Map.of(
                "documentTitle", page.getTitle(),
                "requirementType", valueOrDefault(page.getRequirementType(), "UNSPECIFIED"),
                "requirementPriority", valueOrDefault(page.getRequirementPriority(), "UNSPECIFIED"),
                "classificationConfidence", page.getClassificationConfidence() == null
                        ? "UNSPECIFIED"
                        : page.getClassificationConfidence(),
                "documentContent", documentContent,
                "testCasesSummary", testCasesSummary,
                "maxLinks", 5
        );

        return promptService.renderAsync("autoTraceabilityPrompt", promptParams)
                .flatMap(promptString -> llmClient.callChat(
                        new Prompt(promptString),
                        ModelCapability.BALANCED,
                        true
                ))
                .map(tuple -> parseAiResponse(tuple.getT1()))
                .flatMapMany(links -> createLinksFromAiResponse(page.getId(), links, testCases))
                .onErrorResume(e -> {
                    log.error("Ошибка AI-анализа для документа {}: {}", page.getId(), e.getMessage());
                    return Flux.empty();
                });
    }

    /**
     * Обрабатывает страницы пакетами.
     */
    private Mono<Integer> processPagesInBatches(List<KnowledgePage> pages, UUID projectId) {
        List<List<KnowledgePage>> batches = partitionList(pages, BATCH_SIZE);

        return Flux.fromIterable(batches)
                .concatMap(batch -> processBatch(batch, projectId))
                .reduce(0, Integer::sum);
    }

    /**
     * Обрабатывает один пакет страниц.
     */
    private Mono<Integer> processBatch(List<KnowledgePage> pages, UUID projectId) {
        return Flux.fromIterable(pages)
                .flatMap(page -> autoLinkKnowledgePageToTestCases(page.getId(), projectId)
                        .collectList()
                        .map(List::size))
                .reduce(0, Integer::sum);
    }

    /**
     * Парсит ответ AI в список потенциальных связей.
     */
    private List<ProposedLink> parseAiResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа AI: {}", jsonResponse);
                return List.of();
            }
            JsonNode root = objectMapper.readTree(cleanedJson);
            JsonNode linksNode = root.isArray() ? root : root.get("proposedLinks");
            if (linksNode == null || !linksNode.isArray()) {
                return List.of();
            }
            return objectMapper.convertValue(linksNode, new TypeReference<>() {
            });
        } catch (Exception e) {
            log.error("Ошибка парсинга ответа AI: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * Создаёт связи на основе AI-рекомендаций.
     */
    private Flux<KnowledgeTestRelation> createLinksFromAiResponse(
            UUID knowledgePageId,
            List<ProposedLink> proposedLinks,
            List<TestCase> testCases
    ) {
        // Создаём мапу для быстрого поиска тест-кейсов
        Map<UUID, TestCase> testCaseMap = testCases.stream()
                .collect(Collectors.toMap(TestCase::getId, tc -> tc));

        return Flux.fromIterable(proposedLinks)
                .filter(link -> link.confidenceScore() >= CONFIDENCE_THRESHOLD)
                .flatMap(link -> {
                    try {
                        UUID testCaseId = UUID.fromString(link.testCaseId());
                        if (!testCaseMap.containsKey(testCaseId)) {
                            return Mono.empty();
                        }

                        KnowledgeTestRelation relation = new KnowledgeTestRelation(
                                knowledgePageId,
                                testCaseId,
                                link.relationType()
                        );
                        relation.setCreatedByAi(true);
                        relation.setConfidenceScore(link.confidenceScore());
                        relation.setCreatedAt(LocalDateTime.now());
                        relation.setUpdatedAt(LocalDateTime.now());

                        return relationRepository.save(relation)
                                .doOnSuccess(r -> log.debug(
                                        "Создана AI-связь: документ {} -> тест-кейс {} (confidence: {})",
                                        knowledgePageId, testCaseId, link.confidenceScore()));
                    } catch (IllegalArgumentException e) {
                        log.warn("Некорректный ID тест-кейса: {}", link.testCaseId());
                        return Mono.empty();
                    }
                });
    }

    /**
     * Строит сводку тест-кейсов для AI-анализа.
     */
    private String buildTestCasesSummary(List<TestCase> testCases) {
        return testCases.stream()
                .limit(20) // Ограничиваем количество для промпта
                .map(tc -> String.format("- [%s] type=%s priority=%s %s: %s",
                        tc.getId(),
                        tc.getType() != null ? tc.getType().name() : "UNKNOWN",
                        tc.getPriority() != null ? tc.getPriority().name() : "MEDIUM",
                        tc.getTitle(),
                        truncateContent(tc.getDescription(), 200)))
                .collect(Collectors.joining("\n"));
    }

    private String buildDocumentPromptContent(KnowledgePage page) {
        StringBuilder content = new StringBuilder();
        if (page.getRequirementType() != null) {
            content.append("RequirementType: ").append(page.getRequirementType()).append('\n');
        }
        if (page.getRequirementPriority() != null) {
            content.append("Priority: ").append(page.getRequirementPriority()).append('\n');
        }
        if (page.getClassificationConfidence() != null) {
            content.append("ClassificationConfidence: ").append(page.getClassificationConfidence()).append('\n');
        }
        if (page.getClassificationReason() != null && !page.getClassificationReason().isBlank()) {
            content.append("ClassificationReason: ").append(page.getClassificationReason().trim()).append('\n');
        }
        if (content.length() > 0) {
            content.append('\n');
        }
        content.append(page.getContent() == null ? "" : page.getContent());
        return content.toString();
    }

    private String valueOrDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    /**
     * Обрезает контент до указанной длины.
     */
    private String truncateContent(String content, int maxLength) {
        if (content == null) {
            return "";
        }
        return content.length() > maxLength
                ? content.substring(0, maxLength) + "..."
                : content;
    }

    /**
     * Разделяет список на части.
     */
    private <T> List<List<T>> partitionList(List<T> list, int batchSize) {
        List<List<T>> batches = new ArrayList<>();
        for (int i = 0; i < list.size(); i += batchSize) {
            batches.add(list.subList(i, Math.min(i + batchSize, list.size())));
        }
        return batches;
    }

    /**
     * Вычисляет семантическое сходство между документом и тест-кейсом.
     * Использует AI для оценки.
     */
    public Mono<Float> calculateSimilarity(String documentContent, String testCaseTitle, String testCaseDescription) {
        Map<String, Object> promptParams = Map.of(
                "documentContent", truncateContent(documentContent, 500),
                "testCaseTitle", testCaseTitle,
                "testCaseDescription", truncateContent(testCaseDescription, 200)
        );

        return promptService.renderAsync("similarityScorePrompt", promptParams)
                .flatMap(promptString -> llmClient.callChat(
                        new Prompt(promptString),
                        ModelCapability.FAST_RELIABLE,
                        true
                ))
                .map(result -> {
                    try {
                        return Float.parseFloat(result.getT1().trim());
                    } catch (NumberFormatException e) {
                        return 0.0f;
                    }
                })
                .onErrorReturn(0.0f);
    }

    /**
     * Модель предлагаемой связи от AI.
     */
    public record ProposedLink(
            String testCaseId,
            String relationType,
            float confidenceScore,
            String reason
    ) {
    }
}
