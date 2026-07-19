package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5SecurityServerProfileCatalog;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityEnvironment;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.Objects;

/** Resolves only an exact server-configured J5 environment profile. */
@Component
@ConditionalOnProperty(
    prefix = "app.agent-workflow.security-journey.sandbox",
    name = "enabled",
    havingValue = "true"
)
final class ConfiguredJ5SecurityEnvironmentBoundary implements J5SecurityEnvironmentBoundary {

    private final J5SecurityServerProfileCatalog profiles;
    private final Clock clock;

    ConfiguredJ5SecurityEnvironmentBoundary(J5SecurityServerProfileCatalog profiles) {
        this(profiles, Clock.systemUTC());
    }

    ConfiguredJ5SecurityEnvironmentBoundary(
        J5SecurityServerProfileCatalog profiles,
        Clock clock
    ) {
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public Mono<SecurityEnvironment> resolve(ResolutionCommand command) {
        return Mono.fromCallable(() -> {
            ResolutionCommand value = Objects.requireNonNull(command, "command");
            return profiles.resolve(value.allowedEnvironmentArtifactHash(), value.scope(),
                value.plan(), clock.instant()).environment();
        });
    }
}
