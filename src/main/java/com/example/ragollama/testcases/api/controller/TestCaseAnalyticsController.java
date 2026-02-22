package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.testcases.application.service.TestCaseAnalyticsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * REST контроллер для аналитики тест-кейсов.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/analytics")
@RequiredArgsConstructor
@Tag(name = "Test Case Analytics", description = "API для аналитики и метрик тест-кейсов")
public class TestCaseAnalyticsController {

    private final TestCaseAnalyticsService analyticsService;

    // ==================== Project Analytics ====================

    @GetMapping("/project/{projectId}")
    @Operation(summary = "Получить аналитику проекта")
    public Mono<ResponseEntity<TestCaseAnalyticsService.ProjectAnalytics>> getProjectAnalytics(
            @PathVariable UUID projectId) {
        return analyticsService.getProjectAnalytics(projectId)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/project/{projectId}/dashboard")
    @Operation(summary = "Получить данные для дашборда")
    public Mono<ResponseEntity<TestCaseAnalyticsService.DashboardData>> getDashboardData(
            @PathVariable UUID projectId) {
        return analyticsService.getDashboardData(projectId)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/project/{projectId}/quality")
    @Operation(summary = "Получить метрики качества")
    public Mono<ResponseEntity<TestCaseAnalyticsService.QualityMetrics>> getQualityMetrics(
            @PathVariable UUID projectId) {
        return analyticsService.getQualityMetrics(projectId)
                .map(ResponseEntity::ok);
    }

    // ==================== Coverage Analytics ====================

    @GetMapping("/project/{projectId}/coverage")
    @Operation(summary = "Получить отчёт по покрытию")
    public Mono<ResponseEntity<TestCaseAnalyticsService.CoverageReport>> getCoverageReport(
            @PathVariable UUID projectId) {
        return analyticsService.getCoverageReport(projectId)
                .map(ResponseEntity::ok);
    }

    // ==================== Test Case Analytics ====================

    @GetMapping("/test-case/{testCaseId}/statistics")
    @Operation(summary = "Получить статистику тест-кейса")
    public Mono<ResponseEntity<TestCaseAnalyticsService.TestCaseStatistics>> getTestCaseStatistics(
            @PathVariable UUID testCaseId) {
        return analyticsService.getTestCaseStatistics(testCaseId)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/test-case/{testCaseId}/history")
    @Operation(summary = "Получить историю выполнения тест-кейса")
    public Flux<?> getExecutionHistory(
            @PathVariable UUID testCaseId,
            @Parameter(description = "Максимальное количество записей") 
            @RequestParam(defaultValue = "10") int limit) {
        return analyticsService.getExecutionHistory(testCaseId, limit);
    }

    // ==================== Trends ====================

    @GetMapping("/project/{projectId}/trends/pass-rate")
    @Operation(summary = "Получить тренд процента проходов")
    public Mono<ResponseEntity<TestCaseAnalyticsService.TrendAnalysis>> getPassRateTrend(
            @PathVariable UUID projectId,
            @Parameter(description = "Период в днях") 
            @RequestParam(defaultValue = "30") int days) {
        return analyticsService.getPassRateTrend(projectId, days)
                .map(ResponseEntity::ok);
    }
}