package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorHistoryService;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorHistoryContracts.Page;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/** Additive mixed history; /executions stays profile-only for existing V1/fleet consumers. */
@RestController
@Validated
@RequestMapping("/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/history")
@Tag(name = "Push Evaluator Library")
public class PushEvaluatorHistoryController {
    private final PushEvaluatorHistoryService service;
    public PushEvaluatorHistoryController(PushEvaluatorHistoryService service) { this.service = service; }

    @GetMapping(produces = "application/json")
    @Operation(operationId = "listPushEvaluatorHistory")
    public Mono<ResponseEntity<Page>> list(@PathVariable UUID projectId, @PathVariable String evaluatorCode,
        @RequestParam(required = false) Integer version, @RequestParam(required = false) UUID evaluatorVersionId,
        @RequestParam(required = false) String status, @RequestParam(required = false) String type,
        @RequestParam(required = false) UUID profileId, @RequestParam(required = false) UUID runId,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
        @RequestParam(required = false) String cursor, @RequestParam(defaultValue = "25") @Min(1) @Max(100) int limit) {
        return service.list(new PushEvaluatorHistoryService.Request(projectId, evaluatorCode, version, evaluatorVersionId, status,
            type, profileId, runId, from, to, cursor, limit)).map(page -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(page));
    }
}
