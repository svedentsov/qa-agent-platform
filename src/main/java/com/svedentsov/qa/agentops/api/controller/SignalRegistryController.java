package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.SignalMetricLinksUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.response.RawSignalRegistryResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.RawSignalRegistryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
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
@RequestMapping("/api/v1/agentops/signals")
@RequiredArgsConstructor
@Tag(name = "Реестр сигналов AgentOps", description = "Сырые и производные сигналы, используемые метриками AgentOps")
public class SignalRegistryController {

    private final RawSignalRegistryService signalRegistryService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping
    @Operation(summary = "Найти сигналы")
    public Mono<RawSignalRegistryResponse> searchSignals(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String signalType,
            @RequestParam(required = false) UUID sourceId,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String qualityStatus,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Boolean required,
            @RequestParam(required = false) Boolean usedInMetrics,
            @RequestParam(required = false) Boolean hasWarnings,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "code") String sort
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(signalRegistryService.searchSignals(
                        query,
                        signalType,
                        sourceId,
                        category,
                        domain,
                        qualityStatus,
                        status,
                        required,
                        usedInMetrics,
                        hasWarnings,
                        offset,
                        limit,
                        sort
                ));
    }

    @GetMapping("/filters")
    @Operation(summary = "Получить фильтры реестра сигналов")
    public Mono<RawSignalRegistryResponse.RawSignalFiltersResponse> getFilters(
            @RequestParam(required = false) String signalType
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(signalRegistryService.getFilters(signalType));
    }

    @PostMapping
    @Operation(summary = "Создать сигнал")
    public Mono<RawSignalRegistryResponse.RawSignalDetailResponse> createSignal(@RequestBody SignalUpsertRequest request) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(signalRegistryService.createSignal(request));
    }

    @GetMapping("/{signalId}")
    @Operation(summary = "Получить детали сигнала")
    public Mono<RawSignalRegistryResponse.RawSignalDetailResponse> getSignalDetail(
            @Parameter(description = "Идентификатор сигнала")
            @PathVariable UUID signalId
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(signalRegistryService.getSignalDetail(signalId));
    }

    @PutMapping("/{signalId}")
    @Operation(summary = "Обновить сигнал")
    public Mono<RawSignalRegistryResponse.RawSignalDetailResponse> updateSignal(
            @PathVariable UUID signalId,
            @RequestBody SignalUpsertRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(signalRegistryService.updateSignal(signalId, request));
    }

    @PatchMapping("/{signalId}/status")
    @Operation(summary = "Обновить статус сигнала")
    public Mono<RawSignalRegistryResponse.RawSignalDetailResponse> updateSignalStatus(
            @PathVariable UUID signalId,
            @RequestBody SignalStatusUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(signalRegistryService.updateSignalStatus(signalId, request));
    }

    @PutMapping("/{signalId}/metric-links")
    @Operation(summary = "Заменить связи сигнала с метриками")
    public Mono<RawSignalRegistryResponse.RawSignalDetailResponse> updateSignalMetricLinks(
            @PathVariable UUID signalId,
            @RequestBody SignalMetricLinksUpdateRequest request
    ) {
        return permissionService.require("AGENTOPS_MANAGE")
                .then(signalRegistryService.updateSignalMetricLinks(signalId, request));
    }

    @GetMapping("/{signalId}/runs")
    @Operation(summary = "Получить связанные с сигналом запуски")
    public Flux<RawSignalRegistryResponse.RelatedRunDto> getSignalRuns(
            @PathVariable UUID signalId,
            @RequestParam(defaultValue = "50") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(signalRegistryService.getRelatedRuns(signalId, limit));
    }

    @GetMapping("/{signalId}/history")
    @Operation(summary = "Получить историю изменений сигнала")
    public Flux<RawSignalRegistryResponse.SignalHistoryEventDto> getSignalHistory(
            @PathVariable UUID signalId,
            @RequestParam(defaultValue = "50") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(signalRegistryService.getSignalHistory(signalId, limit));
    }
}
