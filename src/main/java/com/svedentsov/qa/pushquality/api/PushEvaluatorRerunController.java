package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.api.PushEvaluatorRerunApiContracts.CreateRequest;
import com.svedentsov.qa.pushquality.api.PushEvaluatorRerunApiContracts.OperationResponse;
import com.svedentsov.qa.pushquality.application.PushEvaluatorRerunService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.Objects;
import java.util.UUID;

/** HTTP boundary for selected-evaluator reruns on an immutable source audit. */
@RestController
@RequestMapping("/api/v1/push-evaluations/{runId}/evaluator-reruns")
@Tag(name = "Push Quality Evaluator Reruns")
public final class PushEvaluatorRerunController {

    private final PushEvaluatorRerunService reruns;

    public PushEvaluatorRerunController(PushEvaluatorRerunService reruns) {
        this.reruns = Objects.requireNonNull(reruns, "reruns");
    }

    @PostMapping
    @Operation(summary = "Rerun one pinned evaluator for an audit")
    public Mono<ResponseEntity<OperationResponse>> create(
        @PathVariable UUID runId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @Valid @RequestBody CreateRequest request
    ) {
        return reruns.create(
                runId,
                idempotencyKey,
                request.evaluatorCode(),
                request.target().toDomain()
            )
            .map(OperationResponse::from)
            .map(response -> ResponseEntity.accepted()
                .location(URI.create(response.statusUrl()))
                .cacheControl(CacheControl.noStore())
                .body(response));
    }

    @GetMapping("/{operationId}")
    @Operation(summary = "Read evaluator rerun progress")
    public Mono<ResponseEntity<OperationResponse>> find(
        @PathVariable UUID runId,
        @PathVariable UUID operationId
    ) {
        return reruns.find(runId, operationId)
            .map(OperationResponse::from)
            .map(response -> ResponseEntity.status(HttpStatus.OK)
                .cacheControl(CacheControl.noStore())
                .body(response));
    }
}
