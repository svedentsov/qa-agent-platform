package com.example.ragollama.tms.api.controller;

import com.example.ragollama.tms.api.dto.FavoriteDto.FavoriteResponse;
import com.example.ragollama.tms.api.dto.SavedFilterDto.SavedFilterRequest;
import com.example.ragollama.tms.api.dto.SavedFilterDto.SavedFilterResponse;
import com.example.ragollama.tms.api.dto.LabelDto.LabelRequest;
import com.example.ragollama.tms.api.dto.LabelDto.LabelResponse;
import com.example.ragollama.tms.api.dto.BulkOperationDto.BulkOperationRequest;
import com.example.ragollama.tms.api.dto.BulkOperationDto.BulkOperationResponse;
import com.example.ragollama.tms.api.dto.CloneDto.CloneRequest;
import com.example.ragollama.tms.api.dto.CloneDto.CloneResponse;
import com.example.ragollama.tms.api.dto.QuickEditDto.QuickEditRequest;
import com.example.ragollama.tms.api.dto.QuickEditDto.QuickEditResponse;
import com.example.ragollama.tms.api.dto.AnalyticsDto.ProjectAnalyticsResponse;
import com.example.ragollama.tms.api.dto.AnalyticsDto.DashboardResponse;
import com.example.ragollama.tms.application.service.BulkOperationService;
import com.example.ragollama.tms.application.service.CloneService;
import com.example.ragollama.tms.application.service.FavoriteService;
import com.example.ragollama.tms.application.service.FilterService;
import com.example.ragollama.tms.application.service.LabelService;
import com.example.ragollama.tms.application.service.TestCaseAnalyticsService;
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
 * REST контроллер для расширенного функционала тест-кейсов.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms")
@RequiredArgsConstructor
@Tag(name = "Test Case Extended", description = "Расширенный API для управления тест-кейсами")
public class TestCaseExtendedController {

    private final FavoriteService favoriteService;
    private final FilterService filterService;
    private final LabelService labelService;
    private final BulkOperationService bulkOperationService;
    private final TestCaseAnalyticsService analyticsService;
    private final CloneService cloneService;

    // ==================== Favorites ====================

    @PostMapping("/{testCaseId}/favorites")
    @Operation(summary = "Добавить тест-кейс в избранное")
    public Mono<ResponseEntity<FavoriteResponse>> addToFavorites(
            @PathVariable UUID testCaseId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return favoriteService.addToFavorites(testCaseId, userName)
                .map(ResponseEntity::ok);
    }

    @DeleteMapping("/{testCaseId}/favorites")
    @Operation(summary = "Удалить тест-кейс из избранного")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> removeFromFavorites(
            @PathVariable UUID testCaseId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return favoriteService.removeFromFavorites(testCaseId, userName);
    }

    @GetMapping("/favorites")
    @Operation(summary = "Получить избранные тест-кейсы пользователя")
    public Flux<FavoriteResponse> getUserFavorites(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return favoriteService.getUserFavorites(userName);
    }

    @GetMapping("/projects/{projectId}/favorites")
    @Operation(summary = "Получить избранные тест-кейсы пользователя в проекте")
    public Flux<FavoriteResponse> getUserFavoritesInProject(
            @PathVariable UUID projectId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return favoriteService.getUserFavoritesInProject(projectId, userName);
    }

    @GetMapping("/{testCaseId}/favorites/check")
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
    public Mono<ResponseEntity<SavedFilterResponse>> saveFilter(
            @Valid @RequestBody SavedFilterRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return filterService.saveFilter(request, userName)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @GetMapping("/filters")
    @Operation(summary = "Получить сохранённые фильтры пользователя")
    public Flux<SavedFilterResponse> getUserFilters(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return filterService.getAvailableFilters(null, userName);
    }

    @GetMapping("/projects/{projectId}/filters")
    @Operation(summary = "Получить фильтры проекта")
    public Flux<SavedFilterResponse> getProjectFilters(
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
    public Mono<ResponseEntity<LabelResponse>> createLabel(
            @PathVariable UUID projectId,
            @Valid @RequestBody LabelRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return labelService.createLabel(projectId, request, userName)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @GetMapping("/projects/{projectId}/labels")
    @Operation(summary = "Получить лейблы проекта")
    public Flux<LabelResponse> getProjectLabels(@PathVariable UUID projectId) {
        return labelService.getProjectLabels(projectId);
    }

    @PutMapping("/labels/{labelId}")
    @Operation(summary = "Обновить лейбл")
    public Mono<ResponseEntity<LabelResponse>> updateLabel(
            @PathVariable UUID labelId,
            @Valid @RequestBody LabelRequest request) {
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
    public Mono<ResponseEntity<BulkOperationResponse>> executeBulkOperation(
            @PathVariable UUID projectId,
            @Valid @RequestBody BulkOperationRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        log.info("Bulk operation {} on {} test cases by {}",
                request.operationType(), request.targetIds().size(), userName);
        return bulkOperationService.executeBulkOperation(projectId, request, userName)
                .map(response -> ResponseEntity.status(HttpStatus.ACCEPTED).body(response));
    }

    @GetMapping("/bulk/{operationId}")
    @Operation(summary = "Получить статус операции")
    public Mono<ResponseEntity<BulkOperationResponse>> getOperationStatus(@PathVariable UUID operationId) {
        return bulkOperationService.getOperationStatus(operationId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @GetMapping("/projects/{projectId}/bulk/history")
    @Operation(summary = "Получить историю массовых операций")
    public Flux<BulkOperationResponse> getOperationHistory(@PathVariable UUID projectId) {
        return bulkOperationService.getOperationHistory(projectId);
    }

    // ==================== Clone ====================

    @PostMapping("/clone")
    @Operation(summary = "Клонировать тест-кейс")
    public Mono<ResponseEntity<CloneResponse>> cloneTestCase(
            @Valid @RequestBody CloneRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        log.info("Cloning test case {} by {}", request.sourceTestCaseId(), userName);
        return cloneService.cloneTestCase(request, userName)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    // ==================== Quick Edit ====================

    @PatchMapping("/quick-edit")
    @Operation(summary = "Быстрое редактирование поля тест-кейса")
    public Mono<ResponseEntity<QuickEditResponse>> quickEdit(
            @Valid @RequestBody QuickEditRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return cloneService.quickEdit(request, userName)
                .map(ResponseEntity::ok);
    }

    // ==================== Analytics ====================

    @GetMapping("/projects/{projectId}/analytics")
    @Operation(summary = "Получить аналитику проекта")
    public Mono<ResponseEntity<ProjectAnalyticsResponse>> getProjectAnalytics(@PathVariable UUID projectId) {
        return analyticsService.getProjectAnalytics(projectId)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/projects/{projectId}/dashboard")
    @Operation(summary = "Получить данные для дашборда")
    public Mono<ResponseEntity<DashboardResponse>> getDashboardData(
            @PathVariable UUID projectId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return analyticsService.getDashboard(projectId, userName)
                .map(ResponseEntity::ok);
    }
}
