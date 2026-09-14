package com.svedentsov.qa.pushquality.dataset.api;

import com.svedentsov.qa.pushquality.dataset.application.PushGoldenPublicationReadPort.View;
import com.svedentsov.qa.pushquality.dataset.application.PushGoldenPublicationReadService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality/datasets")
public final class PushGoldenPublicationController {
    private final PushGoldenPublicationReadService publications;
    public PushGoldenPublicationController(PushGoldenPublicationReadService publications) {
        this.publications=publications;
    }
    @GetMapping("/{datasetId}/golden-publication")
    public Mono<ResponseEntity<View>> view(@PathVariable UUID projectId,@PathVariable UUID datasetId) {
        return publications.view(projectId,datasetId).map(value->ResponseEntity.ok()
            .cacheControl(CacheControl.noStore().mustRevalidate()).body(value));
    }
}
