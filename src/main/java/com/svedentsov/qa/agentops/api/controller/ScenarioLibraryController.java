package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackageCopyRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackagePublicationScheduleRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackagePublishRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackageReleaseCommentRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackageReviewerDecisionRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioLibrarySavedViewRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackageBulkActionRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackageRunRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackageStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioQualityPolicyUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageBulkActionResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioLibraryResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse;
import com.svedentsov.qa.agentops.api.dto.response.SupportQualityRunStartResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.ScenarioPackageReleaseReadinessService;
import com.svedentsov.qa.agentops.application.service.ScenarioLibraryService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/scenario-library")
@RequiredArgsConstructor
@Tag(name = "AgentOps: библиотека сценариев", description = "Каталог пакетов сценариев, аналитика и действия жизненного цикла")
public class ScenarioLibraryController {

    private final ScenarioLibraryService scenarioLibraryService;
    private final ScenarioPackageReleaseReadinessService releaseReadinessService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping
    @Operation(summary = "Получить страницу каталога библиотеки сценариев")
    public Mono<ResponseEntity<ScenarioLibraryResponse>> getLibrary(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) String environment,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String agentLevel,
            @RequestParam(required = false) String agentType,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String checkType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String owner,
            @RequestParam(required = false) Boolean attentionRequired,
            @RequestParam(required = false) UUID selectedPackageId,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String direction,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(scenarioLibraryService.getLibrary(
                        projectId,
                        modelVersionId,
                        environment,
                        query,
                        agentLevel,
                        agentType,
                        domain,
                        checkType,
                        status,
                        owner,
                        attentionRequired,
                        selectedPackageId,
                        sort,
                        direction,
                        page,
                        pageSize
                ))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping("/packages/{packageId}")
    @Operation(summary = "Получить детальную панель пакета сценариев")
    public Mono<ResponseEntity<ScenarioLibraryResponse.PackageDetailDto>> getPackageDetail(
            @PathVariable UUID packageId,
            @RequestParam(required = false) UUID projectId
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(scenarioLibraryService.getPackageDetail(packageId, projectId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }

    @PostMapping("/packages/{packageId}/runs")
    @Operation(summary = "Запустить проверку качества поддержки для пакета сценариев")
    public Mono<ResponseEntity<SupportQualityRunStartResponse>> runPackage(
            @PathVariable UUID packageId,
            @RequestBody(required = false) ScenarioPackageRunRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(scenarioLibraryService.runPackage(packageId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/packages/{packageId}/copy")
    @Operation(summary = "Скопировать пакет сценариев в черновик")
    public Mono<ResponseEntity<ScenarioLibraryResponse.PackageDetailDto>> copyPackage(
            @PathVariable UUID packageId,
            @RequestBody(required = false) ScenarioPackageCopyRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(scenarioLibraryService.copyPackage(packageId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PatchMapping("/packages/{packageId}/status")
    @Operation(summary = "Обновить жизненный цикл или статус утверждения пакета сценариев")
    public Mono<ResponseEntity<ScenarioLibraryResponse.PackageDetailDto>> updateStatus(
            @PathVariable UUID packageId,
            @RequestBody(required = false) ScenarioPackageStatusUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(scenarioLibraryService.updateStatus(packageId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/packages/{packageId}/approval-request")
    @Operation(summary = "Запросить новое утверждение QA для пакета сценариев")
    public Mono<ResponseEntity<ScenarioLibraryResponse.PackageDetailDto>> requestApproval(
            @PathVariable UUID packageId,
            @RequestBody(required = false) ScenarioPackageStatusUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(scenarioLibraryService.requestApproval(packageId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping("/packages/{packageId}/release-readiness")
    @Operation(summary = "Получить экран готовности пакета сценариев к публикации")
    public Mono<ResponseEntity<ScenarioPackageReleaseReadinessResponse>> getReleaseReadiness(
            @PathVariable UUID packageId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String targetEnvironment
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(Mono.defer(() -> releaseReadinessService.getReadiness(packageId, projectId, targetEnvironment)))
                .map(ResponseEntity::ok)
                .switchIfEmpty(Mono.just(ResponseEntity.notFound().build()))
                .onErrorResume(AccessDeniedException.class, error -> Mono.just(ResponseEntity.status(403).build()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/packages/{packageId}/release-readiness/checks/run")
    @Operation(summary = "Запустить проверки готовности пакета к публикации")
    public Mono<ResponseEntity<ScenarioPackageReleaseReadinessResponse>> runReleaseChecks(
            @PathVariable UUID packageId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String targetEnvironment,
            @RequestParam(required = false) String actor
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> releaseReadinessService.runChecks(packageId, projectId, targetEnvironment, actor)))
                .map(ResponseEntity::ok)
                .onErrorResume(AccessDeniedException.class, error -> Mono.just(ResponseEntity.status(403).build()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/packages/{packageId}/release-readiness/comments")
    @Operation(summary = "Добавить комментарий к согласованию публикации")
    public Mono<ResponseEntity<ScenarioPackageReleaseReadinessResponse>> addReleaseComment(
            @PathVariable UUID packageId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String targetEnvironment,
            @RequestBody(required = false) ScenarioPackageReleaseCommentRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> releaseReadinessService.addComment(packageId, projectId, targetEnvironment, request)))
                .map(ResponseEntity::ok)
                .onErrorResume(AccessDeniedException.class, error -> Mono.just(ResponseEntity.status(403).build()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/packages/{packageId}/release-readiness/reviewers/{roleCode}/decision")
    @Operation(summary = "Зафиксировать решение ревьюера по публикации")
    public Mono<ResponseEntity<ScenarioPackageReleaseReadinessResponse>> decideReleaseReviewer(
            @PathVariable UUID packageId,
            @PathVariable String roleCode,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String targetEnvironment,
            @RequestBody(required = false) ScenarioPackageReviewerDecisionRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> releaseReadinessService.decideReviewer(packageId, projectId, targetEnvironment, roleCode, request)))
                .map(ResponseEntity::ok)
                .onErrorResume(AccessDeniedException.class, error -> Mono.just(ResponseEntity.status(403).build()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()))
                .onErrorResume(IllegalStateException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/packages/{packageId}/publish")
    @Operation(summary = "Опубликовать пакет сценариев после прохождения ворот релиза")
    public Mono<ResponseEntity<ScenarioPackageReleaseReadinessResponse>> publishPackage(
            @PathVariable UUID packageId,
            @RequestParam(required = false) UUID projectId,
            @RequestBody(required = false) ScenarioPackagePublishRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_PUBLISH")
                .then(Mono.defer(() -> releaseReadinessService.publish(packageId, projectId, request)))
                .map(ResponseEntity::ok)
                .onErrorResume(AccessDeniedException.class, error -> Mono.just(ResponseEntity.status(403).build()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()))
                .onErrorResume(IllegalStateException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/packages/{packageId}/publication-schedule")
    @Operation(summary = "Запланировать публикацию пакета сценариев")
    public Mono<ResponseEntity<ScenarioPackageReleaseReadinessResponse>> schedulePublication(
            @PathVariable UUID packageId,
            @RequestParam(required = false) UUID projectId,
            @RequestBody(required = false) ScenarioPackagePublicationScheduleRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_PUBLISH")
                .then(Mono.defer(() -> releaseReadinessService.schedulePublication(packageId, projectId, request)))
                .map(ResponseEntity::ok)
                .onErrorResume(AccessDeniedException.class, error -> Mono.just(ResponseEntity.status(403).build()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()))
                .onErrorResume(IllegalStateException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/packages/{packageId}/rollback-test")
    @Operation(summary = "Запустить тест отката пакета сценариев")
    public Mono<ResponseEntity<ScenarioPackageReleaseReadinessResponse>> runRollbackTest(
            @PathVariable UUID packageId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String targetEnvironment,
            @RequestParam(required = false) String actor
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> releaseReadinessService.runRollbackTest(packageId, projectId, targetEnvironment, actor)))
                .map(ResponseEntity::ok)
                .onErrorResume(AccessDeniedException.class, error -> Mono.just(ResponseEntity.status(403).build()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/packages/{packageId}/approval-reminders")
    @Operation(summary = "Отправить напоминания согласующим")
    public Mono<ResponseEntity<ScenarioPackageReleaseReadinessResponse>> sendApprovalReminders(
            @PathVariable UUID packageId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String targetEnvironment,
            @RequestParam(required = false) String actor
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> releaseReadinessService.sendApprovalReminders(packageId, projectId, targetEnvironment, actor)))
                .map(ResponseEntity::ok)
                .onErrorResume(AccessDeniedException.class, error -> Mono.just(ResponseEntity.status(403).build()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/packages/{packageId}/approve")
    @Operation(summary = "Утвердить пакет сценариев")
    public Mono<ResponseEntity<ScenarioLibraryResponse.PackageDetailDto>> approve(
            @PathVariable UUID packageId,
            @RequestBody(required = false) ScenarioPackageStatusUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_PUBLISH")
                .then(scenarioLibraryService.approve(packageId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PatchMapping("/packages/{packageId}/quality-policy")
    @Operation(summary = "Обновить пороги качества пакета сценариев")
    public Mono<ResponseEntity<ScenarioLibraryResponse.PackageDetailDto>> updateQualityPolicy(
            @PathVariable UUID packageId,
            @RequestBody(required = false) ScenarioQualityPolicyUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(scenarioLibraryService.updateQualityPolicy(packageId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/saved-views")
    @Operation(summary = "Сохранить представление фильтров библиотеки сценариев")
    public Mono<ResponseEntity<ScenarioLibraryResponse.SavedViewDto>> saveView(
            @RequestBody(required = false) ScenarioLibrarySavedViewRequest request
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(scenarioLibraryService.saveView(request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @DeleteMapping("/saved-views/{viewId}")
    @Operation(summary = "Удалить сохраненное представление фильтров")
    public Mono<ResponseEntity<Void>> deleteView(
            @PathVariable UUID viewId,
            @RequestParam(required = false) String actor
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(scenarioLibraryService.deleteView(viewId, actor))
                .thenReturn(ResponseEntity.noContent().<Void>build())
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }

    @PatchMapping("/packages/bulk")
    @Operation(summary = "Выполнить массовое действие над пакетами сценариев")
    public Mono<ResponseEntity<ScenarioPackageBulkActionResponse>> applyBulkAction(
            @RequestBody(required = false) ScenarioPackageBulkActionRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(scenarioLibraryService.applyBulkAction(request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
