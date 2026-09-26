package com.svedentsov.qa.pushquality.integration.platform.identity;

import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushActorPort;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.Optional;

/**
 * Adapts the platform's trusted identity context to the Push Quality actor contract.
 */
@Component
public final class PlatformPushActorAdapter implements PushActorPort {

    private final SecurityContextAccessor securityContext;

    public PlatformPushActorAdapter(SecurityContextAccessor securityContext) {
        this.securityContext = Objects.requireNonNull(securityContext, "securityContext");
    }

    @Override
    public Mono<PushActor> requireCurrentActor() {
        return securityContext.getCurrentTrustedIdentity()
            .switchIfEmpty(Mono.error(new AccessDeniedException("A trusted actor is required")))
            .map(PlatformPushActorAdapter::fromTrustedIdentity);
    }

    static PushActor fromTrustedIdentity(RequestIdentity identity) {
        Objects.requireNonNull(identity, "identity");
        RequestIdentity.TrustLevel trustLevel = Objects.requireNonNull(
            identity.trustLevel(),
            "trustLevel"
        );
        return new PushActor(
            identity.userId(),
            Optional.ofNullable(identity.username()),
            PushActor.TrustLevel.valueOf(trustLevel.name())
        );
    }
}
