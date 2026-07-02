package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.NormalizationWorkbenchSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.request.NormalizationWorkbenchSaveRequest;
import com.svedentsov.qa.agentops.api.dto.response.NormalizationWorkbenchResponse;
import com.svedentsov.qa.agentops.api.dto.response.NormalizationWorkbenchSimulationResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.NormalizationWorkbenchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/normalization")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Рабочая область нормализации AgentOps", description = "Проверка и симуляция нормализации метрик")
public class NormalizationWorkbenchController {

    private final NormalizationWorkbenchService workbenchService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/workbench")
    @Operation(summary = "Получить данные рабочей области нормализации метрик")
    public Mono<ResponseEntity<NormalizationWorkbenchResponse>> getWorkbench(
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(defaultValue = "30") int distributionDays
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(workbenchService.getWorkbench(modelVersionId, projectId, distributionDays))
                .map(ResponseEntity::ok)
                .doOnError(IllegalArgumentException.class, error ->
                        log.warn("Рабочая область нормализации AgentOps отклонила запрос: modelVersionId={}, причина={}",
                                modelVersionId, error.getMessage()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PutMapping("/workbench")
    @Operation(summary = "Сохранить настройки правил нормализации метрик")
    public Mono<ResponseEntity<NormalizationWorkbenchResponse>> save(
            @RequestBody NormalizationWorkbenchSaveRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(workbenchService.save(request))
                .map(ResponseEntity::ok)
                .doOnError(IllegalArgumentException.class, error ->
                        log.warn("Сохранение нормализации AgentOps отклонено: modelVersionId={}, причина={}",
                                request == null ? null : request.modelVersionId(), error.getMessage()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/workbench/simulate")
    @Operation(summary = "Симулировать значения нормализации метрик для рабочей области")
    public Mono<ResponseEntity<NormalizationWorkbenchSimulationResponse>> simulate(
            @RequestBody NormalizationWorkbenchSimulationRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(workbenchService.simulate(request))
                .map(ResponseEntity::ok)
                .doOnError(IllegalArgumentException.class, error ->
                        log.warn("Симуляция нормализации AgentOps отклонена: modelVersionId={}, причина={}",
                                request == null ? null : request.modelVersionId(), error.getMessage()))
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
