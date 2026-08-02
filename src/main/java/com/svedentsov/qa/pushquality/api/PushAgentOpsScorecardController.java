package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application
        .PushAgentOpsScorecardQueryService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public final class PushAgentOpsScorecardController {

    private final PushAgentOpsScorecardQueryService scorecards;

    public PushAgentOpsScorecardController(
            PushAgentOpsScorecardQueryService scorecards
    ) {
        this.scorecards = scorecards;
    }

    @GetMapping(
            value = "/projects/{projectId}/push-evaluations/{runId}"
                    + "/agentops-scorecard",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PushAgentOpsScorecardResponse>> get(
            @PathVariable UUID projectId,
            @PathVariable UUID runId
    ) {
        return scorecards.get(projectId, runId)
                .map(PushAgentOpsScorecardResponse::from)
                .map(response -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(response));
    }
}
