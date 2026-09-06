package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorMappingSourceReader;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorMappingPreviewContracts.SourceItemsPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/revisions/{revisionId}/input-items")
@Tag(name = "Push Evaluator Library")
public final class PushEvaluatorMappingSourceController {
    private final PushEvaluatorMappingSourceReader sources;

    public PushEvaluatorMappingSourceController(PushEvaluatorMappingSourceReader sources) { this.sources = Objects.requireNonNull(sources); }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "listPushEvaluatorMappingSourceItems")
    public Mono<ResponseEntity<SourceItemsPage>> list(@PathVariable UUID projectId, @PathVariable UUID datasetId,
        @PathVariable UUID revisionId, @RequestParam(defaultValue = "0") int afterOrdinal,
        @RequestParam(defaultValue = "25") int limit) {
        return sources.listMetadata(projectId, datasetId, revisionId, afterOrdinal, limit)
            .map(page -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(page));
    }
}
