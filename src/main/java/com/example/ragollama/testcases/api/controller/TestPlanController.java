package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.testcases.application.service.TestPlanService;
import com.example.ragollama.testcases.domain.entity.TestPlan;
import com.example.ragollama.testcases.domain.entity.TestPlanItem;
import com.example.ragollama.testcases.domain.model.Priority;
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

import java.util.List;
import java.util.UUID;

/**
 * REST контроллер для управления планами тестирования.
 * Аналог Test Cycles API в Zephyr Scale.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/plans")
@RequiredArgsConstructor
@Tag(name = "Test Plans", description = "API для управления планами тестирования")
public class TestPlanController {

    private final TestPlanService planService;

    // ==================== Plan CRUD ====================

    @PostMapping
    @Operation(summary = "Создать план тестирования")
    public Mono<ResponseEntity<TestPlan>> createPlan(
            @Valid @RequestBody CreatePlanRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        TestPlan plan = TestPlan.builder()
                .projectId(request.projectId())
                .parentPlanId(request.parentPlanId())
                .name(request.name())
                .description(request.description())
                .type(request.type() != null ? request.type() : TestPlan.PlanType.FUNCTIONAL)
                .priority(request.priority() != null ? request.priority() : 0)
                .estimatedDurationMinutes(request.estimatedDurationMinutes())
                .createdBy(userName)
                .build();

        return planService.createPlan(plan)
                .map(created -> ResponseEntity.status(HttpStatus.CREATED).body(created));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить план тестирования по ID")
    public Mono<ResponseEntity<TestPlan>> getPlan(@PathVariable UUID id) {
        return planService.getPlan(id)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/project/{projectId}")
    @Operation(summary = "Получить все планы проекта")
    public Flux<TestPlan> getPlansByProject(@PathVariable UUID projectId) {
        return planService.getPlansByProject(projectId);
    }

    @GetMapping("/project/{projectId}/active")
    @Operation(summary = "Получить активные планы проекта")
    public Flux<TestPlan> getActivePlansByProject(@PathVariable UUID projectId) {
        return planService.getActivePlansByProject(projectId);
    }

    @GetMapping("/{id}/children")
    @Operation(summary = "Получить дочерние планы")
    public Flux<TestPlan> getChildPlans(@PathVariable UUID id) {
        return planService.getChildPlans(id);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Обновить план тестирования")
    public Mono<ResponseEntity<TestPlan>> updatePlan(
            @PathVariable UUID id,
            @Valid @RequestBody UpdatePlanRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        TestPlan updates = new TestPlan();
        updates.setName(request.name());
        updates.setDescription(request.description());
        updates.setType(request.type());
        updates.setStatus(request.status());
        updates.setPriority(request.priority());
        updates.setEstimatedDurationMinutes(request.estimatedDurationMinutes());

        return planService.updatePlan(id, updates, userName)
                .map(ResponseEntity::ok);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Удалить план тестирования")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deletePlan(@PathVariable UUID id) {
        return planService.deletePlan(id);
    }

    @PostMapping("/{id}/archive")
    @Operation(summary = "Архивировать план тестирования")
    public Mono<ResponseEntity<TestPlan>> archivePlan(@PathVariable UUID id) {
        return planService.archivePlan(id)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/{id}/start")
    @Operation(summary = "Начать выполнение плана")
    public Mono<ResponseEntity<TestPlan>> startPlan(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return planService.startPlan(id, userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/{id}/complete")
    @Operation(summary = "Завершить план тестирования")
    public Mono<ResponseEntity<TestPlan>> completePlan(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return planService.completePlan(id, userName)
                .map(ResponseEntity::ok);
    }

    // ==================== Plan Items ====================

    @PostMapping("/{planId}/test-cases")
    @Operation(summary = "Добавить тест-кейс в план")
    public Mono<ResponseEntity<TestPlanItem>> addTestCaseToPlan(
            @PathVariable UUID planId,
            @Valid @RequestBody AddTestCaseRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        return planService.addTestCaseToPlan(planId, request.testCaseId(), userName)
                .map(item -> ResponseEntity.status(HttpStatus.CREATED).body(item));
    }

    @PostMapping("/{planId}/test-cases/bulk")
    @Operation(summary = "Добавить несколько тест-кейсов в план")
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<Void> addTestCasesToPlan(
            @PathVariable UUID planId,
            @Valid @RequestBody AddTestCasesRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        return planService.addTestCasesToPlan(planId, request.testCaseIds(), userName);
    }

    @DeleteMapping("/{planId}/test-cases/{testCaseId}")
    @Operation(summary = "Удалить тест-кейс из плана")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> removeTestCaseFromPlan(
            @PathVariable UUID planId,
            @PathVariable UUID testCaseId) {
        return planService.removeTestCaseFromPlan(planId, testCaseId);
    }

    @GetMapping("/{planId}/items")
    @Operation(summary = "Получить элементы плана")
    public Flux<TestPlanItem> getPlanItems(@PathVariable UUID planId) {
        return planService.getPlanItems(planId);
    }

    @GetMapping("/{planId}/items/enabled")
    @Operation(summary = "Получить включённые элементы плана")
    public Flux<TestPlanItem> getEnabledPlanItems(@PathVariable UUID planId) {
        return planService.getEnabledPlanItems(planId);
    }

    @PutMapping("/{planId}/items/reorder")
    @Operation(summary = "Переупорядочить элементы плана")
    public Mono<Void> reorderPlanItems(
            @PathVariable UUID planId,
            @RequestBody List<UUID> itemIds) {
        return planService.reorderPlanItems(planId, itemIds);
    }

    @PutMapping("/items/{itemId}")
    @Operation(summary = "Обновить элемент плана")
    public Mono<ResponseEntity<TestPlanItem>> updatePlanItem(
            @PathVariable UUID itemId,
            @RequestBody UpdatePlanItemRequest request) {

        TestPlanItem updates = new TestPlanItem();
        updates.setIsEnabled(request.isEnabled());
        updates.setCustomPriority(request.customPriority());
        updates.setNotes(request.notes());

        return planService.updatePlanItem(itemId, updates)
                .map(ResponseEntity::ok);
    }

    // ==================== Bulk Operations ====================

    @PostMapping("/{planId}/items/enable")
    @Operation(summary = "Включить/выключить все элементы плана")
    public Mono<Void> enableAllItems(
            @PathVariable UUID planId,
            @RequestParam boolean enabled) {
        return planService.enableAllItems(planId, enabled);
    }

    @DeleteMapping("/{planId}/items")
    @Operation(summary = "Очистить план")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> clearPlan(@PathVariable UUID planId) {
        return planService.clearPlan(planId);
    }

    @PostMapping("/{planId}/clone")
    @Operation(summary = "Клонировать план")
    public Mono<ResponseEntity<TestPlan>> clonePlan(
            @PathVariable UUID planId,
            @RequestBody ClonePlanRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        return planService.clonePlan(planId, request.newName(), userName)
                .map(cloned -> ResponseEntity.status(HttpStatus.CREATED).body(cloned));
    }

    // ==================== Search ====================

    @GetMapping("/project/{projectId}/search")
    @Operation(summary = "Поиск планов")
    public Flux<TestPlan> searchPlans(
            @PathVariable UUID projectId,
            @RequestParam String query) {
        return planService.searchPlans(projectId, query);
    }

    // ==================== DTO Records ====================

    public record CreatePlanRequest(
            UUID projectId,
            UUID parentPlanId,
            String name,
            String description,
            TestPlan.PlanType type,
            Integer priority,
            Integer estimatedDurationMinutes
    ) {
    }

    public record UpdatePlanRequest(
            String name,
            String description,
            TestPlan.PlanType type,
            TestPlan.PlanStatus status,
            Integer priority,
            Integer estimatedDurationMinutes
    ) {
    }

    public record AddTestCaseRequest(UUID testCaseId) {
    }

    public record AddTestCasesRequest(List<UUID> testCaseIds) {
    }

    public record UpdatePlanItemRequest(
            Boolean isEnabled,
            Priority customPriority,
            String notes
    ) {
    }

    public record ClonePlanRequest(String newName) {
    }
}
