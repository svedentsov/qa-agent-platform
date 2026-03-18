package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.tms.api.dto.MergeDtos.ApprovedMergePreview;
import com.example.ragollama.tms.api.dto.MergeDtos.MergeOptions;
import com.example.ragollama.tms.api.dto.MergeDtos.MergePreviewResponse;
import com.example.ragollama.tms.application.service.TestCaseMergePersistenceService;
import com.example.ragollama.tms.application.service.TestCaseMergePersistenceService.MergeDataContext;
import com.example.ragollama.tms.application.service.TestCaseMergePersistenceService.MergedTestCaseData;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.merge.MergeAnalysisParser;
import com.example.ragollama.tms.application.service.merge.MergeAnalysisParser.MergeAnalysisResult;
import com.example.ragollama.tms.application.service.merge.MergeResponseBuilder;
import com.example.ragollama.tms.application.service.merge.MergeValidator;
import com.example.ragollama.tms.application.service.merge.MergeValidator.ValidationResult;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Skill для интеллектуального объединения тест-кейсов.
 * <p>
 * Функциональность:
 * - Анализ тест-кейсов через LLM
 * - Формирование предпросмотра объединения
 * - Выполнение объединения с переносом связей и комментариев
 * <p>
 * Делегирует:
 * - Валидацию -> MergeValidator
 * - Парсинг LLM -> MergeAnalysisParser
 * - Построение ответов -> MergeResponseBuilder
 * - Персистентность -> TestCaseMergePersistenceService
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TestCaseMergeSkill implements AgentSkill<TestCaseMergeSkill.Context, TestCaseMergeSkill.Result> {

    public static final String NAME = "test-case-merge";
    private static final String TEMPLATE_NAME = "test-case-merge-prompt";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final TestCaseMergePersistenceService persistenceService;
    private final MergeValidator validator;
    private final MergeAnalysisParser analysisParser;
    private final MergeResponseBuilder responseBuilder;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Интеллектуальное объединение тест-кейсов с сохранением связей и комментариев";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of();
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        long startTime = System.currentTimeMillis();

        log.info("TestCaseMergeSkill: режим={}, {} тест-кейсов, projectId={}",
                context.mode(), context.testCaseIds().size(), context.projectId());

        return validateAndExecute(context, startTime)
                .onErrorResume(e -> {
                    log.error("TestCaseMergeSkill failed: {}", e.getMessage(), e);
                    return Mono.just(Result.error("Merge failed: " + e.getMessage()));
                });
    }

    // ==================== Validation & Execution Flow ====================

    private Mono<Result> validateAndExecute(Context context, long startTime) {
        // 1. Валидация ID
        ValidationResult idValidation = validator.validateIds(context.testCaseIds());
        if (!idValidation.valid()) {
            return Mono.just(Result.error(idValidation.errorMessage()));
        }

        // 2. Валидация опций
        ValidationResult optionsValidation = validator.validateOptions(context.options());
        if (!optionsValidation.valid()) {
            return Mono.just(Result.error(optionsValidation.errorMessage()));
        }

        // 3. Загрузка данных
        return persistenceService.loadMergeData(context.testCaseIds(), context.projectId())
                .flatMap(dataContext -> validateAndExecuteWithContext(context, dataContext, startTime));
    }

    private Mono<Result> validateAndExecuteWithContext(
            Context context,
            MergeDataContext dataContext,
            long startTime) {

        // 4. Валидация загруженных тест-кейсов
        ValidationResult tcValidation = validator.validateTestCases(
                dataContext.testCases(), context.testCaseIds(), context.projectId());

        if (!tcValidation.valid()) {
            return Mono.just(Result.error(tcValidation.errorMessage()));
        }

        if (dataContext.isEmpty()) {
            return Mono.just(Result.error("Не найдены тест-кейсы для объединения"));
        }

        // 5. Выполнение в зависимости от режима
        if (context.mode() == MergeMode.PREVIEW) {
            return executePreview(dataContext, context, startTime);
        } else {
            return executeMerge(dataContext, context, startTime);
        }
    }

    // ==================== Preview Mode ====================

    private Mono<Result> executePreview(
            MergeDataContext dataContext,
            Context context,
            long startTime) {

        return analyzeWithLLM(dataContext)
                .flatMap(analysis -> responseBuilder.buildPreviewResponse(dataContext, analysis, startTime))
                .map(preview -> new Result(
                        true, null, preview, null, null, List.of(), 0, 0, null,
                        System.currentTimeMillis() - startTime
                ));
    }

    // ==================== Execute Mode ====================

    private Mono<Result> executeMerge(
            MergeDataContext dataContext,
            Context context,
            long startTime) {

        // Если есть утверждённый предпросмотр - используем его
        if (context.approvedPreview() != null) {
            return executeWithApprovedPreview(dataContext, context, startTime);
        }

        // Иначе сначала анализируем через LLM, потом объединяем
        return analyzeWithLLM(dataContext)
                .flatMap(analysis -> executeWithAnalysis(dataContext, context, analysis, startTime));
    }

    private Mono<Result> executeWithApprovedPreview(
            MergeDataContext dataContext,
            Context context,
            long startTime) {

        Optional<MergedTestCaseData> mergeDataOpt = responseBuilder.buildMergeDataFromPreview(context.approvedPreview());

        if (mergeDataOpt.isEmpty()) {
            return Mono.just(Result.error("Ошибка подготовки данных из предпросмотра"));
        }

        return doExecuteMerge(dataContext, context, mergeDataOpt.get(), startTime);
    }

    private Mono<Result> executeWithAnalysis(
            MergeDataContext dataContext,
            Context context,
            MergeAnalysisResult analysis,
            long startTime) {

        String customTitle = context.options() != null ? context.options().customTitle() : null;
        Optional<MergedTestCaseData> mergeDataOpt = responseBuilder.buildMergeDataFromAnalysis(analysis, customTitle);

        if (mergeDataOpt.isEmpty()) {
            return Mono.just(Result.error("Ошибка подготовки данных из анализа"));
        }

        return doExecuteMerge(dataContext, context, mergeDataOpt.get(), startTime);
    }

    // ==================== LLM Analysis ====================

    private Mono<MergeAnalysisResult> analyzeWithLLM(MergeDataContext dataContext) {
        List<Map<String, Object>> testCasesData = dataContext.testCases().stream()
                .map(tc -> toTemplateMap(tc, dataContext))
                .toList();

        Map<String, Object> templateParams = new HashMap<>();
        templateParams.put("testCases", testCasesData);

        log.info("Отправка {} тест-кейсов на анализ LLM для объединения", testCasesData.size());

        return llmClient.callWithTemplateForJson(TEMPLATE_NAME, templateParams, ModelCapability.BALANCED)
                .map(analysisParser::parse)
                .doOnNext(analysis -> log.info("LLM анализ завершён: shouldMerge={}, confidence={}",
                        analysis.recommendation().shouldMerge(), analysis.recommendation().confidence()));
    }

    private Map<String, Object> toTemplateMap(TestCase tc, MergeDataContext context) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", tc.getId().toString());
        map.put("title", tc.getTitle());
        map.put("type", tc.getType() != null ? tc.getType().name() : "UNKNOWN");
        map.put("priority", tc.getPriority() != null ? tc.getPriority().name() : "MEDIUM");
        map.put("status", tc.getStatus() != null ? tc.getStatus().name() : "DRAFT");
        map.put("description", tc.getDescription());
        map.put("preconditions", tc.getPreconditions());
        map.put("expectedResult", tc.getExpectedResult());
        map.put("steps", parseSteps(tc));

        // Передаём количество связей (сами связи будут перенесены автоматически)
        long linksCount = context.traceabilityLinks().stream()
                .filter(l -> l.getSourceEntityId().equals(tc.getId()))
                .count();
        map.put("traceabilityLinks", linksCount);

        // Передаём полные комментарии для анализа LLM
        List<Map<String, Object>> comments = context.comments().stream()
                .filter(c -> c.getTestCaseId().equals(tc.getId()))
                .map(c -> {
                    Map<String, Object> commentMap = new HashMap<>();
                    commentMap.put("content", c.getContent());
                    commentMap.put("commentType", c.getCommentType() != null ? c.getCommentType().name() : "NOTE");
                    commentMap.put("createdBy", c.getCreatedBy());
                    return commentMap;
                })
                .toList();
        map.put("comments", comments);

        // Передаём тестовые данные
        if (tc.getTestDataJson() != null) {
            map.put("testData", tc.getTestDataJson().asString());
        }

        return map;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> parseSteps(TestCase tc) {
        if (tc.getStepsJson() == null) return List.of();

        try {
            String json = tc.getStepsJson().asString();
            List<?> rawSteps = objectMapper.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<>() {
            });

            return rawSteps.stream()
                    .filter(item -> item instanceof Map)
                    .map(item -> {
                        Map<String, Object> step = new HashMap<>();
                        Map<?, ?> m = (Map<?, ?>) item;
                        step.put("order", m.get("order") != null ? m.get("order") : 0);
                        // Поддерживаем оба формата: "step" (новый) и "action" (старый)
                        Object actionValue = m.get("step") != null ? m.get("step") : m.get("action");
                        step.put("action", actionValue != null ? actionValue.toString() : "");
                        step.put("expectedResult", m.get("expectedResult") != null ? m.get("expectedResult").toString() : "");
                        return step;
                    })
                    .toList();
        } catch (Exception e) {
            log.warn("Ошибка парсинга шагов для тест-кейса {}: {}", tc.getId(), e.getMessage());
            return List.of();
        }
    }

    // ==================== Merge Execution ====================

    private Mono<Result> doExecuteMerge(
            MergeDataContext dataContext,
            Context context,
            MergedTestCaseData mergeData,
            long startTime) {

        List<UUID> sourceIds = dataContext.testCases().stream()
                .map(TestCase::getId)
                .toList();

        Map<UUID, String> tcTitles = dataContext.testCases().stream()
                .collect(Collectors.toMap(TestCase::getId, TestCase::getTitle));

        String createdBy = context.mergedBy() != null ? context.mergedBy() : "merge-service";
        String reason = context.options() != null ? context.options().mergeReason() : "User requested merge";

        // 1. Создаём объединённый тест-кейс
        return persistenceService.createMergedTestCase(mergeData, context.projectId(), createdBy)
                .flatMap(mergedTc -> executePostMergeOperations(
                        mergedTc, sourceIds, tcTitles, context, reason, createdBy, startTime));
    }

    private Mono<Result> executePostMergeOperations(
            TestCase mergedTc,
            List<UUID> sourceIds,
            Map<UUID, String> tcTitles,
            Context context,
            String reason,
            String createdBy,
            long startTime) {

        // 2. Переносим связи
        Mono<Integer> transferLinksMono = persistenceService
                .transferLinks(sourceIds, mergedTc.getId(), reason)
                .collectList()
                .map(List::size);

        // 3. Переносим комментарии
        Mono<Integer> transferCommentsMono = persistenceService
                .transferComments(sourceIds, mergedTc.getId(), tcTitles)
                .collectList()
                .map(List::size);

        // 4. Архивируем исходные
        Mono<List<TestCase>> archiveMono = persistenceService
                .archiveTestCases(sourceIds, reason, mergedTc.getId())
                .collectList();

        // 5. Создаём запись истории
        Mono<UUID> recordMono = persistenceService
                .createMergeRecord(
                        context.projectId(),
                        mergedTc.getId(),
                        sourceIds,
                        tcTitles.values().stream().toList(),
                        reason,
                        createdBy)
                .map(r -> r.getId());

        return Mono.zip(transferLinksMono, transferCommentsMono, archiveMono, recordMono)
                .map(tuple -> {
                    int linksCount = tuple.getT1();
                    int commentsCount = tuple.getT2();
                    List<TestCase> archived = tuple.getT3();
                    UUID recordId = tuple.getT4();

                    log.info("Объединение завершено: создан TC {}, архивировано {}, перенесено связей {}, комментариев {}",
                            mergedTc.getId(), archived.size(), linksCount, commentsCount);

                    return new Result(
                            true, null, null,
                            mergedTc.getId(), mergedTc.getTitle(),
                            sourceIds, linksCount, commentsCount, recordId,
                            System.currentTimeMillis() - startTime
                    );
                });
    }

    // ==================== Context & Result ====================

    /**
     * Контекст для объединения тест-кейсов.
     */
    public record Context(
            List<UUID> testCaseIds,
            UUID projectId,
            MergeMode mode,
            MergeOptions options,
            ApprovedMergePreview approvedPreview,
            String mergedBy
    ) {
        public static Context forPreview(List<UUID> testCaseIds, UUID projectId) {
            return new Context(testCaseIds, projectId, MergeMode.PREVIEW,
                    new MergeOptions(true, true, true, true, null, "Preview"), null, null);
        }

        public static Context forExecute(List<UUID> testCaseIds, UUID projectId,
                                         MergeOptions options, ApprovedMergePreview approvedPreview,
                                         String mergedBy) {
            return new Context(testCaseIds, projectId, MergeMode.EXECUTE,
                    options, approvedPreview, mergedBy);
        }
    }

    /**
     * Результат объединения.
     */
    public record Result(
            boolean success,
            String error,
            MergePreviewResponse preview,
            UUID mergedTestCaseId,
            String mergedTitle,
            List<UUID> archivedTestCaseIds,
            int transferredLinksCount,
            int transferredCommentsCount,
            UUID mergeRecordId,
            long durationMs
    ) {
        public static Result error(String error) {
            return new Result(false, error, null, null, null, null, 0, 0, null, 0);
        }

        public boolean isPreview() {
            return preview != null;
        }
    }

    /**
     * Режим работы.
     */
    public enum MergeMode {
        PREVIEW,  // Только предпросмотр
        EXECUTE   // Выполнить объединение
    }
}