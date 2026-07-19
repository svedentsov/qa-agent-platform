package com.svedentsov.qa.iam.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agenttesting.application.service.AgentTestbenchProgressService;
import com.svedentsov.qa.agenttesting.application.service.AgentTestbenchService;
import com.svedentsov.qa.ingestion.api.dto.DocumentIngestionRequest;
import com.svedentsov.qa.ingestion.domain.DocumentIngestionService;
import com.svedentsov.qa.ingestion.domain.DocumentJobRepository;
import com.svedentsov.qa.ingestion.domain.DocumentProcessingWorker;
import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import com.svedentsov.qa.shared.resilience.ResourceGuardService;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UserInitiatedBackgroundAuthorizationTest {

    @Test
    void testbenchDoesNotDetachRunWhenSnapshotIsStale() {
        BackgroundTaskSupervisor supervisor = mock(BackgroundTaskSupervisor.class);
        BackgroundAuthorizationService authorizationService = mock(BackgroundAuthorizationService.class);
        AgentTestbenchService service = new AgentTestbenchService(
                mock(DatabaseClient.class),
                new ObjectMapper().findAndRegisterModules(),
                new AgentTestbenchProgressService(),
                supervisor,
                authorizationService
        );
        when(authorizationService.captureLease(any(), any()))
                .thenReturn(Mono.error(new StaleBackgroundAuthorizationException()));

        StepVerifier.create(service.executeRunAsync(UUID.randomUUID()))
                .expectError(StaleBackgroundAuthorizationException.class)
                .verify();

        verifyNoInteractions(supervisor);
    }

    @Test
    void documentIngestionDoesNotPersistOrDetachJobWhenSnapshotIsStale() {
        DocumentJobRepository repository = mock(DocumentJobRepository.class);
        BackgroundTaskSupervisor supervisor = mock(BackgroundTaskSupervisor.class);
        BackgroundAuthorizationService authorizationService = mock(BackgroundAuthorizationService.class);
        DocumentIngestionService service = new DocumentIngestionService(
                repository,
                mock(DocumentProcessingWorker.class),
                mock(ResourceGuardService.class),
                supervisor,
                authorizationService
        );
        when(authorizationService.captureLease(any(), any()))
                .thenReturn(Mono.error(new StaleBackgroundAuthorizationException()));

        StepVerifier.create(service.scheduleDocumentIngestion(new DocumentIngestionRequest(
                        "requirements.md",
                        "Требования к авторизации",
                        Map.of(),
                        false,
                        List.of("ROLE_USER"),
                        Map.of())))
                .expectError(StaleBackgroundAuthorizationException.class)
                .verify();

        verify(repository, never()).save(any());
        verifyNoInteractions(supervisor);
    }
}
