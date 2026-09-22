package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushProfileAuditContracts.PushProfileAuditPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_READ;
import static org.mockito.Mockito.*;

class PushProfileAuditServiceTest {
    private final UUID project = UUID.randomUUID();
    private final UUID family = UUID.randomUUID();
    private final PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
    private final PushPermissionPort permissions = mock(PushPermissionPort.class);
    private final PushProfileAuditPort audits = mock(PushProfileAuditPort.class);
    private final PushProfileAuditService service = new PushProfileAuditService(projects, permissions, audits);

    @BeforeEach
    void authorize() {
        when(projects.requireProjectAccess(project)).thenReturn(Mono.just(mock(PushActor.class)));
        when(permissions.require(PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_EVALUATION_READ)).thenReturn(Mono.empty());
    }

    @Test
    void readsExactScopedPageOnlyAfterAuthorization() {
        var page = new PushProfileAuditPage(project, family, 3, 20, 0, 0, List.of());
        when(audits.list(project, family, 3, 20)).thenReturn(Mono.just(page));
        StepVerifier.create(service.list(project, family, 3, 20)).expectNext(page).verifyComplete();
        var order = inOrder(projects, permissions, audits);
        order.verify(projects).requireProjectAccess(project);
        order.verify(permissions).require(PUSH_QUALITY_PROFILE_READ);
        order.verify(permissions).require(PUSH_QUALITY_EVALUATION_READ);
        order.verify(audits).list(project, family, 3, 20);
    }

    @ParameterizedTest
    @ValueSource(strings = {"project", "profile", "evaluation"})
    void refusesQueriesWhenAnyAccessCheckFails(String boundary) {
        var denied = new IllegalStateException("denied");
        switch (boundary) {
            case "project" -> when(projects.requireProjectAccess(project)).thenReturn(Mono.error(denied));
            case "profile" -> when(permissions.require(PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.error(denied));
            default -> when(permissions.require(PUSH_QUALITY_EVALUATION_READ)).thenReturn(Mono.error(denied));
        }
        StepVerifier.create(service.list(project, family, 0, 20)).expectErrorMatches(error -> error == denied).verify();
        verifyNoInteractions(audits);
    }

    @ParameterizedTest
    @CsvSource({"-1,20", "0,0", "0,-1", "0,201"})
    void rejectsInvalidPageWindows(int page, int size) {
        StepVerifier.create(service.list(project, family, page, size))
            .expectErrorMatches(error -> error instanceof PushQualityFailure failure
                && failure.kind() == PushQualityFailure.FailureKind.BAD_REQUEST).verify();
        verifyNoInteractions(audits);
    }
}
