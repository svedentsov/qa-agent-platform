package com.svedentsov.qa.pushquality.dataset.api;

import com.svedentsov.qa.pushquality.dataset.application.PushGoldenWorkingRevisionGateReadService;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.View;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality/datasets")
public final class PushGoldenWorkingRevisionGateController {
    private final PushGoldenWorkingRevisionGateReadService gates;

    public PushGoldenWorkingRevisionGateController(
        PushGoldenWorkingRevisionGateReadService gates
    ) {
        this.gates = gates;
    }

    @GetMapping("/{datasetId}/revisions/{datasetRevisionId}/golden-working-gate")
    public Mono<ResponseEntity<View>> view(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID datasetRevisionId
    ) {
        return gates.view(projectId, datasetId, datasetRevisionId)
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .eTag("\"golden-working-gate-" + value.revision() + "\"")
                .body(value));
    }
}
