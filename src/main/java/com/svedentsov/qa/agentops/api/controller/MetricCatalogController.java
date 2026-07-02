package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.MetricGroupStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.MetricGroupUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.request.MetricDefinitionUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.request.MetricDetailUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.request.MetricStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAuditEventResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricDefinitionResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricCatalogResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricDetailResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricGroupResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.MetricCatalogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.GetMapping;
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
@RequestMapping("/api/v1/agentops/metric-catalog")
@RequiredArgsConstructor
@Tag(name = "Каталог метрик AgentOps", description = "Определения метрик и группы метрик для расчета оценки AgentOps")
public class MetricCatalogController {

    private final MetricCatalogService metricCatalogService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/groups")
    @Operation(summary = "Получить группы метрик")
    public Flux<MetricGroupResponse> getGroups() {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(metricCatalogService.getGroups());
    }

    @PostMapping("/groups")
    @Operation(summary = "Создать группу метрик")
    public Mono<MetricGroupResponse> createGroup(@RequestBody MetricGroupUpsertRequest request) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(metricCatalogService.createGroup(request));
    }

    @PutMapping("/groups/{groupId}")
    @Operation(summary = "Обновить группу метрик")
    public Mono<MetricGroupResponse> updateGroup(
            @PathVariable UUID groupId,
            @RequestBody MetricGroupUpsertRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(metricCatalogService.updateGroup(groupId, request));
    }

    @PatchMapping("/groups/{groupId}/status")
    @Operation(summary = "Обновить активность группы метрик")
    public Mono<MetricGroupResponse> updateGroupStatus(
            @PathVariable UUID groupId,
            @RequestBody MetricGroupStatusUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(metricCatalogService.updateGroupStatus(groupId, request));
    }

    @GetMapping("/metrics")
    @Operation(summary = "Получить активные определения метрик")
    public Flux<MetricDefinitionResponse> getMetrics(
            @Parameter(description = "Необязательный идентификатор группы метрик")
            @RequestParam(required = false) UUID groupId
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(metricCatalogService.getMetrics(groupId));
    }

    @PostMapping("/metrics")
    @Operation(summary = "Создать определение метрики")
    public Mono<MetricDefinitionResponse> createMetric(@RequestBody MetricDefinitionUpsertRequest request) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(metricCatalogService.createMetric(request));
    }

    @PutMapping("/metrics/{metricId}")
    @Operation(summary = "Обновить определение метрики")
    public Mono<MetricDefinitionResponse> updateMetric(
            @PathVariable UUID metricId,
            @RequestBody MetricDefinitionUpsertRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(metricCatalogService.updateMetric(metricId, request));
    }

    @PatchMapping("/metrics/{metricId}/status")
    @Operation(summary = "Обновить статус метрики")
    public Mono<MetricDefinitionResponse> updateMetricStatus(
            @PathVariable UUID metricId,
            @RequestBody MetricStatusUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(metricCatalogService.updateMetricStatus(metricId, request));
    }

    @GetMapping("/metrics/search")
    @Operation(summary = "Найти метрики в каталоге")
    public Mono<MetricCatalogResponse> searchMetrics(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) UUID groupId,
            @RequestParam(required = false) String groupCode,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Boolean hardGate,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String profile,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "code") String sort
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(metricCatalogService.searchMetrics(
                        query,
                        groupId,
                        groupCode,
                        status,
                        hardGate,
                        domain,
                        profile,
                        offset,
                        limit,
                        sort
                ));
    }

    @GetMapping("/metrics/{metricId}")
    @Operation(summary = "Получить детали метрики")
    public Mono<MetricDetailResponse> getMetricDetail(
            @Parameter(description = "Идентификатор определения метрики")
            @PathVariable UUID metricId
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(metricCatalogService.getMetricDetail(metricId));
    }

    @PutMapping("/metrics/{metricId}/detail")
    @Operation(summary = "Обновить полные детали метрики")
    public Mono<MetricDetailResponse> updateMetricDetail(
            @Parameter(description = "Идентификатор определения метрики")
            @PathVariable UUID metricId,
            @RequestBody MetricDetailUpsertRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(metricCatalogService.updateMetricDetail(metricId, request));
    }

    @GetMapping("/metrics/{metricId}/history")
    @Operation(summary = "Получить историю изменений метрики")
    public Flux<AgentOpsAuditEventResponse> getMetricHistory(
            @Parameter(description = "Идентификатор определения метрики")
            @PathVariable UUID metricId,
            @RequestParam(defaultValue = "50") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(metricCatalogService.getMetricHistory(metricId, limit));
    }

}
