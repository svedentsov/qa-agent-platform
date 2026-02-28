package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.testcases.api.dto.ExtendedTestCaseDtos.DashboardResponse;
import com.example.ragollama.testcases.api.dto.ExtendedTestCaseDtos.ProjectAnalyticsResponse;
import com.example.ragollama.testcases.application.service.TestCaseAnalyticsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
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

    @GetMapping("/project/{projectId}")
    @Operation(summary = "Получить аналитику проекта")
    public Mono<ResponseEntity<ProjectAnalyticsResponse>> getProjectAnalytics(
            @PathVariable UUID projectId) {
        return analyticsService.getProjectAnalytics(projectId)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/project/{projectId}/dashboard")
    @Operation(summary = "Получить данные для дашборда")
    public Mono<ResponseEntity<DashboardResponse>> getDashboardData(
            @PathVariable UUID projectId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return analyticsService.getDashboard(projectId, userName)
                .map(ResponseEntity::ok);
    }
}