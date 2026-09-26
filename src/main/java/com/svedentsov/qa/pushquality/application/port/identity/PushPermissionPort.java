package com.svedentsov.qa.pushquality.application.port.identity;

import reactor.core.publisher.Mono;

/**
 * Permission decisions required by Push Quality use cases.
 */
public interface PushPermissionPort {

    Mono<Boolean> can(String permission);

    Mono<Void> require(String permission);

    Mono<Void> requireAdminControlPlane(String permission);
}
