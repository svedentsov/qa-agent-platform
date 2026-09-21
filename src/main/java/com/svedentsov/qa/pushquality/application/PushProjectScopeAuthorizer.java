package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushProjectAccessPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushProjectView;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Uses the platform's trusted identity and project ownership conventions while returning
 * the same safe 404 for missing and unauthorized projects.
 */
@Component
public final class PushProjectScopeAuthorizer {

    private final PushProjectAccessPort projectAccess;

    @Autowired
    public PushProjectScopeAuthorizer(PushProjectAccessPort projectAccess) {
        this.projectAccess = java.util.Objects.requireNonNull(
            projectAccess, "projectAccess");
    }

    public Mono<PushActor> requireProjectAccess(UUID projectId) {
        return projectAccess.requireProjectAccess(projectId);
    }

    public Flux<PushProjectView> accessibleActiveProjects() {
        return projectAccess.accessibleActiveProjects();
    }
}
