package com.svedentsov.qa.pushquality.application.port.identity;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Project access decisions and views visible to Push Quality.
 */
public interface PushProjectAccessPort {

    /**
     * Emits the trusted actor only after the canonical project policy grants access.
     */
    Mono<PushActor> requireProjectAccess(UUID projectId);

    /**
     * Lists active projects filtered by the canonical platform visibility policy.
     */
    Flux<PushProjectView> accessibleActiveProjects();
}
