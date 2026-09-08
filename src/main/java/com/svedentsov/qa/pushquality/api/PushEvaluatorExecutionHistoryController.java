package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionHistoryService;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionDetail;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionResults;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.ExecutionAttemptResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Safe project-scoped run lineage for one evaluator.
 */
@RestController
@Validated
@RequestMapping(
    "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}"
        + "/executions"
)
@Tag(name = "Push Evaluator Library")
public class PushEvaluatorExecutionHistoryController {

    private final PushEvaluatorExecutionHistoryService service;

    public PushEvaluatorExecutionHistoryController(
        PushEvaluatorExecutionHistoryService service
    ) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @Operation(operationId = "listPushEvaluatorExecutions")
    @GetMapping(value = "", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<ExecutionPage>> list(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @RequestParam(required = false) Integer version,
        @RequestParam(required = false) String status,
        @RequestParam(required = false) UUID profileId,
        @RequestParam(required = false) UUID runId,
        @RequestParam(required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
        @RequestParam(required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
        @RequestParam(required = false) String cursor,
        @RequestParam(defaultValue = "25")
        @Min(1) @Max(100) int limit
    ) {
        return service.list(
                projectId,
                evaluatorCode,
                version,
                status,
                profileId,
                runId,
                from,
                to,
                cursor,
                limit
            )
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(value));
    }

    @Operation(operationId = "getPushEvaluatorExecution")
    @GetMapping(
        value = "/{runId}",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ExecutionDetail>> detail(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @PathVariable UUID runId
    ) {
        return service.detail(projectId, evaluatorCode, runId)
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(value));
    }

    @Operation(operationId = "getPushEvaluatorAttemptResult")
    @GetMapping(value = "/{runId}/attempts/{attemptId}/members/{memberId}/result", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<ExecutionAttemptResult>> attemptResult(@PathVariable UUID projectId,
        @PathVariable String evaluatorCode, @PathVariable UUID runId, @PathVariable UUID attemptId, @PathVariable String memberId) {
        return service.attemptResult(projectId,evaluatorCode,runId,attemptId,memberId)
            .map(value -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value));
    }

    @Operation(operationId = "getPushEvaluatorExecutionResults")
    @GetMapping(value = "/{runId}/results", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<ExecutionResults>> results(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @PathVariable UUID runId
    ) {
        return service.results(projectId, evaluatorCode, runId)
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(value));
    }
}
