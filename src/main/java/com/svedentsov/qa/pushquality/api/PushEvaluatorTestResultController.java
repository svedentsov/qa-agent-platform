package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorTestResultService;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionAttemptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.ExecutionAttemptResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs")
@Tag(name = "Push Evaluator Library")
public final class PushEvaluatorTestResultController {
    public record Response(String schemaVersion, PushEvaluatorTestRunResponse run,
                           List<PushEvaluatorTestResultService.Item> items) {
        public Response { items = List.copyOf(items); }
    }
    public record AttemptsResponse(String schemaVersion, PushEvaluatorTestRunResponse run,
                                   List<ExecutionAttemptLineage> attempts) {
        public AttemptsResponse { attempts = List.copyOf(attempts); }
    }

    private final PushEvaluatorTestResultService service;
    public PushEvaluatorTestResultController(PushEvaluatorTestResultService service) {
        this.service = Objects.requireNonNull(service);
    }

    @GetMapping(value = "/{runId}/results", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "readPushEvaluatorDiagnosticResults")
    public Mono<ResponseEntity<Response>> read(@PathVariable UUID projectId, @PathVariable String evaluatorCode,
        @PathVariable UUID versionId, @PathVariable UUID runId) {
        return service.read(projectId, evaluatorCode, versionId, runId).map(value -> ResponseEntity.ok()
            .cacheControl(CacheControl.noStore()).body(new Response("push-evaluator-test-results-v1",
                PushEvaluatorTestRunResponse.from(value.snapshot()), value.items())));
    }

    @GetMapping(value = "/{runId}/attempts", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "readPushEvaluatorDiagnosticAttempts")
    public Mono<ResponseEntity<AttemptsResponse>> attempts(@PathVariable UUID projectId, @PathVariable String evaluatorCode,
        @PathVariable UUID versionId, @PathVariable UUID runId) {
        return service.readAttempts(projectId, evaluatorCode, versionId, runId).map(value -> ResponseEntity.ok()
            .cacheControl(CacheControl.noStore()).body(new AttemptsResponse("push-evaluator-test-attempts-v1",
                PushEvaluatorTestRunResponse.from(value.snapshot()), value.attempts())));
    }

    @GetMapping(value = "/{runId}/attempts/{attemptId}/members/{memberId}/result", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "readPushEvaluatorDiagnosticAttemptResult")
    public Mono<ResponseEntity<ExecutionAttemptResult>> attemptResult(@PathVariable UUID projectId, @PathVariable String evaluatorCode,
        @PathVariable UUID versionId, @PathVariable UUID runId, @PathVariable UUID attemptId, @PathVariable String memberId) {
        return service.readAttemptResult(projectId, evaluatorCode, versionId, runId, attemptId, memberId)
            .map(value -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value));
    }
}
