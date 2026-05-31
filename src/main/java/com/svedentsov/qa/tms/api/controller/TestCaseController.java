package com.svedentsov.qa.tms.api.controller;

import com.svedentsov.qa.agent.dashboard.domain.TokenUsageService;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.tms.api.dto.*;
import com.svedentsov.qa.tms.application.service.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * REST контроллер для управления тест-кейсами.
 * Объединяет CRUD операции, расширенный функционал, аналитику и workflow.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms")
@RequiredArgsConstructor
@Tag(name = "Test Case Management", description = "API для управления тест-кейсами")
public class TestCaseController {

    private final TestCaseCrudService testCaseCrudService;
    private final FavoriteService favoriteService;
    private final FilterService filterService;
    private final LabelService labelService;
    private final BulkOperationService bulkOperationService;
    private final TestCaseImportExportService testCaseImportExportService;
    private final TestCaseAnalyticsService analyticsService;
    private final CloneService cloneService;
    private final WorkflowQueryService workflowQueryService;
    private final TestCaseApprovalService approvalService;
    private final TokenUsageService tokenUsageService;

    // ==================== CRUD Operations ====================

    @PostMapping("/test-cases")
    @Operation(summary = "Создать тест-кейс")
    public Mono<ResponseEntity<TestCaseResponse>> createTestCase(
            @Valid @RequestBody CreateTestCaseRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return testCaseCrudService.createTestCase(request, userName)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @GetMapping("/test-cases/{id}")
    @Operation(summary = "Получить тест-кейс по ID")
    public Mono<ResponseEntity<TestCaseResponse>> getTestCase(
            @PathVariable UUID id) {
        return testCaseCrudService.getTestCase(id)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/test-cases/{id}/exists")
    @Operation(summary = "Проверить существование тест-кейса по ID")
    public Mono<ResponseEntity<Boolean>> testCaseExists(@PathVariable UUID id) {
        return testCaseCrudService.testCaseExists(id)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/projects/{projectId}/test-cases")
    @Operation(summary = "Получить тест-кейсы проекта")
    public Flux<TestCaseResponse> getTestCasesByProject(
            @PathVariable UUID projectId) {
        return testCaseCrudService.getTestCasesByProject(projectId);
    }

    @PostMapping("/projects/{projectId}/test-cases/import")
    @Operation(summary = "Импортировать тест-кейсы проекта из CSV/JSON/XML")
    public Mono<ResponseEntity<ImportTestCasesResponse>> importTestCases(
            @PathVariable UUID projectId,
            @Valid @RequestBody ImportTestCasesRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return testCaseImportExportService.importTestCases(
                        new ImportTestCasesRequest(
                                projectId,
                                request.sourceId(),
                                request.format(),
                                request.content(),
                                request.options()
                        ),
                        userName
                )
                .map(ResponseEntity::ok);
    }

    @GetMapping("/drafts/{draftId}/test-cases")
    @Operation(summary = "Получить тест-кейсы, созданные из черновика")
    public Flux<TestCaseResponse> getTestCasesByDraft(
            @PathVariable UUID draftId) {
        return testCaseCrudService.getTestCasesByDraft(draftId);
    }

    @PutMapping("/test-cases/{id}")
    @Operation(summary = "Обновить тест-кейс")
    public Mono<ResponseEntity<TestCaseResponse>> updateTestCase(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateTestCaseRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return testCaseCrudService.updateTestCase(id, request, userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/test-cases/{id}/review")
    @Operation(summary = "Ревью тест-кейса (финальное одобрение)")
    public Mono<ResponseEntity<TestCaseResponse>> reviewTestCase(
            @PathVariable UUID id,
            @Valid @RequestBody ReviewTestCaseRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return testCaseCrudService.reviewTestCase(id, request, userName)
                .map(ResponseEntity::ok);
    }

    @DeleteMapping("/test-cases/{id}")
    @Operation(summary = "Удалить тест-кейс")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deleteTestCase(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return testCaseCrudService.deleteTestCase(id, userName);
    }

    // ==================== Favorites ====================

    @PostMapping("/test-cases/{testCaseId}/favorites")
    @Operation(summary = "Добавить тест-кейс в избранное")
    public Mono<ResponseEntity<FavoriteDto.FavoriteResponse>> addToFavorites(
            @PathVariable UUID testCaseId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return favoriteService.addToFavorites(testCaseId, userName)
                .map(ResponseEntity::ok);
    }

    @DeleteMapping("/test-cases/{testCaseId}/favorites")
    @Operation(summary = "Удалить тест-кейс из избранного")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> removeFromFavorites(
            @PathVariable UUID testCaseId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return favoriteService.removeFromFavorites(testCaseId, userName);
    }

    @GetMapping("/favorites")
    @Operation(summary = "Получить избранные тест-кейсы пользователя")
    public Flux<FavoriteDto.FavoriteResponse> getUserFavorites(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return favoriteService.getUserFavorites(userName);
    }

    @GetMapping("/projects/{projectId}/favorites")
    @Operation(summary = "Получить избранные тест-кейсы пользователя в проекте")
    public Flux<FavoriteDto.FavoriteResponse> getUserFavoritesInProject(
            @PathVariable UUID projectId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return favoriteService.getUserFavoritesInProject(projectId, userName);
    }

    @GetMapping("/test-cases/{testCaseId}/favorites/check")
    @Operation(summary = "Проверить, добавлен ли тест-кейс в избранное")
    public Mono<ResponseEntity<Boolean>> checkFavorite(
            @PathVariable UUID testCaseId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return favoriteService.isFavorite(testCaseId, userName)
                .map(ResponseEntity::ok);
    }

    // ==================== Saved Filters ====================

    @PostMapping("/filters")
    @Operation(summary = "Сохранить фильтр")
    public Mono<ResponseEntity<SavedFilterDto.SavedFilterResponse>> saveFilter(
            @Valid @RequestBody SavedFilterDto.SavedFilterRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return filterService.saveFilter(request, userName)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @GetMapping("/filters")
    @Operation(summary = "Получить сохранённые фильтры пользователя")
    public Flux<SavedFilterDto.SavedFilterResponse> getUserFilters(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return filterService.getAvailableFilters(null, userName);
    }

    @GetMapping("/projects/{projectId}/filters")
    @Operation(summary = "Получить фильтры проекта")
    public Flux<SavedFilterDto.SavedFilterResponse> getProjectFilters(
            @PathVariable UUID projectId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return filterService.getAvailableFilters(projectId, userName);
    }

    @DeleteMapping("/filters/{filterId}")
    @Operation(summary = "Удалить фильтр")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deleteFilter(
            @PathVariable UUID filterId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return filterService.deleteFilter(filterId, userName);
    }

    // ==================== Labels ====================

    @PostMapping("/projects/{projectId}/labels")
    @Operation(summary = "Создать лейбл")
    public Mono<ResponseEntity<LabelDto.LabelResponse>> createLabel(
            @PathVariable UUID projectId,
            @Valid @RequestBody LabelDto.LabelRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return labelService.createLabel(projectId, request, userName)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @GetMapping("/projects/{projectId}/labels")
    @Operation(summary = "Получить лейблы проекта")
    public Flux<LabelDto.LabelResponse> getProjectLabels
            (@PathVariable UUID projectId) {
        return labelService.getProjectLabels(projectId);
    }

    @PutMapping("/labels/{labelId}")
    @Operation(summary = "Обновить лейбл")
    public Mono<ResponseEntity<LabelDto.LabelResponse>> updateLabel(
            @PathVariable UUID labelId,
            @Valid @RequestBody LabelDto.LabelRequest request) {
        return labelService.updateLabel(labelId, request)
                .map(ResponseEntity::ok);
    }

    @DeleteMapping("/projects/{projectId}/labels/{labelId}")
    @Operation(summary = "Удалить лейбл")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deleteLabel(
            @PathVariable UUID projectId,
            @PathVariable UUID labelId) {
        return labelService.deleteLabel(labelId, projectId);
    }

    // ==================== Bulk Operations ====================

    @PostMapping("/projects/{projectId}/bulk")
    @Operation(summary = "Выполнить массовую операцию")
    public Mono<ResponseEntity<BulkOperationDto.BulkOperationResponse>> executeBulkOperation(
            @PathVariable UUID projectId,
            @Valid @RequestBody BulkOperationDto.BulkOperationRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        log.info("Bulk operation {} on {} test cases by {}",
                request.operationType(), request.targetIds().size(), userName);
        return bulkOperationService.executeBulkOperation(projectId, request, userName)
                .map(response -> ResponseEntity.status(HttpStatus.ACCEPTED).body(response));
    }

    @GetMapping("/bulk/{operationId}")
    @Operation(summary = "Получить статус операции")
    public Mono<ResponseEntity<BulkOperationDto.BulkOperationResponse>> getOperationStatus(
            @PathVariable UUID operationId) {
        return bulkOperationService.getOperationStatus(operationId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @GetMapping("/projects/{projectId}/bulk/history")
    @Operation(summary = "Получить историю массовых операций")
    public Flux<BulkOperationDto.BulkOperationResponse> getOperationHistory(
            @PathVariable UUID projectId) {
        return bulkOperationService.getOperationHistory(projectId);
    }

    // ==================== Clone ====================

    @PostMapping("/clone")
    @Operation(summary = "Клонировать тест-кейс")
    public Mono<ResponseEntity<CloneDto.CloneResponse>> cloneTestCase(
            @Valid @RequestBody CloneDto.CloneRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        log.info("Cloning test case {} by {}", request.sourceTestCaseId(), userName);
        return cloneService.cloneTestCase(request, userName)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    // ==================== Quick Edit ====================

    @PatchMapping("/quick-edit")
    @Operation(summary = "Быстрое редактирование поля тест-кейса")
    public Mono<ResponseEntity<QuickEditDto.QuickEditResponse>> quickEdit(
            @Valid @RequestBody QuickEditDto.QuickEditRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return cloneService.quickEdit(request, userName)
                .map(ResponseEntity::ok);
    }

    // ==================== Analytics ====================

    @GetMapping("/projects/{projectId}/analytics")
    @Operation(summary = "Получить аналитику проекта")
    public Mono<ResponseEntity<AnalyticsDto.ProjectAnalyticsResponse>> getProjectAnalytics(
            @PathVariable UUID projectId) {
        return analyticsService.getProjectAnalytics(projectId)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/projects/{projectId}/dashboard")
    @Operation(summary = "Получить данные для дашборда")
    public Mono<ResponseEntity<AnalyticsDto.DashboardResponse>> getDashboardData(
            @PathVariable UUID projectId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return analyticsService.getDashboard(projectId, userName)
                .map(ResponseEntity::ok);
    }

    // ==================== Workflow ====================

    @GetMapping("/pending-reviews")
    @Operation(summary = "Получить количество ожидающих ревью")
    public Mono<ResponseEntity<Long>> getPendingReviews(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return workflowQueryService.countPendingReviews(userName)
                .map(ResponseEntity::ok);
    }

    // ==================== Project Approvals ====================

    @GetMapping("/projects/{projectId}/approvals/pending")
    @Operation(summary = "Получить ожидающие утверждения для проекта")
    public Flux<PendingApproval> getProjectPendingApprovals(@PathVariable UUID projectId) {
        return approvalService.getPendingApprovalsForProject(projectId);
    }

    // ==================== Token Costs ====================

    @GetMapping("/token-costs")
    @Operation(summary = "Получить стоимость токенов из конфигурации")
    public Mono<ResponseEntity<TokenCostsResponse>> getTokenCosts() {
        return Mono.just(ResponseEntity.ok(new TokenCostsResponse(
                tokenUsageService.getInputCostPer1k(),
                tokenUsageService.getOutputCostPer1k()
        )));
    }

    /**
     * DTO для ответа со стоимостью токенов.
     */
    public record TokenCostsResponse(
            double inputCostPer1k,
            double outputCostPer1k
    ) {
    }
}
