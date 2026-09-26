package com.svedentsov.qa.pushquality.integration.platform.identity;

import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PlatformPushActorAdapterTest {

    private final SecurityContextAccessor securityContext = mock(SecurityContextAccessor.class);
    private final PlatformPushActorAdapter adapter = new PlatformPushActorAdapter(securityContext);

    @Test
    void mapsTrustedUserIdAndUsernameWithoutLosingEitherField() {
        when(securityContext.getCurrentTrustedIdentity()).thenReturn(Mono.just(
            RequestIdentity.authenticated(
                "trusted-name", "trusted-id", List.of(), List.of(), List.of(), List.of())));

        StepVerifier.create(adapter.requireCurrentActor())
            .assertNext(actor -> assertThat(actor)
                .isEqualTo(new PushActor(
                    "trusted-id",
                    Optional.ofNullable("trusted-name"),
                    PushActor.TrustLevel.AUTHENTICATED
                )))
            .verifyComplete();

        verify(securityContext).getCurrentTrustedIdentity();
    }

    @Test
    void preservesTrustedUserIdWhenUsernameIsAbsent() {
        when(securityContext.getCurrentTrustedIdentity()).thenReturn(Mono.just(
            RequestIdentity.serverFixed(
                null, "trusted-id", List.of(), List.of(), List.of(), List.of())));

        StepVerifier.create(adapter.requireCurrentActor())
            .assertNext(actor -> assertThat(actor)
                .isEqualTo(new PushActor(
                    "trusted-id",
                    Optional.empty(),
                    PushActor.TrustLevel.SERVER_FIXED
                )))
            .verifyComplete();
    }

    @Test
    void rejectsMissingTrustedIdentityAndPreservesAuthenticatedGlobalIdentityWithoutActorId() {
        when(securityContext.getCurrentTrustedIdentity()).thenReturn(Mono.empty());
        StepVerifier.create(adapter.requireCurrentActor())
            .expectError(AccessDeniedException.class)
            .verify();

        when(securityContext.getCurrentTrustedIdentity()).thenReturn(Mono.just(
            RequestIdentity.authenticated(
                null, null, List.of("ADMIN"), List.of(), List.of(), List.of())));
        StepVerifier.create(adapter.requireCurrentActor())
            .assertNext(actor -> assertThat(actor)
                .isEqualTo(new PushActor(
                    null,
                    Optional.empty(),
                    PushActor.TrustLevel.AUTHENTICATED
                )))
            .verifyComplete();
    }
}
