package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionContractService;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.ExecutionContract;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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

import java.util.UUID;

@RestController
@Validated
@RequestMapping("/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/execution-contract")
@Tag(name = "Push Evaluator Library")
public class PushEvaluatorExecutionContractController {
    private final PushEvaluatorExecutionContractService service;

    public PushEvaluatorExecutionContractController(PushEvaluatorExecutionContractService service) {
        this.service = java.util.Objects.requireNonNull(service);
    }

    @Operation(operationId = "getPushEvaluatorExecutionContract")
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<ExecutionContract>> read(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @PathVariable UUID versionId,
        @RequestParam UUID profileId,
        @RequestParam @Min(1) @Max(Integer.MAX_VALUE) long profileVersion
    ) {
        return service.read(projectId, evaluatorCode, versionId, profileId, profileVersion)
            .map(value -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value));
    }
}
