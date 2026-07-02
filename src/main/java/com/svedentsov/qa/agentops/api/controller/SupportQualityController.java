package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.SupportQualityRunRequest;
import com.svedentsov.qa.agentops.api.dto.response.SupportQualityPageResponse;
import com.svedentsov.qa.agentops.api.dto.response.SupportQualityRunStartResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.SupportQualityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops")
@RequiredArgsConstructor
@Tag(name = "Качество поддержки AgentOps", description = "Оценка пакета сценариев качества поддержки")
public class SupportQualityController {

    private final SupportQualityService supportQualityService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/support-quality")
    @Operation(summary = "Получить данные страницы оценки качества поддержки")
    public Mono<ResponseEntity<SupportQualityPageResponse>> getSupportQualityPage(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String packageCode,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) String environment,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant compareEnd,
            @RequestParam(required = false) UUID compareModelVersionId
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(supportQualityService.getPage(
                        projectId,
                        packageCode,
                        modelVersionId,
                        environment,
                        start,
                        end,
                        compareStart,
                        compareEnd,
                        compareModelVersionId
                ))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/evaluation-runs")
    @Operation(summary = "Запустить оценку качества поддержки")
    public Mono<ResponseEntity<SupportQualityRunStartResponse>> startEvaluationRun(
            @RequestBody(required = false) SupportQualityRunRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> supportQualityService.startRun(request)))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping("/evaluation-runs/{runId}/preview")
    @Operation(summary = "Получить предпросмотр запуска оценки качества поддержки")
    public Mono<ResponseEntity<SupportQualityPageResponse.RunPreviewDto>> getRunPreview(@PathVariable UUID runId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(supportQualityService.getRunPreview(runId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }

    @GetMapping("/evaluation-runs/{runId}/dialog")
    @Operation(summary = "Получить данные диалога оценки качества поддержки")
    public Mono<ResponseEntity<SupportQualityPageResponse.DialogPayloadDto>> getRunDialog(@PathVariable UUID runId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(supportQualityService.getDialog(runId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }

    @GetMapping("/evaluation-runs/{runId}/log")
    @Operation(summary = "Получить данные журнала оценки качества поддержки")
    public Mono<ResponseEntity<SupportQualityPageResponse.LogPayloadDto>> getRunLog(@PathVariable UUID runId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(supportQualityService.getLog(runId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }
}
