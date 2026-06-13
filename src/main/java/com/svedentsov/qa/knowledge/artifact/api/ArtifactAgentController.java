package com.svedentsov.qa.knowledge.artifact.api;

import com.svedentsov.qa.knowledge.artifact.dto.AgentTemplateDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactAgentReadinessReportDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactAgentFeatureFlagDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactBatchQualityReportDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactCitationDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactDecompositionBatchDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactDiffDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactContractDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactGoldenDatasetDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactGoldenEvaluationDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactPublishedPageDiffDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactReviewDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRevisionDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactReviewRequest;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunComparisonDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunEventDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunInspectorDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunPreviewRequest;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunPreviewResponse;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactSkillDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactSkillVersionDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactSkillVersionChangeReportDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactValidatorDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactWorkerSettingsDto;
import com.svedentsov.qa.knowledge.artifact.dto.CreateAgentTemplateRequest;
import com.svedentsov.qa.knowledge.artifact.dto.PublishArtifactRequest;
import com.svedentsov.qa.knowledge.artifact.dto.StartArtifactDecompositionBatchRequest;
import com.svedentsov.qa.knowledge.artifact.dto.UpdateArtifactDraftRequest;
import com.svedentsov.qa.knowledge.artifact.dto.UpdateArtifactAgentFeatureFlagRequest;
import com.svedentsov.qa.knowledge.artifact.dto.UpsertArtifactSkillRequest;
import com.svedentsov.qa.knowledge.artifact.dto.UpsertArtifactValidatorRequest;
import com.svedentsov.qa.knowledge.artifact.service.ArtifactAgentCatalogService;
import com.svedentsov.qa.knowledge.artifact.service.ArtifactAgentRolloutService;
import com.svedentsov.qa.knowledge.artifact.service.ArtifactBatchQualityReportService;
import com.svedentsov.qa.knowledge.artifact.service.ArtifactDecompositionBatchService;
import com.svedentsov.qa.knowledge.artifact.service.ArtifactEvaluationService;
import com.svedentsov.qa.knowledge.artifact.service.ArtifactGoldenEvaluationService;
import com.svedentsov.qa.knowledge.artifact.service.ArtifactLifecycleService;
import com.svedentsov.qa.knowledge.artifact.service.ArtifactRevisionService;
import com.svedentsov.qa.knowledge.artifact.service.ArtifactRunInspectorService;
import com.svedentsov.qa.knowledge.artifact.service.ArtifactRunOrchestratorService;
import com.svedentsov.qa.knowledge.artifact.service.ArtifactRunPreviewService;
import com.svedentsov.qa.knowledge.artifact.service.ArtifactRunWorkerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/knowledge/artifact-agent")
@RequiredArgsConstructor
@Tag(name = "Артефактные агенты базы знаний", description = "Настраиваемые агенты для создания управляемых артефактов базы знаний")
public class ArtifactAgentController {

    private final ArtifactAgentCatalogService catalogService;
    private final ArtifactRunOrchestratorService orchestratorService;
    private final ArtifactRunPreviewService previewService;
    private final ArtifactLifecycleService lifecycleService;
    private final ArtifactRevisionService revisionService;
    private final ArtifactAgentRolloutService rolloutService;
    private final ArtifactEvaluationService evaluationService;
    private final ArtifactGoldenEvaluationService goldenEvaluationService;
    private final ArtifactRunInspectorService runInspectorService;
    private final ArtifactDecompositionBatchService decompositionBatchService;
    private final ArtifactBatchQualityReportService batchQualityReportService;
    private final ArtifactRunWorkerService workerService;

    @GetMapping("/templates")
    @Operation(summary = "Получить включенные шаблоны артефактных агентов")
    public Flux<AgentTemplateDto> listTemplates() {
        return catalogService.listTemplates();
    }

    @GetMapping("/templates/{templateId}")
    @Operation(summary = "Получить шаблон артефактного агента")
    public Mono<ResponseEntity<AgentTemplateDto>> getTemplate(@PathVariable UUID templateId) {
        return catalogService.getTemplate(templateId).map(ResponseEntity::ok);
    }

    @PostMapping("/templates")
    @Operation(summary = "Создать шаблон артефактного агента")
    public Mono<ResponseEntity<AgentTemplateDto>> createTemplate(@RequestBody CreateAgentTemplateRequest request) {
        return catalogService.createTemplate(request).map(ResponseEntity::ok);
    }

    @PutMapping("/templates/{templateId}")
    @Operation(summary = "Обновить шаблон артефактного агента")
    public Mono<ResponseEntity<AgentTemplateDto>> updateTemplate(
            @PathVariable UUID templateId,
            @RequestBody CreateAgentTemplateRequest request) {

        return catalogService.updateTemplate(templateId, request).map(ResponseEntity::ok);
    }

    @PatchMapping("/templates/{templateId}")
    @Operation(summary = "Частично обновить шаблон артефактного агента")
    public Mono<ResponseEntity<AgentTemplateDto>> patchTemplate(
            @PathVariable UUID templateId,
            @RequestBody CreateAgentTemplateRequest request) {

        return catalogService.updateTemplate(templateId, request).map(ResponseEntity::ok);
    }

    @GetMapping("/contracts")
    @Operation(summary = "Получить активные контракты артефактов")
    public Flux<ArtifactContractDto> listContracts() {
        return catalogService.listContracts();
    }

    @GetMapping("/readiness")
    @Operation(summary = "Get artifact-agent readiness and schema coverage")
    public Mono<ResponseEntity<ArtifactAgentReadinessReportDto>> readiness() {
        return catalogService.readinessReport().map(ResponseEntity::ok);
    }

    @GetMapping("/golden-datasets")
    @Operation(summary = "List artifact-agent golden datasets")
    public Flux<ArtifactGoldenDatasetDto> listGoldenDatasets() {
        return goldenEvaluationService.listDatasets();
    }

    @GetMapping("/feature-flags")
    @Operation(summary = "Получить feature flags выкладки артефактных агентов")
    public Flux<ArtifactAgentFeatureFlagDto> listFeatureFlags() {
        return rolloutService.listFeatureFlags();
    }

    @PutMapping("/feature-flags/{key}")
    @Operation(summary = "Обновить feature flag выкладки артефактных агентов")
    public Mono<ResponseEntity<ArtifactAgentFeatureFlagDto>> updateFeatureFlag(
            @PathVariable String key,
            @RequestBody UpdateArtifactAgentFeatureFlagRequest request) {

        return rolloutService.updateFeatureFlag(key, request).map(ResponseEntity::ok);
    }

    @GetMapping("/skills")
    @Operation(summary = "Получить активные навыки артефактов")
    public Flux<ArtifactSkillDto> listSkills() {
        return catalogService.listSkills();
    }

    @GetMapping("/skills/{skillId}/versions")
    @Operation(summary = "Получить версии навыка артефакта")
    public Flux<ArtifactSkillVersionDto> listSkillVersions(@PathVariable UUID skillId) {
        return catalogService.listSkillVersions(skillId);
    }

    @GetMapping("/skills/{skillId}/versions/report")
    @Operation(summary = "Сравнить версии навыка и получить отчет об изменениях")
    public Mono<ResponseEntity<ArtifactSkillVersionChangeReportDto>> skillVersionReport(
            @PathVariable UUID skillId,
            @RequestParam(required = false) String fromVersion,
            @RequestParam(required = false) String toVersion) {

        return evaluationService.skillVersionReport(skillId, fromVersion, toVersion).map(ResponseEntity::ok);
    }

    @PostMapping("/skills")
    @Operation(summary = "Создать навык артефакта")
    public Mono<ResponseEntity<ArtifactSkillDto>> createSkill(@RequestBody UpsertArtifactSkillRequest request) {
        return catalogService.createSkill(request).map(ResponseEntity::ok);
    }

    @PutMapping("/skills/{skillId}")
    @Operation(summary = "Обновить навык артефакта")
    public Mono<ResponseEntity<ArtifactSkillDto>> updateSkill(
            @PathVariable UUID skillId,
            @RequestBody UpsertArtifactSkillRequest request) {

        return catalogService.updateSkill(skillId, request).map(ResponseEntity::ok);
    }

    @DeleteMapping("/skills/{skillId}")
    @Operation(summary = "Отключить навык артефакта")
    public Mono<ResponseEntity<Void>> disableSkill(@PathVariable UUID skillId) {
        return catalogService.disableSkill(skillId).thenReturn(ResponseEntity.noContent().build());
    }

    @GetMapping("/validators")
    @Operation(summary = "Получить активные проверки артефактов")
    public Flux<ArtifactValidatorDto> listValidators() {
        return catalogService.listValidators();
    }

    @PostMapping("/validators")
    @Operation(summary = "Создать проверку артефакта")
    public Mono<ResponseEntity<ArtifactValidatorDto>> createValidator(@RequestBody UpsertArtifactValidatorRequest request) {
        return catalogService.createValidator(request).map(ResponseEntity::ok);
    }

    @PutMapping("/validators/{validatorId}")
    @Operation(summary = "Обновить проверку артефакта")
    public Mono<ResponseEntity<ArtifactValidatorDto>> updateValidator(
            @PathVariable UUID validatorId,
            @RequestBody UpsertArtifactValidatorRequest request) {

        return catalogService.updateValidator(validatorId, request).map(ResponseEntity::ok);
    }

    @DeleteMapping("/validators/{validatorId}")
    @Operation(summary = "Отключить проверку артефакта")
    public Mono<ResponseEntity<Void>> disableValidator(@PathVariable UUID validatorId) {
        return catalogService.disableValidator(validatorId).thenReturn(ResponseEntity.noContent().build());
    }

    @PostMapping("/templates/{templateId}/runs/preview")
    @Operation(summary = "Создать предпросмотр артефакта из выбранных источников знаний")
    public Mono<ResponseEntity<ArtifactRunPreviewResponse>> preview(
            @PathVariable UUID templateId,
            @RequestBody ArtifactRunPreviewRequest request) {

        return orchestratorService.preview(templateId, request).map(ResponseEntity::ok);
    }

    @PostMapping("/templates/{templateId}/runs/queue")
    @Operation(summary = "Поставить предпросмотр артефакта в очередь для фоновой обработки")
    public Mono<ResponseEntity<ArtifactRunDto>> enqueuePreview(
            @PathVariable UUID templateId,
            @RequestBody ArtifactRunPreviewRequest request) {

        return orchestratorService.enqueuePreview(templateId, request).map(ResponseEntity::ok);
    }

    @PostMapping("/decomposition-batches")
    @Operation(summary = "Start artifact decomposition batch")
    public Mono<ResponseEntity<ArtifactDecompositionBatchDto>> startDecompositionBatch(
            @RequestBody StartArtifactDecompositionBatchRequest request) {

        return decompositionBatchService.startBatch(request).map(ResponseEntity::ok);
    }

    @GetMapping("/decomposition-batches")
    @Operation(summary = "List artifact decomposition batches")
    public Flux<ArtifactDecompositionBatchDto> listDecompositionBatches(
            @RequestParam(required = false) UUID sourcePageId,
            @RequestParam(defaultValue = "10") int limit) {

        return decompositionBatchService.listBatches(sourcePageId, limit);
    }

    @GetMapping("/decomposition-batches/{batchId}")
    @Operation(summary = "Get artifact decomposition batch")
    public Mono<ResponseEntity<ArtifactDecompositionBatchDto>> getDecompositionBatch(@PathVariable UUID batchId) {
        return decompositionBatchService.getBatch(batchId).map(ResponseEntity::ok);
    }

    @GetMapping("/decomposition-batches/{batchId}/quality-report")
    @Operation(summary = "Get artifact decomposition batch quality report")
    public Mono<ResponseEntity<ArtifactBatchQualityReportDto>> getDecompositionBatchQualityReport(@PathVariable UUID batchId) {
        return batchQualityReportService.report(batchId).map(ResponseEntity::ok);
    }

    @GetMapping("/worker-settings")
    @Operation(summary = "Get artifact worker effective settings")
    public Mono<ResponseEntity<ArtifactWorkerSettingsDto>> getWorkerSettings() {
        return workerService.settings().map(ResponseEntity::ok);
    }

    @PostMapping("/decomposition-batches/{batchId}/cancel")
    @Operation(summary = "Cancel artifact decomposition batch")
    public Mono<ResponseEntity<ArtifactDecompositionBatchDto>> cancelDecompositionBatch(@PathVariable UUID batchId) {
        return decompositionBatchService.cancelBatch(batchId).map(ResponseEntity::ok);
    }

    @PostMapping("/decomposition-batches/{batchId}/resume")
    @Operation(summary = "Resume failed or cancelled artifact decomposition batch items")
    public Mono<ResponseEntity<ArtifactDecompositionBatchDto>> resumeDecompositionBatch(@PathVariable UUID batchId) {
        return decompositionBatchService.resumeBatch(batchId).map(ResponseEntity::ok);
    }

    @PostMapping("/decomposition-batches/{batchId}/retry-failed")
    @Operation(summary = "Retry failed artifact decomposition batch items")
    public Mono<ResponseEntity<ArtifactDecompositionBatchDto>> retryFailedDecompositionBatch(@PathVariable UUID batchId) {
        return decompositionBatchService.retryFailedBatch(batchId).map(ResponseEntity::ok);
    }

    @GetMapping("/runs/{runId}/preview")
    @Operation(summary = "Получить предпросмотр артефакта с проверками, ссылками и таймлайном")
    public Mono<ResponseEntity<ArtifactRunPreviewResponse>> getPreview(@PathVariable UUID runId) {
        return previewService.getPreview(runId).map(ResponseEntity::ok);
    }

    @GetMapping("/runs")
    @Operation(summary = "Получить последние запуски артефактного агента")
    public Flux<ArtifactRunDto> listRuns(
            @RequestParam(required = false) UUID templateId,
            @RequestParam(defaultValue = "30") int limit) {

        return previewService.listRuns(templateId, limit);
    }

    @GetMapping("/runs/{runId}")
    @Operation(summary = "Получить запуск артефактного агента")
    public Mono<ResponseEntity<ArtifactRunDto>> getRun(@PathVariable UUID runId) {
        return previewService.getRun(runId).map(ResponseEntity::ok);
    }

    @GetMapping("/runs/{runId}/inspector")
    @Operation(summary = "Inspect artifact-agent run trace, snapshots and diagnostics")
    public Mono<ResponseEntity<ArtifactRunInspectorDto>> inspectRun(@PathVariable UUID runId) {
        return runInspectorService.inspect(runId).map(ResponseEntity::ok);
    }

    @GetMapping("/runs/compare")
    @Operation(summary = "Сравнить два запуска артефактного агента")
    public Mono<ResponseEntity<ArtifactRunComparisonDto>> compareRuns(
            @RequestParam UUID fromRunId,
            @RequestParam UUID toRunId) {

        return evaluationService.compareRuns(fromRunId, toRunId).map(ResponseEntity::ok);
    }

    @PostMapping("/runs/{runId}/golden-evaluation")
    @Operation(summary = "Evaluate an artifact-agent run against a golden dataset")
    public Mono<ResponseEntity<ArtifactGoldenEvaluationDto>> evaluateGoldenRun(
            @PathVariable UUID runId,
            @RequestParam(required = false) String datasetId) {

        return goldenEvaluationService.evaluateRun(runId, datasetId).map(ResponseEntity::ok);
    }

    @GetMapping("/runs/{runId}/events")
    @Operation(summary = "Получить события запуска артефактного агента")
    public Flux<ArtifactRunEventDto> getRunEvents(@PathVariable UUID runId) {
        return previewService.getRunEvents(runId);
    }

    @PostMapping("/runs/{runId}/retry")
    @Operation(summary = "Повторить запуск с тем же источником и выбранными навыками/проверками")
    public Mono<ResponseEntity<ArtifactRunPreviewResponse>> retry(@PathVariable UUID runId) {
        return orchestratorService.retry(runId).map(ResponseEntity::ok);
    }

    @PostMapping("/runs/{runId}/resume")
    @Operation(summary = "Продолжить упавший или отмененный запуск артефактного агента без создания нового run")
    public Mono<ResponseEntity<ArtifactRunDto>> resume(@PathVariable UUID runId) {
        return orchestratorService.resume(runId).map(ResponseEntity::ok);
    }

    @PostMapping("/runs/{runId}/cancel-run")
    @Operation(summary = "Отменить фоновый запуск артефактного агента до появления артефакта")
    public Mono<ResponseEntity<ArtifactRunDto>> cancelRun(@PathVariable UUID runId) {
        return orchestratorService.cancelRun(runId).map(ResponseEntity::ok);
    }

    @PostMapping("/runs/{runId}/validate")
    @Operation(summary = "Повторно запустить проверки артефакта")
    public Mono<ResponseEntity<ArtifactRunPreviewResponse>> validate(@PathVariable UUID runId) {
        return previewService.validateRun(runId).map(ResponseEntity::ok);
    }

    @PostMapping("/runs/{runId}/cancel")
    @Operation(summary = "Отменить запуск артефактного агента")
    public Mono<ResponseEntity<ArtifactRunPreviewResponse>> cancel(@PathVariable UUID runId) {
        return lifecycleService.cancel(runId).map(ResponseEntity::ok);
    }

    @PutMapping("/runs/{runId}/artifact")
    @Operation(summary = "Обновить редактируемый черновик артефакта и повторить проверки")
    public Mono<ResponseEntity<ArtifactRunPreviewResponse>> updateArtifactDraft(
            @PathVariable UUID runId,
            @RequestBody UpdateArtifactDraftRequest request) {

        return lifecycleService.updateDraft(runId, request).map(ResponseEntity::ok);
    }

    @GetMapping("/artifacts/{artifactId}/revisions")
    @Operation(summary = "Получить версии артефакта")
    public Flux<ArtifactRevisionDto> listArtifactRevisions(@PathVariable UUID artifactId) {
        return revisionService.list(artifactId);
    }

    @GetMapping("/artifacts/{artifactId}")
    @Operation(summary = "Получить артефакт")
    public Mono<ResponseEntity<ArtifactDto>> getArtifact(@PathVariable UUID artifactId) {
        return previewService.getArtifact(artifactId).map(ResponseEntity::ok);
    }

    @GetMapping("/artifacts/{artifactId}/citations")
    @Operation(summary = "Получить ссылки артефакта на источники")
    public Flux<ArtifactCitationDto> getArtifactCitations(@PathVariable UUID artifactId) {
        return previewService.getArtifactCitations(artifactId);
    }

    @GetMapping("/artifacts/{artifactId}/diff")
    @Operation(summary = "Сравнить версии артефакта")
    public Mono<ResponseEntity<ArtifactDiffDto>> diffArtifactRevisions(
            @PathVariable UUID artifactId,
            @RequestParam Integer fromRevision,
            @RequestParam Integer toRevision) {

        return revisionService.diff(artifactId, fromRevision, toRevision).map(ResponseEntity::ok);
    }

    @GetMapping("/artifacts/{artifactId}/published-page-diff")
    @Operation(summary = "Сравнить артефакт с опубликованной страницей базы знаний")
    public Mono<ResponseEntity<ArtifactPublishedPageDiffDto>> diffPublishedPage(@PathVariable UUID artifactId) {
        return revisionService.diffPublishedPage(artifactId).map(ResponseEntity::ok);
    }

    @GetMapping("/runs/{runId}/reviews")
    @Operation(summary = "Получить решения ревью артефакта")
    public Flux<ArtifactReviewDto> listReviews(@PathVariable UUID runId) {
        return lifecycleService.listReviews(runId);
    }

    @PostMapping("/runs/{runId}/approve")
    @Operation(summary = "Согласовать предпросмотр артефакта")
    public Mono<ResponseEntity<ArtifactRunPreviewResponse>> approve(
            @PathVariable UUID runId,
            @RequestBody(required = false) ArtifactReviewRequest request) {

        return lifecycleService.approve(runId, request).map(ResponseEntity::ok);
    }

    @PostMapping("/runs/{runId}/request-changes")
    @Operation(summary = "Запросить правки предпросмотра артефакта")
    public Mono<ResponseEntity<ArtifactRunPreviewResponse>> requestChanges(
            @PathVariable UUID runId,
            @RequestBody(required = false) ArtifactReviewRequest request) {

        return lifecycleService.requestChanges(runId, request).map(ResponseEntity::ok);
    }

    @PostMapping("/runs/{runId}/reject")
    @Operation(summary = "Отклонить предпросмотр артефакта")
    public Mono<ResponseEntity<ArtifactRunPreviewResponse>> reject(
            @PathVariable UUID runId,
            @RequestBody(required = false) ArtifactReviewRequest request) {

        return lifecycleService.reject(runId, request).map(ResponseEntity::ok);
    }

    @PostMapping("/runs/{runId}/publish")
    @Operation(summary = "Опубликовать согласованный артефакт как страницу базы знаний")
    public Mono<ResponseEntity<ArtifactRunPreviewResponse>> publish(
            @PathVariable UUID runId,
            @RequestBody(required = false) PublishArtifactRequest request) {

        return lifecycleService.publish(runId, request).map(ResponseEntity::ok);
    }
}
