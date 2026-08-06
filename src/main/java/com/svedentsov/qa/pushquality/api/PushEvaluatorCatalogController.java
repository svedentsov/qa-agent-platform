package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorCatalogService;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .EvaluatorCapabilities;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .EvaluatorCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .EvaluatorDetail;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .EvaluatorUsage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** Read-only project-scoped evaluator discovery API. */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@Tag(name = "Push Evaluator Library")
public final class PushEvaluatorCatalogController {

    private final PushEvaluatorCatalogService service;
    private final PushEvaluatorCatalogFilterParser filters;

    public PushEvaluatorCatalogController(
            PushEvaluatorCatalogService service,
            PushEvaluatorCatalogFilterParser filters
    ) {
        this.service = Objects.requireNonNull(service, "service");
        this.filters = Objects.requireNonNull(filters, "filters");
    }

    @Operation(operationId = "listPushEvaluators")
    @GetMapping(
            value = "/push-evaluators",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorCatalog>> list(
            @PathVariable UUID projectId,
            @RequestParam MultiValueMap<String, String> parameters
    ) {
        return service.list(projectId, filters.parse(parameters))
                .map(PushEvaluatorCatalogController::noStore);
    }

    @Operation(operationId = "getPushEvaluator")
    @GetMapping(
            value = "/push-evaluators/{evaluatorCode}",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorDetail>> detail(
            @PathVariable UUID projectId,
            @PathVariable String evaluatorCode
    ) {
        return service.detail(projectId, evaluatorCode)
                .map(PushEvaluatorCatalogController::noStore);
    }

    @Operation(operationId = "getPushEvaluatorVersion")
    @GetMapping(
            value = "/push-evaluators/{evaluatorCode}"
                    + "/versions/{policyVersion}",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorDetail>> historicalDetail(
            @PathVariable UUID projectId,
            @PathVariable String evaluatorCode,
            @PathVariable String policyVersion
    ) {
        return service.historicalDetail(
                        projectId,
                        evaluatorCode,
                        policyVersion
                )
                .map(PushEvaluatorCatalogController::noStore);
    }

    @Operation(operationId = "getPushEvaluatorUsages")
    @GetMapping(
            value = "/push-evaluators/{evaluatorCode}/usages",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorUsage>> usages(
            @PathVariable UUID projectId,
            @PathVariable String evaluatorCode
    ) {
        return service.evaluatorUsage(projectId, evaluatorCode)
                .map(PushEvaluatorCatalogController::noStore);
    }

    @Operation(operationId = "getPushEvaluatorCapabilities")
    @GetMapping(
            value = "/push-evaluator-capabilities",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorCapabilities>> capabilities(
            @PathVariable UUID projectId
    ) {
        return service.capabilities(projectId)
                .map(PushEvaluatorCatalogController::noStore);
    }

    private static <T> ResponseEntity<T> noStore(T value) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(value);
    }
}
