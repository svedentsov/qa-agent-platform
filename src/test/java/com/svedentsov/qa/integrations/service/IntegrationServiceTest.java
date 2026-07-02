package com.svedentsov.qa.integrations.service;

import com.svedentsov.qa.integrations.api.dto.IntegrationDto;
import com.svedentsov.qa.integrations.domain.IntegrationConfig;
import com.svedentsov.qa.integrations.domain.IntegrationRepository;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogService;
import com.svedentsov.qa.shared.security.EncryptionService;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IntegrationServiceTest {

    @Test
    void createOrUpdateInvalidatesAgentCapabilityCatalogForIntegrationType() {
        IntegrationRepository repository = mock(IntegrationRepository.class);
        EncryptionService encryptionService = mock(EncryptionService.class);
        AgentCapabilityCatalogService catalogService = mock(AgentCapabilityCatalogService.class);
        IntegrationService service = new IntegrationService(
                repository,
                encryptionService,
                mock(WebClient.Builder.class),
                catalogService
        );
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
                true
        );

        when(encryptionService.encrypt("secret")).thenReturn("encrypted");
        when(repository.save(any(IntegrationConfig.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.createOrUpdate(request))
                .expectNextMatches(response -> "JIRA".equals(response.type()))
                .verifyComplete();

        verify(catalogService).invalidateIntegration("JIRA");
    }

    @Test
    void deleteInvalidatesAgentCapabilityCatalogForDeletedIntegrationType() {
        IntegrationRepository repository = mock(IntegrationRepository.class);
        AgentCapabilityCatalogService catalogService = mock(AgentCapabilityCatalogService.class);
        IntegrationService service = new IntegrationService(
                repository,
                mock(EncryptionService.class),
                mock(WebClient.Builder.class),
                catalogService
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
}
