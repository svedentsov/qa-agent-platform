package com.svedentsov.qa.integrations.service;

import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import com.svedentsov.qa.integrations.api.dto.IntegrationDto;
import com.svedentsov.qa.integrations.domain.IntegrationConfig;
import com.svedentsov.qa.integrations.domain.IntegrationRepository;
import com.svedentsov.qa.integrations.security.IntegrationAccessPolicy;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogService;
import com.svedentsov.qa.shared.security.EncryptionService;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.shared.security.outbound.OutboundUriPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.net.URI;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IntegrationServiceTest {

    @Test
    void createOrUpdateInvalidatesAgentCapabilityCatalogForIntegrationType() {
        IntegrationRepository repository = mock(IntegrationRepository.class);
        EncryptionService encryptionService = mock(EncryptionService.class);
        AgentCapabilityCatalogService catalogService = mock(AgentCapabilityCatalogService.class);
        ObjectProvider<AgentCapabilityCatalogService> catalogServiceProvider = catalogServiceProvider(catalogService);
        PermissionDecisionService permissions = allowingPermissions();
        OutboundUriPolicy outboundUriPolicy = allowingOutboundPolicy();
        IntegrationService service = new IntegrationService(
                repository,
                encryptionService,
                mock(WebClient.Builder.class),
                catalogServiceProvider,
                permissions,
                mock(SecurityContextAccessor.class),
                new IntegrationAccessPolicy(),
                outboundUriPolicy
        );
        AtomicReference<AuditRuntimeSourceReceipt> receipt = new AtomicReference<>();
        AtomicReference<ConfigurationCall> canonical = new AtomicReference<>();
        service.configureRuntimeSourceReceipts(value ->
                Mono.fromRunnable(() -> receipt.set(value))
        );
        service.configureCanonicalAuditProducer(recordingCanonical(canonical));
        IntegrationDto request = new IntegrationDto(
                null,
                "Main Jira",
                "JIRA",
                "https://jira.example",
                "Jira test",
                "API_KEY",
                "qa",
                "secret",
                "daily",
                100,
                null,
                "{}",
                "QA",
                false,
                true
        );

        when(encryptionService.encrypt("secret")).thenReturn("encrypted");
        UUID integrationId = UUID.randomUUID();
        when(repository.save(any(IntegrationConfig.class))).thenAnswer(invocation -> {
            IntegrationConfig value = invocation.getArgument(0);
            value.setId(integrationId);
            return Mono.just(value);
        });

        StepVerifier.create(service.createOrUpdate(request))
                .expectNextMatches(response -> "JIRA".equals(response.type()))
                .verifyComplete();

        verify(catalogService).invalidateIntegration("JIRA");
        assertThat(receipt.get()).isNotNull();
        assertThat(canonical.get()).isNotNull();
        assertThat(receipt.get().producerId()).isEqualTo("integration-boundary");
        assertThat(receipt.get().expectedEventType())
                .isEqualTo("integration.configuration.updated");
        assertThat(receipt.get().sourceRecordId()).isEqualTo(canonical.get().id().toString());
        assertThat(receipt.get().occurredAt()).isEqualTo(canonical.get().occurredAt());
        assertThat(canonical.get().integrationId()).isEqualTo(integrationId);
    }

    @Test
    void deleteInvalidatesAgentCapabilityCatalogForDeletedIntegrationType() {
        IntegrationRepository repository = mock(IntegrationRepository.class);
        AgentCapabilityCatalogService catalogService = mock(AgentCapabilityCatalogService.class);
        ObjectProvider<AgentCapabilityCatalogService> catalogServiceProvider = catalogServiceProvider(catalogService);
        IntegrationService service = new IntegrationService(
                repository,
                mock(EncryptionService.class),
                mock(WebClient.Builder.class),
                catalogServiceProvider,
                allowingPermissions(),
                mock(SecurityContextAccessor.class),
                new IntegrationAccessPolicy(),
                allowingOutboundPolicy()
        );
        service.configureRuntimeSourceReceipts(
                AuditRuntimeSourceReceiptWriter.noopForIsolatedTests()
        );
        UUID id = UUID.randomUUID();
        IntegrationConfig config = new IntegrationConfig();
        config.setId(id);
        config.setType(IntegrationConfig.IntegrationType.CONFLUENCE);

        when(repository.findById(id)).thenReturn(Mono.just(config));
        when(repository.deleteById(id)).thenReturn(Mono.empty());

        StepVerifier.create(service.delete(id))
                .verifyComplete();

        verify(catalogService).invalidateIntegration("CONFLUENCE");
    }

    @SuppressWarnings("unchecked")
    private static ObjectProvider<AgentCapabilityCatalogService> catalogServiceProvider(
            AgentCapabilityCatalogService catalogService
    ) {
        ObjectProvider<AgentCapabilityCatalogService> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(catalogService);
        return provider;
    }

    private static IntegrationCanonicalAuditProducer recordingCanonical(
            AtomicReference<ConfigurationCall> target
    ) {
        return new IntegrationCanonicalAuditProducer() {
            @Override
            public Mono<Void> configurationUpdated(
                    UUID mutationId,
                    Instant occurredAt,
                    UUID integrationId,
                    String integrationType,
                    boolean before,
                    boolean after
            ) {
                return Mono.fromRunnable(() -> target.set(new ConfigurationCall(
                        mutationId, occurredAt, integrationId
                )));
            }

            @Override
            public Mono<Void> deliveryCompleted(
                    UUID attemptId,
                    Instant occurredAt,
                    UUID integrationId,
                    String integrationType
            ) {
                return Mono.empty();
            }

            @Override
            public Mono<Void> deliveryFailed(
                    UUID attemptId,
                    Instant occurredAt,
                    UUID integrationId,
                    String integrationType,
                    String failureCode
            ) {
                return Mono.empty();
            }
        };
    }

    private record ConfigurationCall(UUID id, Instant occurredAt, UUID integrationId) {
    }

    private static PermissionDecisionService allowingPermissions() {
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        return permissions;
    }

    private static OutboundUriPolicy allowingOutboundPolicy() {
        OutboundUriPolicy policy = mock(OutboundUriPolicy.class);
        when(policy.requireAllowed(anyString(), anyString()))
                .thenAnswer(invocation -> Mono.just(URI.create(invocation.getArgument(0))));
        return policy;
    }
}
