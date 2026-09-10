package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorCloneService;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorCloneContracts.CloneSource;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorCloneContracts.CloneSourceResponse;
import com.svedentsov.qa.pushquality.domain.StrictJsonInput;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import java.net.URI;
import java.util.UUID;

@RestController
public class PushGlobalEvaluatorCloneController {
    private final PushGlobalEvaluatorCloneService service;
    public PushGlobalEvaluatorCloneController(PushGlobalEvaluatorCloneService service) { this.service=service; }

    @Operation(operationId="cloneGlobalPushEvaluatorVersion")
    @PostMapping(value="/api/v1/push-evaluators/{sourceCode}/versions/{sourceVersionId}/clone", consumes="application/json", produces="application/json")
    public Mono<ResponseEntity<CloneSource>> cloneVersion(@PathVariable String sourceCode,
        @PathVariable UUID sourceVersionId, @RequestHeader(value="Idempotency-Key",required=false) String idempotencyKey,
        @Valid @RequestBody CloneRequest request) {
        return service.cloneVersion(sourceCode,sourceVersionId,request.evaluatorCode(),request.label(),request.description(),idempotencyKey)
            .map(value -> ResponseEntity.created(URI.create("/api/v1/push-evaluators/"+value.evaluatorCode()))
                .cacheControl(CacheControl.noStore()).body(value));
    }

    @Operation(operationId="getPushEvaluatorCloneSource")
    @GetMapping(value="/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/clone-source",produces="application/json")
    public Mono<ResponseEntity<CloneSourceResponse>> source(@PathVariable UUID projectId,@PathVariable String evaluatorCode) {
        return service.source(projectId,evaluatorCode).map(value -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value));
    }

    public record CloneRequest(
        @NotBlank @Pattern(regexp="[A-Z][A-Z0-9_]{1,119}") String evaluatorCode,
        @NotBlank @Size(max=200) String label,
        @NotBlank @Size(max=2000) String description
    ) implements StrictJsonInput { }
}
