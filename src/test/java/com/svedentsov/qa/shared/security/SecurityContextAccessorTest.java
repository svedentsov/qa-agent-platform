package com.svedentsov.qa.shared.security;

import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.util.List;

class SecurityContextAccessorTest {

    private final SecurityContextAccessor accessor = new SecurityContextAccessor("");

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
    void shouldFailClosedWithoutIdentityAndReturnNoAuthorities() {
        StepVerifier.create(accessor.getCurrentUsername())
                .expectError(IllegalStateException.class)
                .verify();

        StepVerifier.create(accessor.getCurrentRoles())
                .expectNext(List.of())
                .verifyComplete();
    }

    @Test
    void shouldRunOperationAsExplicitBackgroundIdentity() {
        SecurityContextAccessor strictAccessor = new SecurityContextAccessor("");

        ServiceIdentity worker = ServiceIdentity.named("artifact-worker", List.of());
        StepVerifier.create(strictAccessor.runAs(worker, strictAccessor.getCurrentUsername()))
                .expectNext("artifact-worker")
                .verifyComplete();

        StepVerifier.create(strictAccessor.runAs(worker, strictAccessor.getCurrentUserId()))
                .expectNext("service:artifact-worker")
                .verifyComplete();

        StepVerifier.create(strictAccessor.runAs(worker, strictAccessor.getCurrentAuthorities()))
                .expectNext(List.of())
                .verifyComplete();
    }

    @Test
    void shouldFailUsernameResolutionWhenIdentityAndFallbackAreMissing() {
        SecurityContextAccessor strictAccessor = new SecurityContextAccessor("");

        StepVerifier.create(strictAccessor.getCurrentUsername())
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("Authenticated current user"))
                .verify();
    }
}
