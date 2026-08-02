package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application
        .PushOperationalDashboardService;
import com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.OperationalDashboardResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/**
 * Dedicated project operational dashboard. It is intentionally separate from
 * a product-quality snapshot for one CSV run.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality")
public final class PushOperationalDashboardController {

    private final PushOperationalDashboardService service;

    public PushOperationalDashboardController(
            PushOperationalDashboardService service
    ) {
        this.service = service;
    }

    @GetMapping(
            value = "/operations",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<OperationalDashboardResponse>> dashboard(
            @PathVariable UUID projectId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to
    ) {
        return service.dashboard(projectId, from, to)
                .map(response -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(response));
    }
}
