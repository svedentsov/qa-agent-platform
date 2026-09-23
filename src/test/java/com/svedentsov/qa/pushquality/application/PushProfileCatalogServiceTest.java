package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
    .OperationCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PushProfileCatalogServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );

    private PushProjectScopeAuthorizer projectAuthorizer;
    private PushPermissionPort permissions;
    private PushProfileCatalogService service;

    @BeforeEach
    void setUp() {
        projectAuthorizer = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PushPermissionPort.class);
        service = new PushProfileCatalogService(
            projectAuthorizer,
            permissions
        );
        when(projectAuthorizer.requireProjectAccess(PROJECT_ID))
            .thenReturn(Mono.just(identity()));
        when(permissions.require(PUSH_QUALITY_PROFILE_READ))
            .thenReturn(Mono.empty());
    }

    @Test
    void authorizesProjectAndReadPermissionBeforeReturningCatalog() {
        var catalog = service.catalog(PROJECT_ID).block();

        assertThat(catalog).isNotNull();
        assertThat(catalog.profileSchemaVersion())
            .isEqualTo("push-evaluation-profile-v2");
        assertThat(catalog.arbitraryJsonAccepted()).isFalse();
        verify(projectAuthorizer).requireProjectAccess(PROJECT_ID);
        verify(permissions).require(PUSH_QUALITY_PROFILE_READ);
    }

    @Test
    void exposesProfilePublicationAsASeparatePermission() {
        when(permissions.can(PUSH_QUALITY_PROFILE_EDIT))
            .thenReturn(Mono.just(true));
        when(permissions.can(PUSH_QUALITY_PROFILE_PUBLISH))
            .thenReturn(Mono.just(false));
        when(permissions.can(PUSH_QUALITY_DICTIONARY_EDIT))
            .thenReturn(Mono.just(true));

        var capabilities = service.capabilities(PROJECT_ID).block();

        assertThat(capabilities).isNotNull();
        assertThat(capabilities.operations())
            .extracting(operation -> operation.code())
            .containsExactly(
                OperationCode.READ_CATALOG,
                OperationCode.EDIT_PROFILE,
                OperationCode.PUBLISH_PROFILE,
                OperationCode.EDIT_PROJECT_DICTIONARIES
            );
        assertThat(capabilities.operations().get(1).allowed()).isTrue();
        assertThat(capabilities.operations().get(2).allowed()).isFalse();
        assertThat(capabilities.operations().get(2).requiredPermission())
            .isEqualTo(PUSH_QUALITY_PROFILE_PUBLISH);
        verify(permissions).can(PUSH_QUALITY_PROFILE_EDIT);
        verify(permissions).can(PUSH_QUALITY_PROFILE_PUBLISH);
        verify(permissions).can(PUSH_QUALITY_DICTIONARY_EDIT);
    }

    @Test
    void doesNotProbeCapabilitiesWhenProjectAuthorizationFails() {
        when(projectAuthorizer.requireProjectAccess(PROJECT_ID))
            .thenReturn(Mono.error(new IllegalStateException("denied")));

        service.capabilities(PROJECT_ID)
            .onErrorComplete()
            .block();

        verify(permissions, never()).require(anyString());
        verify(permissions, never()).can(anyString());
    }

    private static com.svedentsov.qa.pushquality.application.port.identity.PushActor identity() {
        return new com.svedentsov.qa.pushquality.application.port.identity.PushActor("user-id", java.util.Optional.ofNullable("user@example.test"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED);
    }
}
