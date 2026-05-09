package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Service
@RequiredArgsConstructor
public class AgentOpsActorResolver {

    private final SecurityContextAccessor securityContextAccessor;

    public Mono<String> resolve(String explicitActor) {
        return securityContextAccessor.resolveActor(explicitActor);
    }
}
