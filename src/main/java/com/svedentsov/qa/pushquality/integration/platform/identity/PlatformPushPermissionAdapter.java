package com.svedentsov.qa.pushquality.integration.platform.identity;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

/**
 * Keeps the platform IAM decision, denial evidence, and admin checks authoritative.
 */
@Component
public final class PlatformPushPermissionAdapter implements PushPermissionPort {

    private final PermissionDecisionService decisions;

    public PlatformPushPermissionAdapter(PermissionDecisionService decisions) {
        this.decisions = Objects.requireNonNull(decisions, "decisions");
    }

    @Override
    public Mono<Boolean> can(String permission) {
        return decisions.can(permission);
    }

    @Override
    public Mono<Void> require(String permission) {
        return decisions.require(permission);
    }

    @Override
    public Mono<Void> requireAdminControlPlane(String permission) {
        return decisions.requireAdminControlPlane(permission);
    }
}
