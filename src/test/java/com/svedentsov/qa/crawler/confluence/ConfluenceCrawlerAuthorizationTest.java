package com.svedentsov.qa.crawler.confluence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.crawler.confluence.tool.ConfluenceApiClient;
import com.svedentsov.qa.crawler.confluence.tool.ConfluenceToMarkdownConverter;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.indexing.IndexingPipelineService;
import com.svedentsov.qa.integrations.domain.IntegrationConfig;
import com.svedentsov.qa.integrations.domain.IntegrationRepository;
import com.svedentsov.qa.integrations.security.IntegrationAccessPolicy;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.EncryptionService;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConfluenceCrawlerAuthorizationTest {

    private IntegrationRepository repository;
    private EncryptionService encryptionService;
    private PermissionDecisionService permissions;
    private SecurityContextAccessor securityContext;
    private ConfluenceCrawlerService service;

    @BeforeEach
    void setUp() {
        repository = mock(IntegrationRepository.class);
        encryptionService = mock(EncryptionService.class);
        permissions = mock(PermissionDecisionService.class);
        securityContext = mock(SecurityContextAccessor.class);
        service = new ConfluenceCrawlerService(
                mock(ConfluenceApiClient.class),
                mock(IndexingPipelineService.class),
                repository,
                encryptionService,
                mock(ConfluenceToMarkdownConverter.class),
                new ObjectMapper(),
                permissions,
                securityContext,
                new IntegrationAccessPolicy()
        );
    }

    @Test
    void deniesMismatchedAccessRoleBeforeDecryptingToken() {
        UUID integrationId = UUID.randomUUID();
        IntegrationConfig config = config(integrationId, IntegrationConfig.IntegrationType.CONFLUENCE, "ADMIN");
        when(permissions.require(IamPermissionCatalog.INTEGRATION_RUN)).thenReturn(Mono.empty());
        when(securityContext.getCurrentTrustedIdentity()).thenReturn(Mono.just(userIdentity()));
        when(repository.findById(integrationId)).thenReturn(Mono.just(config));

        StepVerifier.create(service.crawlSpaceForCurrentUser("QA", "docs", integrationId))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(encryptionService, never()).decrypt(anyString());
    }

    @Test
    void rejectsExplicitIntegrationOfWrongTypeBeforeDecryptingToken() {
        UUID integrationId = UUID.randomUUID();
        IntegrationConfig config = config(integrationId, IntegrationConfig.IntegrationType.JIRA, "USER");
        when(repository.findById(integrationId)).thenReturn(Mono.just(config));

        StepVerifier.create(service.crawlSpaceAsync("QA", "docs", integrationId))
                .expectError(ResourceNotFoundException.class)
                .verify();

        verify(encryptionService, never()).decrypt(anyString());
    }

    @Test
    void rejectsCqlControlCharactersInSpaceKey() {
        StepVerifier.create(service.crawlSpaceAsync("QA\" OR type != \"page", "docs", null))
                .expectError(IllegalArgumentException.class)
                .verify();

        verify(repository, never()).findByType(IntegrationConfig.IntegrationType.CONFLUENCE);
    }

    private IntegrationConfig config(
            UUID id,
            IntegrationConfig.IntegrationType type,
            String accessRoles
    ) {
        return IntegrationConfig.builder()
                .id(id)
                .name("Integration")
                .type(type)
                .baseUrl("https://docs.example.test")
                .authMethod(IntegrationConfig.AuthMethod.BASIC)
                .username("qa@example.test")
                .encryptedToken("ciphertext")
                .accessRoles(accessRoles)
                .isActive(true)
                .build();
    }

    private RequestIdentity userIdentity() {
        return RequestIdentity.authenticated(
                "user",
                "user-1",
                List.of("USER"),
                List.of(IamPermissionCatalog.INTEGRATION_RUN),
                List.of(),
                List.of()
        );
    }
}
