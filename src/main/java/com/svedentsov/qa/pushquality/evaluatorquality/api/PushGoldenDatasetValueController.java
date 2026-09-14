package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetValueService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Read-only values shown in the canonical dataset workspace. */
@RestController
@RequestMapping(
    "/api/v1/projects/{projectId}/push-quality/golden-datasets"
)
public final class PushGoldenDatasetValueController {

    private final PushGoldenDatasetValueService values;

    public PushGoldenDatasetValueController(
        PushGoldenDatasetValueService values
    ) {
        this.values = values;
    }

    @GetMapping("/{goldenDatasetId}/items")
    public Mono<ResponseEntity<PushGoldenDatasetValueService.Page>> list(
        @PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId,
        @RequestParam(defaultValue = "0") int offset,
        @RequestParam(defaultValue = "100") int limit
    ) {
        return values.list(projectId, goldenDatasetId, offset, limit)
            .map(page -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(page));
    }
}
