package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .Scorecard;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface PushAgentOpsScorecardQueryPort {

    Mono<Scorecard> find(UUID projectId, UUID runId);
}
