package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.ScenarioCoverageMatrixQuery;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioCoverageMatrixSavedViewRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioCoverageMatrixResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioCoverageMatrixSavedViewResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.ScenarioCoverageMatrixService;
import com.svedentsov.qa.agentops.application.service.ScenarioCoverageMatrixSavedViewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops")
@RequiredArgsConstructor
@Tag(name = "Матрица покрытия сценариев AgentOps", description = "Матрица покрытия сценариев по агентам и измерениям тестирования")
public class ScenarioCoverageMatrixController {

    private final ScenarioCoverageMatrixService matrixService;
    private final ScenarioCoverageMatrixSavedViewService savedViewService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/scenario-coverage-matrix")
    @Operation(summary = "Получить матрицу покрытия сценариев")
    public Mono<ResponseEntity<ScenarioCoverageMatrixResponse>> getMatrix(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime periodStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime periodEnd,
            @RequestParam(required = false) String environment,
            @RequestParam(required = false) String version,
            @RequestParam(required = false) String agentLevel,
            @RequestParam(required = false) String agentGroup,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String checkType,
            @RequestParam(required = false) String tag,
            @RequestParam(required = false) String risk,
            @RequestParam(required = false) String grouping,
            @RequestParam(defaultValue = "false") boolean problemOnly,
            @RequestParam(required = false) String selectedCellId,
            @RequestParam(required = false) Integer limit
    ) {
        ScenarioCoverageMatrixQuery query = ScenarioCoverageMatrixQuery.builder()
                .projectId(projectId)
                .modelVersionId(modelVersionId)
                .periodStart(periodStart)
                .periodEnd(periodEnd)
                .environment(environment)
                .version(version)
                .agentLevel(agentLevel)
                .agentGroup(agentGroup)
                .agentName(agentName)
                .domain(domain)
                .checkType(checkType)
                .tag(tag)
                .risk(risk)
                .grouping(grouping)
                .problemOnly(problemOnly)
                .selectedCellId(selectedCellId)
                .limit(limit)
                .build();
        return permissionService.require("AGENTOPS_VIEW")
                .then(matrixService.getMatrix(query))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @GetMapping("/scenario-coverage-matrix/saved-views")
    @Operation(summary = "Получить сохраненные представления матрицы покрытия сценариев")
    public Flux<ScenarioCoverageMatrixSavedViewResponse> getSavedViews(@RequestParam(required = false) String actor) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(savedViewService.getVisibleViews(actor));
    }

    @PostMapping("/scenario-coverage-matrix/saved-views")
    @Operation(summary = "Сохранить представление матрицы покрытия сценариев")
    public Mono<ResponseEntity<ScenarioCoverageMatrixSavedViewResponse>> saveView(
            @RequestBody(required = false) ScenarioCoverageMatrixSavedViewRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(savedViewService.saveView(request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @DeleteMapping("/scenario-coverage-matrix/saved-views/{viewId}")
    @Operation(summary = "Удалить сохраненное представление матрицы покрытия сценариев")
    public Mono<ResponseEntity<Void>> deleteView(
            @PathVariable UUID viewId,
            @RequestParam(required = false) String actor
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(savedViewService.deleteView(viewId, actor))
                .thenReturn(ResponseEntity.noContent().<Void>build())
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }
}
