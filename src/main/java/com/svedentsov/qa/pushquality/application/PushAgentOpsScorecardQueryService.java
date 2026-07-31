package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .Scorecard;
import com.svedentsov.qa.shared.exception.NotFoundException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * Exposes one exact Push Quality scorecard without granting global AgentOps
 * visibility.
 */
@Service
public final class PushAgentOpsScorecardQueryService {

    private static final String SCORECARD_NOT_FOUND =
            "Push Quality scorecard not found";

    private final PushProjectScopeAuthorizer authorizer;
    private final PushAgentOpsScorecardQueryPort scorecards;

    public PushAgentOpsScorecardQueryService(
            PushProjectScopeAuthorizer authorizer,
            PushAgentOpsScorecardQueryPort scorecards
    ) {
        this.authorizer = Objects.requireNonNull(
                authorizer,
                "authorizer"
        );
        this.scorecards = Objects.requireNonNull(scorecards, "scorecards");
    }

    public Mono<Scorecard> get(UUID projectId, UUID runId) {
        if (projectId == null || runId == null) {
            return notFound();
        }
        return authorizer.requireProjectAccess(projectId)
                .then(Mono.defer(() -> scorecards.find(projectId, runId)))
                .switchIfEmpty(notFound());
    }

    private static <T> Mono<T> notFound() {
        return Mono.error(new NotFoundException(SCORECARD_NOT_FOUND));
    }
}
