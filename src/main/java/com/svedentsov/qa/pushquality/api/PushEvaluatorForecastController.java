package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorForecastService;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorForecastContracts.Forecast;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/forecast")
public final class PushEvaluatorForecastController {
    private final PushEvaluatorForecastService service;
    public PushEvaluatorForecastController(PushEvaluatorForecastService service) { this.service = service; }

    @GetMapping
    @Operation(operationId = "getPushEvaluatorForecast")
    public Mono<ResponseEntity<Forecast>> forecast(@PathVariable UUID projectId, @PathVariable String evaluatorCode,
        @RequestParam UUID evaluatorVersionId, @RequestParam UUID profileDraftId, @RequestParam long draftRevision,
        @RequestParam Instant from, @RequestParam Instant to, @RequestParam(defaultValue = "100") int limit) {
        return service.forecast(projectId, evaluatorCode, evaluatorVersionId, profileDraftId, draftRevision, from, to, limit)
            .map(value -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value));
    }
}
