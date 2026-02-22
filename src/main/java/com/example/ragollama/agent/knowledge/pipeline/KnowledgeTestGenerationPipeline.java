package com.example.ragollama.agent.knowledge.pipeline;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.knowledge.domain.DocumentationAnalyzerAgent;
import com.example.ragollama.agent.knowledge.domain.KnowledgeToTestAgent;
import com.example.ragollama.agent.knowledge.domain.TestScenarioExtractorAgent;
import com.example.ragollama.agent.testanalysis.model.TestCase;
import com.example.ragollama.knowledge.domain.KnowledgePage;
import com.example.ragollama.knowledge.repository.KnowledgePageRepository;
import com.example.ragollama.knowledge.traceability.KnowledgeTestRelation;
import com.example.ragollama.knowledge.traceability.KnowledgeTraceabilityService;
import com.example.ragollama.testcases.application.service.TestCaseManagementService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeoutException;

/**
 * Пайплайн для генерации тест-кейсов из документации Knowledge Base.
 * Полный цикл: документация → требования → тесты → AI-ревью → автосохранение.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class KnowledgeTestGenerationPipeline {

    private final AgentOrchestratorService orchestratorService;
    private final KnowledgePageRepository knowledgePageRepository;
    private final KnowledgeTraceabilityService traceabilityService;
    private final TestCaseManagementService testCaseManagementService;

    private static final int DEFAULT_TEST_COUNT = 5;
    private static final Duration PIPELINE_TIMEOUT = Duration.ofMinutes(5);

    /**
     * Запускает полный пайплайн генерации тестов для документа.
     *
     * @param request запрос на генерацию
     * @return результат выполнения пайплайна
     */
    public Mono<PipelineResult> execute(PipelineRequest request) {
        log.info("Запуск пайплайна генерации тестов для документа {}", request.knowledgePageId());

        LocalDateTime startTime = LocalDateTime.now();
        UUID traceId = UUID.randomUUID();

        return knowledgePageRepository.findById(request.knowledgePageId())
                .flatMap(page -> executePipelineStages(page, request, traceId))
                .map(result -> {
                    result.setDurationMs(java.time.Duration.between(startTime, LocalDateTime.now()).toMillis());
                    return result;
                })
                .timeout(PIPELINE_TIMEOUT, Mono.error(new TimeoutException("Превышено время выполнения пайплайна")))
                .onErrorResume(e -> {
                    log.error("Ошибка выполнения пайплайна: {}", e.getMessage());
                    return Mono.just(PipelineResult.failed(request.knowledgePageId(), e.getMessage()));
                });
    }

    /**
     * Запускает пайплайн для множества документов.
     *
     * @param requests список запросов
     * @return поток результатов
     */
    public Flux<PipelineResult> executeBatch(List<PipelineRequest> requests) {
        log.info("Запуск batch-генерации для {} документов", requests.size());

        return Flux.fromIterable(requests)
                .flatMap(this::execute, 3); // Параллельная обработка до 3 документов
    }

    /**
     * Выполняет этапы пайплайна.
     */
    private Mono<PipelineResult> executePipelineStages(
            KnowledgePage page,
            PipelineRequest request,
            UUID traceId
    ) {
        // Этап 1: Анализ документации
        Mono<StageResult> analysisStage = executeAnalysisStage(page, traceId);

        // Этап 2: Генерация тестов
        Mono<StageResult> generationStage = analysisStage.flatMap(analysisResult -> 
                executeGenerationStage(page, request, analysisResult, traceId));

        // Этап 3: Сохранение и создание связей
        Mono<PipelineResult> saveStage = generationStage.flatMap(generationResult ->
                executeSaveStage(page, request, generationResult, traceId));

        return saveStage;
    }

    /**
     * Этап 1: Анализ документации.
     */
    private Mono<StageResult> executeAnalysisStage(KnowledgePage page, UUID traceId) {
        log.debug("[{}] Этап 1: Анализ документации", traceId);

        AgentContext context = new AgentContext(Map.of(
                DocumentationAnalyzerAgent.DOCUMENT_CONTENT_KEY, page.getContent(),
                DocumentationAnalyzerAgent.DOCUMENT_TITLE_KEY, page.getTitle(),
                DocumentationAnalyzerAgent.ANALYSIS_TYPE_KEY, "FULL"
        ));

        return orchestratorService.invokeSingle("documentation-analyzer-agent", context)
                .map(result -> {
                    if (result.status() == AgentResult.Status.FAILURE) {
                        throw new PipelineException("Анализ документации не удался: " + result.summary());
                    }
                    return new StageResult("ANALYSIS", true, result.details());
                })
                .onErrorMap(e -> new PipelineException("Ошибка анализа: " + e.getMessage()));
    }

    /**
     * Этап 2: Генерация тест-кейсов.
     */
    @SuppressWarnings("unchecked")
    private Mono<StageResult> executeGenerationStage(
            KnowledgePage page,
            PipelineRequest request,
            StageResult analysisResult,
            UUID traceId
    ) {
        log.debug("[{}] Этап 2: Генерация тест-кейсов", traceId);

        int testCount = request.testCount() != null ? request.testCount() : DEFAULT_TEST_COUNT;
        List<String> testTypes = request.testTypes() != null ? request.testTypes() : 
                List.of("POSITIVE", "NEGATIVE", "EDGE_CASE");

        AgentContext context = new AgentContext(Map.of(
                KnowledgeToTestAgent.DOCUMENT_CONTENT_KEY, page.getContent(),
                KnowledgeToTestAgent.DOCUMENT_TITLE_KEY, page.getTitle(),
                KnowledgeToTestAgent.DOCUMENT_TYPE_KEY, "REQUIREMENTS",
                KnowledgeToTestAgent.TEST_TYPES_KEY, testTypes,
                KnowledgeToTestAgent.COUNT_KEY, testCount,
                KnowledgeToTestAgent.PROJECT_ID_KEY, request.projectId(),
                KnowledgeToTestAgent.KNOWLEDGE_PAGE_ID_KEY, request.knowledgePageId()
        ));

        return orchestratorService.invokeSingle("knowledge-to-test-agent", context)
                .map(result -> {
                    if (result.status() == AgentResult.Status.FAILURE) {
                        throw new PipelineException("Генерация тестов не удалась: " + result.summary());
                    }

                    List<TestCase> testCases = (List<TestCase>) result.details().get("testCases");
                    return new StageResult("GENERATION", true, Map.of(
                            "testCases", testCases,
                            "count", testCases.size()
                    ));
                })
                .onErrorMap(e -> new PipelineException("Ошибка генерации: " + e.getMessage()));
    }

    /**
     * Этап 3: Сохранение и создание связей.
     */
    @SuppressWarnings("unchecked")
    private Mono<PipelineResult> executeSaveStage(
            KnowledgePage page,
            PipelineRequest request,
            StageResult generationResult,
            UUID traceId
    ) {
        log.debug("[{}] Этап 3: Сохранение результатов", traceId);

        List<TestCase> testCases = (List<TestCase>) generationResult.data().get("testCases");

        if (testCases == null || testCases.isEmpty()) {
            return Mono.just(PipelineResult.empty(request.knowledgePageId()));
        }

        // Сохраняем тест-кейсы
        return testCaseManagementService.importFromFile(
                        request.projectId(),
                        page.getTitle(),
                        page.getContent(),
                        page.getContent().hashCode() + "",
                        request.userName()
                )
                .flatMap(sourceResponse -> {
                    // Создаём связи с документом
                    return traceabilityService.linkSourceToKnowledgePage(
                                    sourceResponse.id(),
                                    request.knowledgePageId(),
                                    request.userName()
                            )
                            .then(Mono.just(sourceResponse));
                })
                .map(sourceResponse -> {
                    PipelineResult result = PipelineResult.success(
                            request.knowledgePageId(),
                            page.getTitle(),
                            testCases.size(),
                            sourceResponse.id()
                    );
                    result.setStageResults(List.of(
                            new StageResult("ANALYSIS", true, Map.of()),
                            generationResult,
                            new StageResult("SAVE", true, Map.of("sourceId", sourceResponse.id()))
                    ));
                    return result;
                });
    }

    // === DTOs ===

    /**
     * Запрос на выполнение пайплайна.
     */
    public record PipelineRequest(
            UUID knowledgePageId,
            UUID projectId,
            List<String> testTypes,
            Integer testCount,
            String userName,
            boolean createTraceabilityLinks
    ) {
        public static PipelineRequest of(UUID knowledgePageId, UUID projectId, String userName) {
            return new PipelineRequest(knowledgePageId, projectId, null, null, userName, true);
        }
    }

    /**
     * Результат выполнения пайплайна.
     */
    @lombok.Data
    @lombok.Builder
    public static class PipelineResult {
        private UUID knowledgePageId;
        private String documentTitle;
        private boolean success;
        private String errorMessage;
        private int generatedTestCount;
        private UUID sourceId;
        private List<StageResult> stageResults;
        private long durationMs;

        public static PipelineResult success(UUID pageId, String title, int count, UUID sourceId) {
            return PipelineResult.builder()
                    .knowledgePageId(pageId)
                    .documentTitle(title)
                    .success(true)
                    .generatedTestCount(count)
                    .sourceId(sourceId)
                    .build();
        }

        public static PipelineResult failed(UUID pageId, String error) {
            return PipelineResult.builder()
                    .knowledgePageId(pageId)
                    .success(false)
                    .errorMessage(error)
                    .build();
        }

        public static PipelineResult empty(UUID pageId) {
            return PipelineResult.builder()
                    .knowledgePageId(pageId)
                    .success(true)
                    .generatedTestCount(0)
                    .build();
        }
    }

    /**
     * Результат этапа пайплайна.
     */
    public record StageResult(
            String stageName,
            boolean success,
            Map<String, Object> data
    ) {}

    /**
     * Исключение пайплайна.
     */
    public static class PipelineException extends RuntimeException {
        public PipelineException(String message) {
            super(message);
        }

        public PipelineException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}