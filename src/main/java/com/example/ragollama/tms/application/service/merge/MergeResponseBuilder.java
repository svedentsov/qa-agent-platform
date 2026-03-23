package com.example.ragollama.tms.application.service.merge;

import com.example.ragollama.tms.api.dto.MergeDtos.*;
import com.example.ragollama.tms.application.service.TestCaseMergePersistenceService.MergeDataContext;
import com.example.ragollama.tms.application.service.TestCaseMergePersistenceService.MergedTestCaseData;
import com.example.ragollama.tms.domain.integration.entity.TraceabilityLink;
import com.example.ragollama.tms.domain.integration.repository.DocumentRegistryRepository;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import com.example.ragollama.tms.domain.testcase.entity.TestCaseComment;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Построитель ответов для операций объединения тест-кейсов.
 * <p>
 * Отвечает за:
 * - Формирование preview-ответа
 * - Формирование execute-ответа
 * - Сериализацию шагов в JSON
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MergeResponseBuilder {

    private final ObjectMapper objectMapper;
    private final DocumentRegistryRepository documentRegistryRepository;

    /**
     * Строит ответ предпросмотра объединения.
     */
    public Mono<MergePreviewResponse> buildPreviewResponse(
            MergeDataContext dataContext,
            MergeAnalysisParser.MergeAnalysisResult analysis,
            long startTime) {

        // Строим информацию о комментариях
        Map<UUID, String> tcTitles = dataContext.testCases().stream()
                .collect(Collectors.toMap(TestCase::getId, TestCase::getTitle));

        List<CommentInfo> commentsInfo = dataContext.comments().stream()
                .map(comment -> toCommentInfo(comment, tcTitles))
                .toList();

        // Строим статистику
        MergeSourceStatistics sourceStats = buildSourceStatistics(dataContext, analysis);

        // Асинхронно загружаем названия документов для связей
        return buildLinksInfoWithTitles(dataContext.traceabilityLinks())
                .map(linksInfo -> new MergePreviewResponse(
                        true,
                        null,
                        analysis.getProposedTitle(),
                        analysis.getProposedDescription(),
                        analysis.getProposedType(),
                        analysis.getProposedPriority(),
                        analysis.getMergedSteps(),
                        analysis.getMergedPreconditions(),
                        analysis.getMergedExpectedResult(),
                        analysis.getMergedTestData(),
                        linksInfo,
                        commentsInfo,
                        analysis.getConflicts(),
                        analysis.getRecommendation(),
                        sourceStats
                ));
    }

    /**
     * Строит ответ выполнения объединения.
     */
    public MergeResultResponse buildExecuteResponse(
            TestCase mergedTestCase,
            List<UUID> sourceIds,
            int transferredLinksCount,
            int transferredCommentsCount,
            UUID mergeRecordId,
            long durationMs) {

        return new MergeResultResponse(
                true,
                null,
                mergedTestCase.getId(),
                mergedTestCase.getTitle(),
                sourceIds,
                transferredLinksCount,
                transferredCommentsCount,
                mergeRecordId,
                durationMs
        );
    }

    /**
     * Строит данные для создания объединённого тест-кейса из анализа.
     */
    public Optional<MergedTestCaseData> buildMergeDataFromAnalysis(
            MergeAnalysisParser.MergeAnalysisResult analysis,
            String customTitle) {

        try {
            Json stepsJson = serializeSteps(analysis.getMergedSteps());
            Json testDataJson = serializeTestData(analysis.getMergedTestData());

            return Optional.of(new MergedTestCaseData(
                    customTitle != null ? customTitle : analysis.getProposedTitle(),
                    analysis.getProposedDescription(),
                    analysis.getProposedType(),
                    analysis.getProposedPriority(),
                    analysis.getMergedPreconditions(),
                    stepsJson,
                    analysis.getMergedExpectedResult(),
                    testDataJson
            ));
        } catch (Exception e) {
            log.error("Ошибка при создании данных для объединения: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Строит данные для создания объединённого тест-кейса из утверждённого предпросмотра.
     */
    public Optional<MergedTestCaseData> buildMergeDataFromPreview(ApprovedMergePreview preview) {
        try {
            Json stepsJson = serializeStepsFromPreview(preview.steps());

            return Optional.of(new MergedTestCaseData(
                    preview.title(),
                    preview.description(),
                    preview.type(),
                    preview.priority(),
                    preview.preconditions(),
                    stepsJson,
                    preview.expectedResult(),
                    null // testData
            ));
        } catch (Exception e) {
            log.error("Ошибка при создании данных из предпросмотра: {}", e.getMessage());
            return Optional.empty();
        }
    }

    // ==================== Private Methods ====================

    private List<TraceabilityLinkInfo> buildLinksInfo(List<TraceabilityLink> links) {
        return links.stream()
                .map(link -> new TraceabilityLinkInfo(
                        link.getId(),
                        link.getTargetEntityId(),
                        link.getTargetEntityType().name(),
                        null, // targetTitle - можно загрузить отдельно
                        link.getLinkType().name(),
                        link.getSourceEntityId()
                ))
                .toList();
    }

    /**
     * Строит информацию о связях с загрузкой названий целевых сущностей.
     */
    private Mono<List<TraceabilityLinkInfo>> buildLinksInfoWithTitles(List<TraceabilityLink> links) {
        if (links.isEmpty()) {
            return Mono.just(List.of());
        }

        // Собираем все ID документов, на которые ссылаются связи
        Set<UUID> documentIds = links.stream()
                .filter(link -> link.getTargetEntityType() == TraceabilityLink.EntityType.DOCUMENT)
                .map(TraceabilityLink::getTargetEntityId)
                .collect(Collectors.toSet());

        if (documentIds.isEmpty()) {
            // Если нет связей с документами, возвращаем без названий
            return Mono.just(buildLinksInfo(links));
        }

        // Загружаем названия документов
        return Flux.fromIterable(documentIds)
                .flatMap(docId -> documentRegistryRepository.findById(docId)
                        .map(doc -> Map.entry(docId, doc.getTitle()))
                        .onErrorResume(e -> {
                            log.debug("Не удалось загрузить документ {}: {}", docId, e.getMessage());
                            return Mono.empty();
                        }))
                .collectMap(Map.Entry::getKey, Map.Entry::getValue)
                .map(titleMap -> {
                    return links.stream()
                            .map(link -> {
                                String title = null;
                                if (link.getTargetEntityType() == TraceabilityLink.EntityType.DOCUMENT) {
                                    title = titleMap.get(link.getTargetEntityId());
                                }
                                return new TraceabilityLinkInfo(
                                        link.getId(),
                                        link.getTargetEntityId(),
                                        link.getTargetEntityType().name(),
                                        title,
                                        link.getLinkType().name(),
                                        link.getSourceEntityId()
                                );
                            })
                            .toList();
                });
    }

    private CommentInfo toCommentInfo(TestCaseComment comment, Map<UUID, String> tcTitles) {
        return new CommentInfo(
                comment.getId(),
                comment.getContent(),
                comment.getCommentType().name(),
                comment.getCreatedBy(),
                comment.getCreatedAt(),
                comment.getTestCaseId(),
                tcTitles.get(comment.getTestCaseId())
        );
    }

    private MergeSourceStatistics buildSourceStatistics(
            MergeDataContext dataContext,
            MergeAnalysisParser.MergeAnalysisResult analysis) {

        List<SourceTestCaseInfo> sourceInfos = dataContext.testCases().stream()
                .map(tc -> toSourceTestCaseInfo(tc, dataContext))
                .toList();

        int totalSteps = dataContext.testCases().stream()
                .mapToInt(this::countSteps)
                .sum();

        return new MergeSourceStatistics(
                dataContext.testCases().size(),
                totalSteps,
                analysis.getMergedSteps().size(),
                dataContext.traceabilityLinks().size(),
                dataContext.comments().size(),
                sourceInfos
        );
    }

    private SourceTestCaseInfo toSourceTestCaseInfo(TestCase tc, MergeDataContext context) {
        long linksCount = context.traceabilityLinks().stream()
                .filter(l -> l.getSourceEntityId().equals(tc.getId()))
                .count();

        long commentsCount = context.comments().stream()
                .filter(c -> c.getTestCaseId().equals(tc.getId()))
                .count();

        return new SourceTestCaseInfo(
                tc.getId(),
                tc.getTitle(),
                tc.getType(),
                tc.getPriority(),
                tc.getDescription() != null ? tc.getDescription() : "",
                tc.getPreconditions() != null ? tc.getPreconditions() : "",
                tc.getExpectedResult() != null ? tc.getExpectedResult() : "",
                extractSteps(tc),
                tc.getTestDataJson() != null ? tc.getTestDataJson().asString() : null,
                countSteps(tc),
                (int) linksCount,
                (int) commentsCount
        );
    }

    private int countSteps(TestCase tc) {
        if (tc.getStepsJson() == null) return 0;
        try {
            String json = tc.getStepsJson().asString();
            if (json.startsWith("[")) {
                return objectMapper.readTree(json).size();
            }
        } catch (Exception e) {
            log.debug("Не удалось подсчитать шаги для тест-кейса {}", tc.getId());
        }
        return 0;
    }

    private List<SourceStepDto> extractSteps(TestCase tc) {
        if (tc.getStepsJson() == null) return List.of();
        try {
            String json = tc.getStepsJson().asString();
            if (json.startsWith("[")) {
                var array = objectMapper.readTree(json);
                List<SourceStepDto> steps = new ArrayList<>();
                for (int i = 0; i < array.size(); i++) {
                    var node = array.get(i);
                    // Поддерживаем оба формата: "action" (старый) и "step" (новый)
                    String actionText = node.has("step") ? node.get("step").asText() :
                            node.has("action") ? node.get("action").asText() : "";
                    steps.add(new SourceStepDto(
                            i + 1,
                            actionText,
                            node.has("expectedResult") ? node.get("expectedResult").asText() : null
                    ));
                }
                return steps;
            }
        } catch (Exception e) {
            log.debug("Не удалось извлечь шаги для тест-кейса {}", tc.getId());
        }
        return List.of();
    }

    private Json serializeSteps(List<MergedStepDto> steps) {
        try {
            List<Map<String, Object>> stepsList = steps.stream()
                    .map(step -> {
                        Map<String, Object> map = new HashMap<>();
                        map.put("order", step.order());
                        map.put("step", step.action());  // Используем "step" для совместимости с TestCaseStep
                        map.put("testData", step.testData());  // Добавляем testData
                        map.put("expectedResult", step.expectedResult());
                        return map;
                    })
                    .toList();
            return Json.of(objectMapper.writeValueAsString(stepsList));
        } catch (Exception e) {
            log.warn("Ошибка сериализации шагов: {}", e.getMessage());
            return Json.of("[]");
        }
    }

    private Json serializeStepsFromPreview(List<MergedStepDto> steps) {
        try {
            List<Map<String, Object>> stepsList = steps.stream()
                    .map(step -> {
                        Map<String, Object> map = new HashMap<>();
                        map.put("order", step.order());
                        map.put("step", step.action());  // Используем "step" для совместимости с TestCaseStep
                        map.put("testData", step.testData());  // Добавляем testData
                        map.put("expectedResult", step.expectedResult());
                        return map;
                    })
                    .toList();
            return Json.of(objectMapper.writeValueAsString(stepsList));
        } catch (Exception e) {
            throw new RuntimeException("Ошибка сериализации шагов: " + e.getMessage(), e);
        }
    }

    private Json serializeTestData(Map<String, Object> testData) {
        if (testData == null || testData.isEmpty()) {
            return null;
        }
        try {
            return Json.of(objectMapper.writeValueAsString(testData));
        } catch (Exception e) {
            log.warn("Ошибка сериализации тестовых данных: {}", e.getMessage());
            return null;
        }
    }
}
