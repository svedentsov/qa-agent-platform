package com.svedentsov.qa.monitoring;

import com.svedentsov.qa.monitoring.AuditLoggingService.AuditLoggingService;
import com.svedentsov.qa.monitoring.domain.RagAuditLogRepository;
import com.svedentsov.qa.monitoring.model.RagAuditLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditLoggingServiceTest {

    @Mock
    private RagAuditLogRepository repository;

    @Test
    void rejectsAnExplicitCallWhenProjectScopeIsMissing() {
        AuditLoggingService service = new AuditLoggingService(repository);

        StepVerifier.create(service.logInteraction(
                        null, "request-1", UUID.randomUUID(), UUID.randomUUID(), "query",
                        List.of(), "prompt", "answer", List.of()))
                .expectErrorMessage("RAG_AUDIT_PROJECT_SCOPE_REQUIRED")
                .verify();

        verify(repository, never()).save(any(RagAuditLog.class));
    }

    @Test
    void persistsOnlyTheExplicitTrustedProjectScope() {
        UUID projectId = UUID.randomUUID();
        when(repository.save(any(RagAuditLog.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        AuditLoggingService service = new AuditLoggingService(repository);

        StepVerifier.create(service.logInteraction(
                        projectId,
                        "request-2", UUID.randomUUID(), UUID.randomUUID(), "query",
                        List.of(), "prompt", "answer", List.of()))
                .verifyComplete();

        ArgumentCaptor<RagAuditLog> captor = ArgumentCaptor.forClass(RagAuditLog.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getProjectId()).isEqualTo(projectId);
    }
}
