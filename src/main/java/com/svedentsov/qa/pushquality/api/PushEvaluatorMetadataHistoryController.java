package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorMetadataHistoryService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.time.Instant;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/metadata-history")
public final class PushEvaluatorMetadataHistoryController {
    private final PushEvaluatorMetadataHistoryService service;

    public PushEvaluatorMetadataHistoryController(PushEvaluatorMetadataHistoryService service) { this.service = service; }

    @GetMapping
    @Operation(operationId = "getPushEvaluatorMetadataHistory")
    public Mono<ResponseEntity<PushEvaluatorMetadataHistoryService.Page>> read(
        @PathVariable UUID projectId, @PathVariable String evaluatorCode,
        @RequestParam(required = false) Long beforeRevision,
        @RequestParam(required = false) Instant expectedDefinitionCreatedAt,
        @RequestParam(defaultValue = "25") int limit) {
        return service.read(projectId, evaluatorCode, beforeRevision, limit, expectedDefinitionCreatedAt)
            .map(page -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(page));
    }
}
