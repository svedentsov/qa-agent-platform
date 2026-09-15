package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PushGoldenPublicationReadServiceTest {
    private final UUID project = UUID.randomUUID(), dataset = UUID.randomUUID();
    private final PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
    private final PermissionDecisionService permissions = mock(PermissionDecisionService.class);
    private final PushGoldenPublicationReadPort reads = mock(PushGoldenPublicationReadPort.class);
    private final PushGoldenPublicationReadService service = new PushGoldenPublicationReadService(projects, permissions, reads);

    @BeforeEach
    void allow() {
        when(projects.requireProjectAccess(project)).thenReturn(
            Mono.just(new PushActor(null, Optional.empty(), PushActor.TrustLevel.CLIENT_ASSERTED))
        );
        when(permissions.require(PUSH_QUALITY_EVALUATION_READ)).thenReturn(Mono.empty());
    }

    @Test
    void rejectsProjectBeforeReadingPublication() {
        when(projects.requireProjectAccess(project)).thenReturn(Mono.error(new AccessDeniedException("PROJECT_ACCESS_DENIED")));
        assertThatThrownBy(() -> service.view(project, dataset).block()).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(reads);
    }

    @Test
    void rejectsMissingReadPermissionBeforeReadingPublication() {
        when(permissions.require(PUSH_QUALITY_EVALUATION_READ)).thenReturn(Mono.error(new AccessDeniedException("READ_ACCESS_DENIED")));
        assertThatThrownBy(() -> service.view(project, dataset).block()).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(reads);
    }

    @Test
    void missingDatasetIsExplicitNotFound() {
        when(reads.find(project, dataset)).thenReturn(Mono.empty());
        assertThatThrownBy(() -> service.view(project, dataset).block()).isInstanceOfSatisfying(PushQualityFailure.class,
            failure -> assertThat(failure.kind()).isEqualTo(PushQualityFailure.FailureKind.NOT_FOUND));
    }

    @Test
    void returnsAuthoritativeViewWithoutManufacturingPublication() {
        var view = new PushGoldenPublicationReadPort.View(project, dataset, "CHECK", "READY_TO_PUBLISH", null, null, null, null);
        when(reads.find(project, dataset)).thenReturn(Mono.just(view));
        assertThat(service.view(project, dataset).block()).isSameAs(view);
    }
}
