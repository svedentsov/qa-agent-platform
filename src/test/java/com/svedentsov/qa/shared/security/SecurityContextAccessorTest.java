package com.svedentsov.qa.shared.security;

import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.util.List;

class SecurityContextAccessorTest {

    private final SecurityContextAccessor accessor = new SecurityContextAccessor("fallback-user");

    @Test
    void shouldReadIdentityFromReactorContext() {
        RequestIdentity identity = new RequestIdentity(
                "qa.lead@example.test",
                "u-42",
                List.of("ROLE_ADMIN"),
                List.of("AGENTOPS_VIEW")
        );

        StepVerifier.create(accessor.getCurrentUsername()
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .expectNext("qa.lead@example.test")
                .verifyComplete();

        StepVerifier.create(accessor.getCurrentAuthorities()
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .expectNext(List.of("ROLE_ADMIN", "AGENTOPS_VIEW"))
                .verifyComplete();
    }

    @Test
    void shouldReturnNeutralFallbackWithoutRolesWhenContextIsMissing() {
        StepVerifier.create(accessor.getCurrentUsername())
                .expectNext("fallback-user")
                .verifyComplete();

        StepVerifier.create(accessor.getCurrentRoles())
                .expectNext(List.of())
                .verifyComplete();
    }

    @Test
    void shouldRunOperationAsExplicitBackgroundIdentity() {
        SecurityContextAccessor strictAccessor = new SecurityContextAccessor("");

        StepVerifier.create(strictAccessor.runAs("artifact-worker", strictAccessor.getCurrentUsername()))
                .expectNext("artifact-worker")
                .verifyComplete();

        StepVerifier.create(strictAccessor.runAs("artifact-worker", strictAccessor.getCurrentAuthorities()))
                .expectNext(List.of())
                .verifyComplete();
    }

    @Test
    void shouldFailUsernameResolutionWhenIdentityAndFallbackAreMissing() {
        SecurityContextAccessor strictAccessor = new SecurityContextAccessor("");

        StepVerifier.create(strictAccessor.getCurrentUsername())
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("Требуется идентификатор текущего пользователя"))
                .verify();
    }
}
