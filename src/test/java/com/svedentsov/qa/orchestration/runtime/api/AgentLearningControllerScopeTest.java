package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidate;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateService;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningDiagnosticsService;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningEvaluationService;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningPromotionMode;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningPromotionRequest;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningPromotionService;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentLearningControllerScopeTest {

    @Test
    void crossScopeCandidateCannotBeReadOrPromoted() {
        AgentLearningCandidateService candidates = mock(AgentLearningCandidateService.class);
        AgentLearningPromotionService promotions = mock(AgentLearningPromotionService.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        AgentLearningController controller = new AgentLearningController(
                candidates,
                mock(AgentLearningEvaluationService.class),
                promotions,
                mock(AgentLearningDiagnosticsService.class),
                authorizer
        );
        UUID candidateId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentLearningCandidate candidate = new AgentLearningCandidate();
        candidate.setId(candidateId);
        candidate.setTenantId("tenant-b");
        candidate.setProjectId(projectId);
        candidate.setSessionId(sessionId);
        when(candidates.get(candidateId)).thenReturn(Mono.just(candidate));
        when(authorizer.verify("tenant-b", projectId, sessionId))
                .thenReturn(Mono.error(new AccessDeniedException("cross scope")));

        StepVerifier.create(controller.getCandidate(candidateId))
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(controller.promote(candidateId, null))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(promotions, never()).promote(any(), any());
    }

    @Test
    void promotionActorComesFromAuthenticatedIdentityInsteadOfRequestBody() {
        AgentLearningCandidateService candidates = mock(AgentLearningCandidateService.class);
        AgentLearningPromotionService promotions = mock(AgentLearningPromotionService.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        AgentLearningController controller = new AgentLearningController(
                candidates,
                mock(AgentLearningEvaluationService.class),
                promotions,
                mock(AgentLearningDiagnosticsService.class),
                authorizer
        );
        UUID candidateId = UUID.randomUUID();
        AgentLearningCandidate candidate = new AgentLearningCandidate();
        candidate.setId(candidateId);
        when(candidates.get(candidateId)).thenReturn(Mono.just(candidate));
        when(authorizer.verify(null, null, null)).thenReturn(Mono.empty());
        when(promotions.promote(eq(candidateId), any()))
                .thenReturn(Mono.error(new IllegalStateException("captured")));
        String principalId = UUID.randomUUID().toString();
        RequestIdentity identity = RequestIdentity.authenticated(
                "real-user", principalId, List.of("ROLE_USER"), List.of(), List.of(), List.of()
        );

        StepVerifier.create(controller.promote(candidateId, new AgentLearningApiDtos.PromotionRequest(
                        "spoofed-user", "reviewed", AgentLearningPromotionMode.PROMOTE
                )).contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .expectErrorMessage("captured")
                .verify();

        ArgumentCaptor<AgentLearningPromotionRequest> requestCaptor =
                ArgumentCaptor.forClass(AgentLearningPromotionRequest.class);
        verify(promotions).promote(eq(candidateId), requestCaptor.capture());
        assertThat(requestCaptor.getValue().actor()).isEqualTo(principalId);
        assertThat(requestCaptor.getValue().reason()).isEqualTo("reviewed");
    }
}
