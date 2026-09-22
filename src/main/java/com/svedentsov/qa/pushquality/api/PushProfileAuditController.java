package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushProfileAuditService;
import com.svedentsov.qa.pushquality.domain.PushProfileAuditContracts.PushProfileAuditPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushProfileAuditService.DEFAULT_PAGE_SIZE;

/**
 * Read-only profile-family audit history endpoint.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@Tag(name = "Push Quality Profile Builder")
public final class PushProfileAuditController {

    private final PushProfileAuditService service;

    public PushProfileAuditController(PushProfileAuditService service) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @Operation(operationId = "listPushProfileAudits")
    @GetMapping(
        value = "/push-evaluation-profile-families/{familyId}/audits",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PushProfileAuditPage>> list(
        @PathVariable UUID projectId,
        @PathVariable UUID familyId,
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(
            name = "size",
            defaultValue = "" + DEFAULT_PAGE_SIZE
        ) int size
    ) {
        return service.list(projectId, familyId, page, size)
            .map(pageResult -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(pageResult));
    }
}
