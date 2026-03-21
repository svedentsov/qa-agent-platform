package com.example.ragollama.tms.api.controller;

import com.example.ragollama.tms.application.service.TestRunService;
import com.example.ragollama.tms.application.service.TestRunService.RunStatistics;
import com.example.ragollama.tms.domain.testrun.entity.TestRun;
import com.example.ragollama.tms.domain.testrun.entity.TestRunResult;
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

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * REST контроллер для управления тестовыми прогонами.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/runs")
@RequiredArgsConstructor
@Tag(name = "Test Runs", description = "API для управления тестовыми прогонами")
public class TestRunController {

    private final TestRunService runService;

    // ==================== Run CRUD ====================

    @PostMapping
    @Operation(summary = "Создать тестовый прогон")
    public Mono<ResponseEntity<TestRun>> createRun(
            @Valid @RequestBody CreateRunRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        TestRun run = TestRun.builder()
                .projectId(request.projectId())
                .planId(request.planId())
                .name(request.name())
                .description(request.description())
                .type(request.type() != null ? request.type() : TestRun.RunType.MANUAL)
                .plannedStartDate(request.plannedStartDate())
                .plannedEndDate(request.plannedEndDate())
                .environment(request.environment())
                .browser(request.browser())
                .os(request.os())
                .version(request.version())
                .jiraSprintId(request.jiraSprintId())
                .buildNumber(request.buildNumber())
                .branch(request.branch())
                .createdBy(userName)
                .build();

        return runService.createRun(run)
                .map(created -> ResponseEntity.status(HttpStatus.CREATED).body(created));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить тестовый прогон по ID")
    public Mono<ResponseEntity<TestRun>> getRun(@PathVariable UUID id) {
        return runService.getRun(id)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/project/{projectId}")
    @Operation(summary = "Получить все прогоны проекта")
    public Flux<TestRun> getRunsByProject(@PathVariable UUID projectId) {
        return runService.getRunsByProject(projectId);
    }

    @GetMapping("/project/{projectId}/active")
    @Operation(summary = "Получить активные прогоны проекта")
    public Flux<TestRun> getActiveRuns(@PathVariable UUID projectId) {
        return runService.getActiveRuns(projectId);
    }

    @GetMapping("/plan/{planId}")
    @Operation(summary = "Получить прогоны по плану")
    public Flux<TestRun> getRunsByPlan(@PathVariable UUID planId) {
        return runService.getRunsByPlan(planId);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Обновить тестовый прогон")
    public Mono<ResponseEntity<TestRun>> updateRun(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateRunRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        TestRun updates = new TestRun();
        updates.setName(request.name());
        updates.setDescription(request.description());
        updates.setPlannedStartDate(request.plannedStartDate());
        updates.setPlannedEndDate(request.plannedEndDate());
        updates.setEnvironment(request.environment());
        updates.setBrowser(request.browser());
        updates.setOs(request.os());
        updates.setVersion(request.version());

        return runService.updateRun(id, updates, userName)
                .map(ResponseEntity::ok);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Удалить тестовый прогон")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deleteRun(@PathVariable UUID id) {
        return runService.deleteRun(id);
    }

    @PostMapping("/{id}/clone")
    @Operation(summary = "Клонировать тестовый прогон")
    public Mono<ResponseEntity<TestRun>> cloneRun(
            @PathVariable UUID id,
            @RequestBody(required = false) CloneRunRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        String newName = request != null ? request.newName() : null;
        return runService.cloneRun(id, newName, userName)
                .map(ResponseEntity::ok);
    }

    // ==================== Run Lifecycle ====================

    @PostMapping("/{id}/start")
    @Operation(summary = "Запустить тестовый прогон")
    public Mono<ResponseEntity<TestRun>> startRun(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return runService.startRun(id, userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/{id}/complete")
    @Operation(summary = "Завершить тестовый прогон")
    public Mono<ResponseEntity<TestRun>> completeRun(
            @PathVariable UUID id,
            @RequestBody(required = false) CompleteRunRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        String notes = request != null ? request.notes() : null;
        return runService.completeRun(id, userName, notes)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Отменить тестовый прогон")
    public Mono<ResponseEntity<TestRun>> cancelRun(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return runService.cancelRun(id, userName)
                .map(ResponseEntity::ok);
    }

    // ==================== Results ====================

    @GetMapping("/{runId}/results")
    @Operation(summary = "Получить результаты прогона")
    public Flux<TestRunResult> getRunResults(@PathVariable UUID runId) {
        return runService.getRunResults(runId);
    }

    @GetMapping("/results/{resultId}")
    @Operation(summary = "Получить результат по ID")
    public Mono<ResponseEntity<TestRunResult>> getResult(@PathVariable UUID resultId) {
        return runService.getResult(resultId)
                .map(ResponseEntity::ok);
    }

    @PutMapping("/results/{resultId}")
    @Operation(summary = "Обновить результат выполнения")
    public Mono<ResponseEntity<TestRunResult>> updateResult(
            @PathVariable UUID resultId,
            @Valid @RequestBody UpdateResultRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        TestRunResult updates = new TestRunResult();
        updates.setStatus(request.status());
        updates.setActualResult(request.actualResult());
        updates.setComments(request.comments());
        updates.setDefects(request.defects());
        updates.setDurationSeconds(request.durationSeconds());

        return runService.updateResult(resultId, updates, userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/{runId}/test-cases/{testCaseId}/execute")
    @Operation(summary = "Выполнить тест-кейс в прогоне")
    public Mono<ResponseEntity<TestRunResult>> executeTest(
            @PathVariable UUID runId,
            @PathVariable UUID testCaseId,
            @Valid @RequestBody ExecuteTestRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        return runService.executeTest(
                runId,
                testCaseId,
                request.status(),
                request.actualResult(),
                request.comments(),
                userName
        ).map(ResponseEntity::ok);
    }

    @GetMapping("/{runId}/next")
    @Operation(summary = "Получить следующий невыполненный тест")
    public Mono<ResponseEntity<TestRunResult>> getNextNotExecuted(@PathVariable UUID runId) {
        return runService.getNextNotExecuted(runId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.noContent().build());
    }

    @GetMapping("/{runId}/executed")
    @Operation(summary = "Получить выполненные результаты")
    public Flux<TestRunResult> getExecutedResults(@PathVariable UUID runId) {
        return runService.getExecutedResults(runId);
    }

    // ==================== Statistics ====================

    @GetMapping("/{runId}/statistics")
    @Operation(summary = "Получить статистику прогона")
    public Mono<ResponseEntity<RunStatistics>> getRunStatistics(@PathVariable UUID runId) {
        return runService.getRunStatistics(runId)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/project/{projectId}/pass-rate")
    @Operation(summary = "Получить средний pass rate проекта")
    public Mono<ResponseEntity<Double>> getAveragePassRate(@PathVariable UUID projectId) {
        return runService.getAveragePassRate(projectId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.ok(0.0));
    }

    // ==================== DTO Records ====================

    public record CreateRunRequest(
            UUID projectId,
            UUID planId,
            String name,
            String description,
            TestRun.RunType type,
            OffsetDateTime plannedStartDate,
            OffsetDateTime plannedEndDate,
            String environment,
            String browser,
            String os,
            String version,
            String jiraSprintId,
            String buildNumber,
            String branch
    ) {
    }

    public record UpdateRunRequest(
            String name,
            String description,
            OffsetDateTime plannedStartDate,
            OffsetDateTime plannedEndDate,
            String environment,
            String browser,
            String os,
            String version
    ) {
    }

    public record CompleteRunRequest(String notes) {
    }

    public record CloneRunRequest(String newName) {
    }

    public record UpdateResultRequest(
            TestRunResult.ResultStatus status,
            String actualResult,
            String comments,
            String[] defects,
            Integer durationSeconds
    ) {
    }

    public record ExecuteTestRequest(
            TestRunResult.ResultStatus status,
            String actualResult,
            String comments
    ) {
    }
}