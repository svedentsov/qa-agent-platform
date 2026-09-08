package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeView;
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

import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}")
@Tag(name = "Push Evaluator Library")
public final class PushEvaluatorAttemptExchangeController {
    private final PushEvaluatorAttemptExchangeService service;

    public PushEvaluatorAttemptExchangeController(PushEvaluatorAttemptExchangeService service) {
        this.service = Objects.requireNonNull(service);
    }

    @Operation(operationId = "getPushEvaluatorAttemptExchange")
    @GetMapping(value = "/executions/{runId}/attempts/{attemptId}/members/{memberId}/exchange", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushEvaluatorAttemptExchangeView>> profile(@PathVariable UUID projectId,
        @PathVariable String evaluatorCode, @PathVariable UUID runId, @PathVariable UUID attemptId, @PathVariable String memberId) {
        return service.profile(projectId, evaluatorCode, runId, attemptId, memberId)
            .map(value -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value));
    }

    @Operation(operationId = "getPushEvaluatorTestAttemptExchange")
    @GetMapping(value = "/versions/{versionId}/test-runs/{runId}/attempts/{attemptId}/members/{memberId}/exchange",
        produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushEvaluatorAttemptExchangeView>> diagnostic(@PathVariable UUID projectId,
        @PathVariable String evaluatorCode, @PathVariable UUID versionId, @PathVariable UUID runId,
        @PathVariable UUID attemptId, @PathVariable String memberId) {
        return service.diagnostic(projectId, evaluatorCode, versionId, runId, attemptId, memberId)
            .map(value -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value));
    }
}
