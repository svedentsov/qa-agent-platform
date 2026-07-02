package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.MetricTemplateApplyRequest;
import com.svedentsov.qa.agentops.api.dto.request.MetricTemplateCloneRequest;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelSummaryResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricLibraryTemplateComparisonResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricLibraryTemplateResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.MetricLibraryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/metric-library")
@RequiredArgsConstructor
@Tag(name = "Библиотека метрик AgentOps", description = "Переиспользуемые шаблоны оценки AgentOps")
public class MetricLibraryController {

    private final MetricLibraryService metricLibraryService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/templates")
    @Operation(summary = "Получить активные шаблоны библиотеки метрик")
    public Flux<MetricLibraryTemplateResponse> getTemplates() {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(metricLibraryService.getTemplates());
    }

    @GetMapping("/templates/{templateId}")
    @Operation(summary = "Получить детали шаблона библиотеки метрик")
    public Mono<ResponseEntity<MetricLibraryTemplateResponse>> getTemplate(@PathVariable UUID templateId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(metricLibraryService.getTemplate(templateId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }

    @PostMapping("/templates/{templateId}/apply")
    @Operation(summary = "Применить шаблон библиотеки метрик к проекту")
    public Mono<ResponseEntity<EvaluationModelSummaryResponse>> applyTemplate(
            @PathVariable UUID templateId,
            @RequestBody MetricTemplateApplyRequest request
    ) {
        return permissionService.require("AGENTOPS_TEMPLATE_APPLY")
                .then(metricLibraryService.applyTemplate(templateId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/templates/{templateId}/clone")
    @Operation(summary = "Скопировать шаблон библиотеки метрик")
    public Mono<ResponseEntity<MetricLibraryTemplateResponse>> cloneTemplate(
            @PathVariable UUID templateId,
            @RequestBody MetricTemplateCloneRequest request
    ) {
        return permissionService.require("AGENTOPS_TEMPLATE_APPLY")
                .then(metricLibraryService.cloneTemplate(templateId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping("/templates/compare")
    @Operation(summary = "Сравнить два шаблона библиотеки метрик")
    public Mono<ResponseEntity<MetricLibraryTemplateComparisonResponse>> compareTemplates(
            @RequestParam UUID leftTemplateId,
            @RequestParam UUID rightTemplateId
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(metricLibraryService.compareTemplates(leftTemplateId, rightTemplateId))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
