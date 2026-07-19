package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import reactor.core.publisher.Mono;

final class AgentOpsActorTestFixture {

    static final String ACTOR_ID = "40000000-0000-0000-0000-000000000099";

    private AgentOpsActorTestFixture() {
    }

    static AgentOpsActorResolver authenticatedActorResolver() {
        SecurityContextAccessor accessor = new SecurityContextAccessor("") {
            @Override
            public Mono<String> resolveActor(String ignoredClientActor) {
                return Mono.just(ACTOR_ID);
            }
        };
        return new AgentOpsActorResolver(accessor);
    }
}
