package com.svedentsov.qa.orchestration.skillcurator.api;

import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillCuratorService;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillCurationResult;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillCandidate;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillProposal;
import com.svedentsov.qa.orchestration.skillcurator.SkillEvidence;
import com.svedentsov.qa.orchestration.skillcurator.SkillScope;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidenceQueryPort;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.UUID;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentSkillCuratorControllerTest {

    private final AgentSkillCuratorService curatorService = mock(AgentSkillCuratorService.class);
    private final AgentOpsPermissionService permissionService = mock(AgentOpsPermissionService.class);
    private final CompletedRunEvidenceQueryPort completedRunQuery = mock(CompletedRunEvidenceQueryPort.class);
    private final OrchestrationResourceScopeAuthorizer scopeAuthorizer = mock(OrchestrationResourceScopeAuthorizer.class);
    private final AgentSkillCuratorController controller = new AgentSkillCuratorController(
            curatorService, permissionService, completedRunQuery, scopeAuthorizer
    );

    @Test
    void approveRequiresAgentOpsEditPermission() {
        UUID proposalId = UUID.randomUUID();
        when(permissionService.require("AGENTOPS_MODEL_EDIT")).thenReturn(Mono.empty());
        stubProposalAccess(proposalId);
        when(curatorService.approve(proposalId, "reviewer-id", "ok")).thenReturn(Mono.empty());

        StepVerifier.create(controller.approve(proposalId, new AgentSkillCuratorController.ReviewRequest("spoofed", "ok"))
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                RequestIdentity.authenticated(
                                        "reviewer", "reviewer-id", List.of(), List.of("AGENTOPS_MODEL_EDIT"), List.of(), List.of()
                                )
                        )))
                .verifyComplete();

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(curatorService).approve(proposalId, "reviewer-id", "ok");
    }

    @Test
    void approveRequiresNonBlankReviewerReason() {
        UUID proposalId = UUID.randomUUID();
        when(permissionService.require("AGENTOPS_MODEL_EDIT")).thenReturn(Mono.empty());

        StepVerifier.create(controller.approve(proposalId, new AgentSkillCuratorController.ReviewRequest("reviewer", "   ")))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    ResponseStatusException exception = (ResponseStatusException) error;
                    assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(exception.getReason()).isEqualTo("Reviewer reason is required");
                })
                .verify();

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(curatorService, never()).approve(eq(proposalId), anyString(), anyString());
    }

    @Test
    void approveDeniedDoesNotCallService() {
        UUID proposalId = UUID.randomUUID();
        when(permissionService.require("AGENTOPS_MODEL_EDIT")).thenReturn(Mono.error(new AccessDeniedException("denied")));

        StepVerifier.create(controller.approve(proposalId, new AgentSkillCuratorController.ReviewRequest("viewer", "ok")))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(curatorService, never()).approve(proposalId, "viewer", "ok");
    }

    @Test
    void extractionReusesTheRunAlreadyAuthorizedByTheController() {
        UUID trajectoryId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        CompletedRunEvidence completedRun = completedRun(trajectoryId, sessionId);
        AgentSkillCurationResult result = mock(AgentSkillCurationResult.class);
        when(permissionService.require("AGENTOPS_MODEL_EDIT")).thenReturn(Mono.empty());
        when(completedRunQuery.findById(trajectoryId)).thenReturn(Mono.just(completedRun));
        when(scopeAuthorizer.verifyRequiredSession(sessionId)).thenReturn(Mono.empty());
        when(curatorService.extractFromCompletedRun(completedRun)).thenReturn(Mono.just(result));

        StepVerifier.create(controller.extractFromTrajectory(trajectoryId))
                .expectNext(result)
                .verifyComplete();

        verify(completedRunQuery).findById(trajectoryId);
        verify(curatorService).extractFromCompletedRun(completedRun);
        verify(curatorService, never()).extractFromTrajectory(any());
    }

    private void stubProposalAccess(UUID proposalId) {
        UUID candidateId = UUID.randomUUID();
        AgentSkillProposal proposal = mock(AgentSkillProposal.class);
        AgentSkillCandidate candidate = mock(AgentSkillCandidate.class);
        SkillScope scope = mock(SkillScope.class);
        SkillEvidence evidence = mock(SkillEvidence.class);
        when(proposal.candidateId()).thenReturn(candidateId);
        when(candidate.proposedScope()).thenReturn(scope);
        when(candidate.evidence()).thenReturn(evidence);
        when(scope.projectId()).thenReturn("");
        when(scope.global()).thenReturn(false);
        when(evidence.sessionId()).thenReturn(null);
        when(curatorService.getProposal(proposalId)).thenReturn(Mono.just(proposal));
        when(curatorService.getCandidate(candidateId)).thenReturn(Mono.just(candidate));
        when(scopeAuthorizer.verifyStringScopes(null, "", null)).thenReturn(Mono.empty());
        when(scopeAuthorizer.verifyGlobalScopeAllowed(false)).thenReturn(Mono.empty());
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
}
