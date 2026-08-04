package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application
        .PushAuditTransportVersionService;
import com.svedentsov.qa.pushquality.application
        .PushScoreExplanationService;
import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts
        .ScoreExplanation;
import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts
        .SemanticExchange;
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

import static com.svedentsov.qa.pushquality.application
        .PushAuditTransportVersionService.ApiVersion.V1;

/** V1 score arithmetic and explicitly authorized private LLM trace reads. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Push Quality Score Explanation")
public final class PushScoreExplanationController {

    private final PushAuditTransportVersionService versions;
    private final PushScoreExplanationService explanations;

    public PushScoreExplanationController(
            PushAuditTransportVersionService versions,
            PushScoreExplanationService explanations
    ) {
        this.versions = Objects.requireNonNull(versions, "versions");
        this.explanations = Objects.requireNonNull(
                explanations,
                "explanations"
        );
    }

    @Operation(operationId = "getPushScoreExplanation")
    @GetMapping(
            value = "/push-evaluations/{runId}/score-explanation",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ScoreExplanation>> explanation(
            @PathVariable UUID runId
    ) {
        return versions.requireRun(runId, V1)
                .then(explanations.explain(runId))
                .map(body -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(body));
    }

    @Operation(operationId = "getPushSemanticExchange")
    @GetMapping(
            value = "/push-evaluations/{runId}/rows/{rowId}"
                    + "/evaluations/{rowEvaluationId}"
                    + "/semantic-attempts/{stageAttemptId}/exchange",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<SemanticExchange>> exchange(
            @PathVariable UUID runId,
            @PathVariable UUID rowId,
            @PathVariable UUID rowEvaluationId,
            @PathVariable UUID stageAttemptId
    ) {
        return versions.requireRun(runId, V1)
                .then(explanations.exchange(
                        runId,
                        rowId,
                        rowEvaluationId,
                        stageAttemptId
                ))
                .map(body -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(body));
    }
}
