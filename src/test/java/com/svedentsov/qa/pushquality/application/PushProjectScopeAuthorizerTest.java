package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushProjectAccessPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushProjectView;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PushProjectScopeAuthorizerTest {

    private final PushProjectAccessPort projectAccess = mock(PushProjectAccessPort.class);
    private final PushProjectScopeAuthorizer authorizer =
        new PushProjectScopeAuthorizer(projectAccess);

    @Test
    void delegatesProjectAuthorizationAndReturnsOwnedActorContract() {
        UUID projectId = UUID.randomUUID();
        PushActor actor = new PushActor(
            "actor-id",
            Optional.ofNullable("actor-name"),
            PushActor.TrustLevel.AUTHENTICATED);
        when(projectAccess.requireProjectAccess(projectId)).thenReturn(Mono.just(actor));

        StepVerifier.create(authorizer.requireProjectAccess(projectId))
            .assertNext(actual -> assertThat(actual).isEqualTo(actor))
            .verifyComplete();

        verify(projectAccess).requireProjectAccess(projectId);
    }

    @Test
    void delegatesVisibleProjectListingAsMinimalOwnedViews() {
        PushProjectView view = new PushProjectView(UUID.randomUUID(), "visible-project");
        when(projectAccess.accessibleActiveProjects()).thenReturn(Flux.just(view));

        StepVerifier.create(authorizer.accessibleActiveProjects())
            .assertNext(actual -> assertThat(actual).isEqualTo(view))
            .verifyComplete();

        verify(projectAccess).accessibleActiveProjects();
    }
}
