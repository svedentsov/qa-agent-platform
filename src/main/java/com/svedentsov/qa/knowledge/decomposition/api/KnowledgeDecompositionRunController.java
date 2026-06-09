package com.svedentsov.qa.knowledge.decomposition.api;

import com.svedentsov.qa.knowledge.analysis.dto.BulkReviewKnowledgeAnalysisFragmentsRequest;
import com.svedentsov.qa.knowledge.analysis.dto.KnowledgeAnalysisFragmentDto;
import com.svedentsov.qa.knowledge.analysis.dto.KnowledgeAnalysisFragmentRelationDto;
import com.svedentsov.qa.knowledge.analysis.dto.MergeKnowledgeAnalysisFragmentsRequest;
import com.svedentsov.qa.knowledge.analysis.dto.SplitKnowledgeAnalysisFragmentRequest;
import com.svedentsov.qa.knowledge.analysis.dto.UpdateKnowledgeAnalysisFragmentReviewRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.GenerateKnowledgeDecompositionDraftsRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionDraftGenerationResponse;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionPreviewRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionPreviewResponse;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionRunComparisonResponse;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionRunDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionRunEventDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionRunExportResponse;
import com.svedentsov.qa.knowledge.decomposition.dto.StartKnowledgeDecompositionRunRequest;
import com.svedentsov.qa.knowledge.decomposition.service.KnowledgeAnalysisFragmentRelationService;
import com.svedentsov.qa.knowledge.decomposition.service.KnowledgeDecompositionDraftGenerationService;
import com.svedentsov.qa.knowledge.decomposition.service.KnowledgeDecompositionLifecycleService;
import com.svedentsov.qa.knowledge.decomposition.service.KnowledgeDecompositionPreviewService;
import com.svedentsov.qa.knowledge.decomposition.service.KnowledgeDecompositionReviewService;
import com.svedentsov.qa.knowledge.decomposition.service.KnowledgeDecompositionRunInsightService;
import com.svedentsov.qa.knowledge.decomposition.service.KnowledgeDecompositionRunService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "Декомпозиция базы знаний", description = "Ручные и настраиваемые запуски декомпозиции файлов и страниц базы знаний")
public class KnowledgeDecompositionRunController {

    private final KnowledgeDecompositionRunService service;
    private final KnowledgeDecompositionPreviewService previewService;
    private final KnowledgeDecompositionLifecycleService lifecycleService;
    private final KnowledgeDecompositionReviewService reviewService;
    private final KnowledgeAnalysisFragmentRelationService relationService;
    private final KnowledgeDecompositionDraftGenerationService draftGenerationService;
    private final KnowledgeDecompositionRunInsightService insightService;

    @PostMapping("/files/{fileId}/decomposition-runs")
    @Operation(summary = "Запустить ручную декомпозицию загруженного файла базы знаний")
    public Mono<ResponseEntity<KnowledgeDecompositionRunDto>> startRun(
            @PathVariable UUID fileId,
            @RequestBody(required = false) StartKnowledgeDecompositionRunRequest request) {

        return service.startRun(fileId, request)
                .map(run -> ResponseEntity.accepted().body(run));
    }

    @PostMapping("/knowledge-base/{pageId}/decomposition-runs")
    @Operation(summary = "Запустить ручную декомпозицию существующей страницы базы знаний")
    public Mono<ResponseEntity<KnowledgeDecompositionRunDto>> startPageRun(
            @PathVariable UUID pageId,
            @RequestBody(required = false) StartKnowledgeDecompositionRunRequest request) {

        return service.startPageRun(pageId, request)
                .map(run -> ResponseEntity.accepted().body(run));
    }

    @GetMapping("/files/{fileId}/decomposition-runs")
    @Operation(summary = "Получить историю запусков декомпозиции для файла")
    public Flux<KnowledgeDecompositionRunDto> listFileRuns(@PathVariable UUID fileId) {
        return service.listFileRuns(fileId);
    }

    @GetMapping("/knowledge-base/{pageId}/decomposition-runs")
    @Operation(summary = "Получить историю запусков декомпозиции для страницы базы знаний")
    public Flux<KnowledgeDecompositionRunDto> listPageRuns(@PathVariable UUID pageId) {
        return service.listPageRuns(pageId);
    }

    @GetMapping("/knowledge/decomposition-runs")
    @Operation(summary = "Получить последние доступные пользователю запуски декомпозиции")
    public Flux<KnowledgeDecompositionRunDto> listRecentRuns(@RequestParam(defaultValue = "50") int limit) {
        return service.listRecentRuns(limit);
    }

    @PostMapping("/knowledge-base/{pageId}/decomposition-runs/preview")
    @Operation(summary = "Построить предпросмотр декомпозиции существующей страницы базы знаний")
    public Mono<ResponseEntity<KnowledgeDecompositionPreviewResponse>> previewPageRun(
            @PathVariable UUID pageId,
            @RequestBody(required = false) KnowledgeDecompositionPreviewRequest request) {

        return previewService.previewPage(pageId, request)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/knowledge/decomposition-runs/{runId}")
    @Operation(summary = "Получить запуск декомпозиции базы знаний по идентификатору")
    public Mono<ResponseEntity<KnowledgeDecompositionRunDto>> getRun(@PathVariable UUID runId) {
        return service.getRun(runId).map(ResponseEntity::ok);
    }

    @GetMapping("/knowledge/decomposition-runs/{runId}/export")
    @Operation(summary = "Экспортировать запуск декомпозиции с фрагментами, связями и событиями")
    public Mono<ResponseEntity<KnowledgeDecompositionRunExportResponse>> exportRun(@PathVariable UUID runId) {
        return insightService.exportRun(runId).map(ResponseEntity::ok);
    }

    @GetMapping("/knowledge/decomposition-runs/{runId}/compare/{baselineRunId}")
    @Operation(summary = "Сравнить два запуска декомпозиции")
    public Mono<ResponseEntity<KnowledgeDecompositionRunComparisonResponse>> compareRuns(
            @PathVariable UUID runId,
            @PathVariable UUID baselineRunId) {

        return insightService.compareRuns(runId, baselineRunId).map(ResponseEntity::ok);
    }

    @GetMapping("/knowledge/decomposition-runs/{runId}/fragments")
    @Operation(summary = "Получить типизированные аналитические фрагменты запуска декомпозиции")
    public Flux<KnowledgeAnalysisFragmentDto> getRunFragments(@PathVariable UUID runId) {
        return previewService.getRunFragments(runId);
    }

    @GetMapping("/knowledge/decomposition-runs/{runId}/events")
    @Operation(summary = "Получить события таймлайна запуска декомпозиции")
    public Flux<KnowledgeDecompositionRunEventDto> getRunEvents(@PathVariable UUID runId) {
        return previewService.getRunEvents(runId);
    }

    @GetMapping(value = "/knowledge/decomposition-runs/{runId}/events/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Получить поток событий запуска декомпозиции")
    public Flux<KnowledgeDecompositionRunEventDto> streamRunEvents(@PathVariable UUID runId) {
        return Flux.interval(Duration.ZERO, Duration.ofSeconds(1))
                .flatMap(ignored -> previewService.getRunEvents(runId))
                .distinct(KnowledgeDecompositionRunEventDto::id)
                .takeUntil(event -> finalEventStages().contains(event.stage()));
    }

    @PatchMapping("/knowledge/decomposition-runs/{runId}/fragments/{fragmentId}")
    @Operation(summary = "Обновить ревью-статус и содержимое preview-фрагмента")
    public Mono<ResponseEntity<KnowledgeDecompositionPreviewResponse>> updateFragmentReview(
            @PathVariable UUID runId,
            @PathVariable UUID fragmentId,
            @RequestBody UpdateKnowledgeAnalysisFragmentReviewRequest request) {

        return reviewService.updateFragment(runId, fragmentId, request).map(ResponseEntity::ok);
    }

    @PostMapping("/knowledge/decomposition-runs/{runId}/fragments/bulk-review")
    @Operation(summary = "Массово обновить ревью-статус preview-фрагментов")
    public Mono<ResponseEntity<KnowledgeDecompositionPreviewResponse>> bulkReviewFragments(
            @PathVariable UUID runId,
            @RequestBody BulkReviewKnowledgeAnalysisFragmentsRequest request) {

        return reviewService.bulkReview(runId, request).map(ResponseEntity::ok);
    }

    @PostMapping("/knowledge/decomposition-runs/{runId}/fragments/merge")
    @Operation(summary = "Объединить preview-фрагменты в один утверждаемый фрагмент")
    public Mono<ResponseEntity<KnowledgeDecompositionPreviewResponse>> mergeFragments(
            @PathVariable UUID runId,
            @RequestBody MergeKnowledgeAnalysisFragmentsRequest request) {

        return reviewService.mergeFragments(runId, request).map(ResponseEntity::ok);
    }

    @PostMapping("/knowledge/decomposition-runs/{runId}/fragments/{fragmentId}/split")
    @Operation(summary = "Разделить preview-фрагмент на несколько частей")
    public Mono<ResponseEntity<KnowledgeDecompositionPreviewResponse>> splitFragment(
            @PathVariable UUID runId,
            @PathVariable UUID fragmentId,
            @RequestBody SplitKnowledgeAnalysisFragmentRequest request) {

        return reviewService.splitFragment(runId, fragmentId, request).map(ResponseEntity::ok);
    }

    @GetMapping("/knowledge/decomposition-runs/{runId}/relations")
    @Operation(summary = "Получить связи между preview-фрагментами запуска")
    public Flux<KnowledgeAnalysisFragmentRelationDto> getRunRelations(@PathVariable UUID runId) {
        return relationService.listRelations(runId);
    }

    @PostMapping("/knowledge/decomposition-runs/{runId}/relations/rebuild")
    @Operation(summary = "Пересобрать связи между preview-фрагментами запуска")
    public Mono<ResponseEntity<java.util.List<KnowledgeAnalysisFragmentRelationDto>>> rebuildRunRelations(@PathVariable UUID runId) {
        return relationService.rebuildRelations(runId).map(ResponseEntity::ok);
    }

    @PostMapping("/knowledge/decomposition-runs/{runId}/generate-drafts")
    @Operation(summary = "Сгенерировать черновики тест-кейсов из принятых фрагментов")
    public Mono<ResponseEntity<KnowledgeDecompositionDraftGenerationResponse>> generateDrafts(
            @PathVariable UUID runId,
            @RequestBody(required = false) GenerateKnowledgeDecompositionDraftsRequest request) {

        return draftGenerationService.generateDrafts(runId, request).map(ResponseEntity::ok);
    }

    @PostMapping("/knowledge/decomposition-runs/{runId}/retry")
    @Operation(summary = "Повторить preview-декомпозицию на основе настроек исходного запуска")
    public Mono<ResponseEntity<KnowledgeDecompositionPreviewResponse>> retryRun(@PathVariable UUID runId) {
        return previewService.retryPagePreview(runId).map(ResponseEntity::ok);
    }

    @PostMapping("/knowledge/decomposition-runs/{runId}/approve")
    @Operation(summary = "Утвердить завершенный запуск декомпозиции")
    public Mono<ResponseEntity<KnowledgeDecompositionRunDto>> approveRun(@PathVariable UUID runId) {
        return lifecycleService.approveRun(runId).map(ResponseEntity::ok);
    }

    @PostMapping("/knowledge/decomposition-runs/{runId}/cancel")
    @Operation(summary = "Отменить активный запуск декомпозиции")
    public Mono<ResponseEntity<KnowledgeDecompositionRunDto>> cancelRun(@PathVariable UUID runId) {
        return lifecycleService.cancelRun(runId).map(ResponseEntity::ok);
    }

    @PostMapping("/knowledge/decomposition-runs/{runId}/persist-preview")
    @Operation(summary = "Сохранить утвержденные фрагменты предпросмотра в базу знаний")
    public Mono<ResponseEntity<KnowledgeDecompositionRunDto>> persistPreview(@PathVariable UUID runId) {
        return lifecycleService.persistPreview(runId).map(ResponseEntity::ok);
    }

    private Set<String> finalEventStages() {
        return Set.of(
                "PREVIEW_READY",
                "PREVIEW_FAILED",
                "PERSIST_COMPLETED",
                "PERSIST_FAILED",
                "RUN_CANCELLED",
                "DRAFT_GENERATION_COMPLETED"
        );
    }

    @GetMapping("/files/{fileId}/decomposition-runs/latest")
    @Operation(summary = "Получить последний запуск декомпозиции для файла")
    public Mono<ResponseEntity<KnowledgeDecompositionRunDto>> getLatestRun(
            @PathVariable UUID fileId) {

        return service.getLatestRun(fileId).map(ResponseEntity::ok);
    }

    @GetMapping("/knowledge-base/{pageId}/decomposition-runs/latest")
    @Operation(summary = "Получить последний запуск декомпозиции для страницы базы знаний")
    public Mono<ResponseEntity<KnowledgeDecompositionRunDto>> getLatestPageRun(
            @PathVariable UUID pageId) {

        return service.getLatestPageRun(pageId).map(ResponseEntity::ok);
    }
}
