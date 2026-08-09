package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushProfileCatalogService;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ProfileCapabilities;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ProfileCatalog;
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

/** Read-only V1 profile discovery boundary; no mutation routes live here. */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@Tag(name = "Push Quality Profile Builder")
public final class PushProfileCatalogController {

    private final PushProfileCatalogService service;

    public PushProfileCatalogController(
            PushProfileCatalogService service
    ) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @Operation(operationId = "getPushEvaluationProfileV1Catalog")
    @GetMapping(
            value = "/push-evaluation-profile-catalog",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileCatalog>> catalog(
            @PathVariable UUID projectId
    ) {
        return service.catalog(projectId)
                .map(value -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(value));
    }

    @Operation(operationId = "getPushEvaluationProfileV1Capabilities")
    @GetMapping(
            value = "/push-evaluation-profile-capabilities",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileCapabilities>> capabilities(
            @PathVariable UUID projectId
    ) {
        return service.capabilities(projectId)
                .map(value -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(value));
    }
}
