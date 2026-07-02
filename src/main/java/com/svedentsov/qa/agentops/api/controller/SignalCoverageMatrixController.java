package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.ReviewerInputRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalCoverageMatrixQuery;
import com.svedentsov.qa.agentops.api.dto.response.SignalCoverageMatrixResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.SignalCoverageMatrixService;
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

import java.time.OffsetDateTime;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops")
@RequiredArgsConstructor
@Tag(name = "Матрица покрытия сигналов AgentOps", description = "Матрица покрытия сигналов и прием замечаний ревьюера")
public class SignalCoverageMatrixController {

    private final SignalCoverageMatrixService matrixService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/signal-coverage-matrix")
    @Operation(summary = "Получить матрицу покрытия сигналов")
    public Mono<ResponseEntity<SignalCoverageMatrixResponse>> getMatrix(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime periodStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime periodEnd,
            @RequestParam(required = false) String environment,
            @RequestParam(required = false) String profile,
            @RequestParam(required = false) String agentLevel,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) String grouping,
            @RequestParam(defaultValue = "false") boolean problemOnly,
            @RequestParam(required = false) String selectedGapId,
            @RequestParam(required = false) Integer limit
    ) {
        SignalCoverageMatrixQuery query = SignalCoverageMatrixQuery.builder()
                .projectId(projectId)
                .modelVersionId(modelVersionId)
                .periodStart(periodStart)
                .periodEnd(periodEnd)
                .environment(environment)
                .profile(profile)
                .agentLevel(agentLevel)
                .agentName(agentName)
                .grouping(grouping)
                .problemOnly(problemOnly)
                .selectedGapId(selectedGapId)
                .limit(limit)
                .build();
        return permissionService.require("AGENTOPS_VIEW")
                .then(matrixService.getMatrix(query))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PostMapping("/runs/{runId}/reviewer-input")
    @Operation(summary = "Записать замечания ревьюера как сигналы среды выполнения")
    public Mono<ResponseEntity<SignalCoverageMatrixResponse.ReviewerInputResponse>> recordReviewerInput(
            @PathVariable UUID runId,
            @RequestBody(required = false) ReviewerInputRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(matrixService.recordReviewerInput(runId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }
}
