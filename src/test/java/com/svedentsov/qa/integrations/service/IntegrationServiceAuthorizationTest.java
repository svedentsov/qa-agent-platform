package com.svedentsov.qa.integrations.service;

import com.svedentsov.qa.integrations.api.dto.IntegrationDto;
import com.svedentsov.qa.integrations.domain.IntegrationConfig;
import com.svedentsov.qa.integrations.domain.IntegrationRepository;
import com.svedentsov.qa.integrations.security.IntegrationAccessPolicy;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogService;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.EncryptionService;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.shared.security.outbound.OutboundUriPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IntegrationServiceAuthorizationTest {

    private IntegrationRepository repository;
    private EncryptionService encryptionService;
    private PermissionDecisionService permissions;
    private SecurityContextAccessor securityContext;
    private OutboundUriPolicy outboundUriPolicy;
    private AgentCapabilityCatalogService catalogService;
    private IntegrationService service;

    @BeforeEach
    void setUp() {
        repository = mock(IntegrationRepository.class);
        encryptionService = mock(EncryptionService.class);
        permissions = mock(PermissionDecisionService.class);
        securityContext = mock(SecurityContextAccessor.class);
        outboundUriPolicy = mock(OutboundUriPolicy.class);
        catalogService = mock(AgentCapabilityCatalogService.class);

        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(outboundUriPolicy.requireAllowed(anyString(), anyString()))
                .thenAnswer(invocation -> Mono.just(URI.create(invocation.getArgument(0))));

        service = new IntegrationService(
                repository,
                encryptionService,
                mock(WebClient.Builder.class),
                catalogProvider(catalogService),
                permissions,
                securityContext,
                new IntegrationAccessPolicy(),
                outboundUriPolicy
        );
        service.configureRuntimeSourceReceipts(AuditRuntimeSourceReceiptWriter.noopForIsolatedTests());
    }

    @Test
    void filtersViewedIntegrationsByConfiguredAccessRoles() {
        RequestIdentity user = identity("USER", IamPermissionCatalog.INTEGRATION_VIEW);
        when(securityContext.getCurrentTrustedIdentity()).thenReturn(Mono.just(user));
        when(repository.findAll()).thenReturn(Flux.just(
                config("Visible", "USER", "cipher-1"),
                config("Hidden", "ADMIN", "cipher-2")
        ));

        StepVerifier.create(service.getAll())
                .assertNext(dto -> {
                    assertThat(dto.name()).isEqualTo("Visible");
                    assertThat(dto.token()).isEmpty();
                    assertThat(dto.preserveToken()).isTrue();
                })
                .verifyComplete();
    }

    @Test
    void deniesMutationBeforeRepositoryAndOutboundPolicy() {
        when(permissions.require(IamPermissionCatalog.INTEGRATION_MANAGE))
                .thenReturn(Mono.error(new AccessDeniedException("denied")));

        StepVerifier.create(service.createOrUpdate(request(null, false, "new-secret")))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(repository, never()).findById(any(UUID.class));
        verify(repository, never()).save(any());
        verify(outboundUriPolicy, never()).requireAllowed(anyString(), anyString());
    }

    @Test
    void connectionCheckDoesNotConvertAuthorizationDenialIntoFalse() {
        when(permissions.require(IamPermissionCatalog.INTEGRATION_MANAGE))
                .thenReturn(Mono.error(new AccessDeniedException("denied")));

        StepVerifier.create(service.checkConnection(request(null, false, "")))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(outboundUriPolicy, never()).requireAllowed(anyString(), anyString());
    }

    @Test
    void preservesExistingTokenOnlyWhenExplicitlyRequested() {
        UUID id = UUID.randomUUID();
        IntegrationConfig existing = config("Existing", "ADMIN", "cipher-existing");
        existing.setId(id);
        when(repository.findById(id)).thenReturn(Mono.just(existing));
        when(repository.save(existing)).thenReturn(Mono.just(existing));

        StepVerifier.create(service.createOrUpdate(request(id, true, "")))
                .assertNext(dto -> {
                    assertThat(dto.preserveToken()).isTrue();
                    assertThat(existing.getEncryptedToken()).isEqualTo("cipher-existing");
                })
                .verifyComplete();

        verify(encryptionService, never()).encrypt(anyString());
    }

    @Test
    void rejectsPreserveTokenForNewIntegration() {
        StepVerifier.create(service.createOrUpdate(request(null, true, "")))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("does not exist"))
                .verify();

        verify(repository, never()).save(any());
    }

    private IntegrationDto request(UUID id, boolean preserveToken, String token) {
        return new IntegrationDto(
                id,
                "Confluence",
                "CONFLUENCE",
                "https://docs.example.test",
                "Docs",
                "BASIC",
                "qa@example.test",
                token,
                "daily",
                100,
                null,
                "{}",
                "ADMIN",
                preserveToken,
                true
        );
    }

    private IntegrationConfig config(String name, String roles, String encryptedToken) {
        return IntegrationConfig.builder()
                .id(UUID.randomUUID())
                .name(name)
                .type(IntegrationConfig.IntegrationType.CONFLUENCE)
                .baseUrl("https://docs.example.test")
                .authMethod(IntegrationConfig.AuthMethod.BASIC)
                .encryptedToken(encryptedToken)
                .accessRoles(roles)
                .isActive(true)
                .build();
    }

    private RequestIdentity identity(String role, String... permission) {
        return RequestIdentity.authenticated(
                "user",
                "user-1",
                List.of(role),
                List.of(permission),
                List.of(),
                List.of()
        );
    }

    @SuppressWarnings("unchecked")
    private ObjectProvider<AgentCapabilityCatalogService> catalogProvider(
            AgentCapabilityCatalogService value
    ) {
        ObjectProvider<AgentCapabilityCatalogService> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(value);
        return provider;
    }
}
