package com.svedentsov.qa.orchestration.memory;

import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidenceQueryPort;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentExperienceMemoryControllerScopeTest {

    @Test
    void crossScopeRecordCannotBeActivated() {
        AgentExperienceMemoryService service = mock(AgentExperienceMemoryService.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        AgentExperienceMemoryController controller = new AgentExperienceMemoryController(
                service, mock(CompletedRunEvidenceQueryPort.class), authorizer
        );
        UUID recordId = UUID.randomUUID();
        AgentExperienceRecord record = record(recordId, "tenant-b", "00000000-0000-0000-0000-000000000002");
        when(service.get(recordId)).thenReturn(Mono.just(record));
        when(authorizer.verifyStringScopes(record.getTenantId(), record.getProjectId(), null))
                .thenReturn(Mono.error(new AccessDeniedException("cross scope")));

        StepVerifier.create(controller.activate(recordId, new AgentExperienceMemoryApiDtos.ReviewRequest("attacker", "x"))
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, trusted())))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(service, never()).activate(any(), any(), any());
    }

    @Test
    void reviewActorComesFromTrustedIdentity() {
        AgentExperienceMemoryService service = mock(AgentExperienceMemoryService.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        AgentExperienceMemoryController controller = new AgentExperienceMemoryController(
                service, mock(CompletedRunEvidenceQueryPort.class), authorizer
        );
        UUID recordId = UUID.randomUUID();
        AgentExperienceRecord record = record(recordId, null, null);
        when(service.get(recordId)).thenReturn(Mono.just(record));
        when(authorizer.verifyStringScopes(null, null, null)).thenReturn(Mono.empty());
        when(authorizer.verifyGlobalScopeAllowed(false)).thenReturn(Mono.empty());
        when(service.activate(recordId, "user-42", "reviewed")).thenReturn(Mono.just(record));

        StepVerifier.create(controller.activate(
                                recordId,
                                new AgentExperienceMemoryApiDtos.ReviewRequest("attacker", "reviewed")
                        )
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, trusted())))
                .expectNextCount(1)
                .verifyComplete();

        verify(service).activate(recordId, "user-42", "reviewed");
    }

    @Test
    void extractionReusesTheRunAlreadyAuthorizedByTheController() {
        AgentExperienceMemoryService service = mock(AgentExperienceMemoryService.class);
        CompletedRunEvidenceQueryPort completedRunQuery = mock(CompletedRunEvidenceQueryPort.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        AgentExperienceMemoryController controller = new AgentExperienceMemoryController(
                service, completedRunQuery, authorizer
        );
        UUID trajectoryId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        CompletedRunEvidence completedRun = completedRun(trajectoryId, sessionId);
        AgentExperienceRecord record = record(UUID.randomUUID(), null, null);
        when(completedRunQuery.findById(trajectoryId)).thenReturn(Mono.just(completedRun));
        when(authorizer.verifyRequiredSession(sessionId)).thenReturn(Mono.empty());
        when(service.extractFromCompletedRun(completedRun)).thenReturn(Mono.just(record));

        StepVerifier.create(controller.extractTrajectory(trajectoryId))
                .expectNextCount(1)
                .verifyComplete();

        verify(completedRunQuery).findById(trajectoryId);
        verify(service).extractFromCompletedRun(completedRun);
        verify(service, never()).extractFromTrajectory(any());
    }

    private AgentExperienceRecord record(UUID id, String tenant, String project) {
        AgentExperienceRecord record = new AgentExperienceRecord();
        record.setId(id);
        record.setTenantId(tenant);
        record.setProjectId(project);
        record.setGlobalScope(false);
        return record;
    }

    private CompletedRunEvidence completedRun(UUID trajectoryId, UUID sessionId) {
        return new CompletedRunEvidence(
                trajectoryId,
                UUID.randomUUID(),
                sessionId,
                "AGENT",
                "COMPLETED",
                1,
                "final_answer",
                false,
                "user-hash",
                "assistant-hash",
                Instant.parse("2026-07-03T08:00:00Z"),
                List.of(Map.of("event", "completed")),
                "REAL",
                "VERIFIED",
                "integrity-hash",
                false,
                true,
                null,
                null,
                Map.of()
        );
    }

    private RequestIdentity trusted() {
        return RequestIdentity.authenticated(
                "alice", "user-42", List.of(), List.of("ORCHESTRATION_MANAGE"), List.of(), List.of()
        );
    }
}
