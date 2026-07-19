package com.svedentsov.qa.orchestration.skillcurator.api;

import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidenceQueryPort;
import com.svedentsov.qa.orchestration.skillcurator.*;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.context.ContextView;

import java.util.UUID;

/**
 * API для proposal inbox, diagnostics и controlled apply Agent Skill Curator.
 */
@RestController
@RequestMapping("/api/v1/agent-skill-curator")
@RequiredArgsConstructor
@Tag(name = "Agent Skill Curator", description = "Agent skill candidates, proposals and approval workflow")
public class AgentSkillCuratorController {

    private final AgentSkillCuratorService curatorService;
    private final AgentOpsPermissionService permissionService;
    private final CompletedRunEvidenceQueryPort completedRunQuery;
    private final OrchestrationResourceScopeAuthorizer scopeAuthorizer;

    @GetMapping("/diagnostics")
    @Operation(summary = "Get Agent Skill Curator diagnostics")
    public Mono<AgentSkillCuratorDiagnosticsResponse> diagnostics() {
        return permissionService.require("AGENTOPS_VIEW")
            .then(Mono.defer(curatorService::diagnostics));
    }

    @PostMapping("/extract/trajectory/{trajectoryId}")
    @Operation(summary = "Extract a skill candidate from a persisted runtime trajectory")
    public Mono<AgentSkillCurationResult> extractFromTrajectory(@PathVariable UUID trajectoryId) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
            .then(Mono.defer(() -> completedRunQuery.findById(trajectoryId)))
            .switchIfEmpty(Mono.error(new IllegalArgumentException("Trajectory not found: " + trajectoryId)))
            .flatMap(trajectory -> scopeAuthorizer.verifyRequiredSession(trajectory.sessionId())
                .then(Mono.defer(() -> curatorService.extractFromCompletedRun(trajectory))));
    }

    @GetMapping("/candidates")
    @Operation(summary = "List skill candidates")
    public Flux<AgentSkillCandidate> candidates(
        @RequestParam(required = false) CandidateStatus status,
        @RequestParam(defaultValue = "100") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
            .thenMany(Flux.defer(() -> curatorService.listCandidates(status, limit)))
            .concatMap(candidate -> requireCandidateAccess(candidate)
                .thenReturn(candidate)
                .onErrorResume(AccessDeniedException.class, ignored -> Mono.empty()));
    }

    @GetMapping("/candidates/{candidateId}")
    @Operation(summary = "Get skill candidate detail")
    public Mono<AgentSkillCandidate> candidate(@PathVariable UUID candidateId) {
        return permissionService.require("AGENTOPS_VIEW")
            .then(Mono.defer(() -> authorizedCandidate(candidateId)));
    }

    @GetMapping("/proposals")
    @Operation(summary = "List skill proposals")
    public Flux<AgentSkillProposal> proposals(
        @RequestParam(required = false) ProposalStatus status,
        @RequestParam(required = false) ProposalAction action,
        @RequestParam(defaultValue = "100") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
            .thenMany(Flux.defer(() -> curatorService.listProposals(status, action, limit)))
            .concatMap(proposal -> requireProposalAccess(proposal)
                .thenReturn(proposal)
                .onErrorResume(AccessDeniedException.class, ignored -> Mono.empty()));
    }

    @GetMapping("/proposals/{proposalId}")
    @Operation(summary = "Get skill proposal detail")
    public Mono<AgentSkillProposal> proposal(@PathVariable UUID proposalId) {
        return permissionService.require("AGENTOPS_VIEW")
            .then(Mono.defer(() -> authorizedProposal(proposalId)));
    }

    @PostMapping("/proposals/{proposalId}/approve")
    @Operation(summary = "Approve a skill proposal")
    public Mono<AgentSkillProposal> approve(@PathVariable UUID proposalId, @RequestBody(required = false) ReviewRequest request) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
            .then(Mono.deferContextual(contextView -> {
                ReviewRequest safe = ReviewRequest.requireReason(request);
                return authorizedProposal(proposalId).then(Mono.defer(() -> curatorService.approve(
                    proposalId, authenticatedActor(contextView), safe.reason()
                )));
            }));
    }

    @PostMapping("/proposals/{proposalId}/reject")
    @Operation(summary = "Reject a skill proposal")
    public Mono<AgentSkillProposal> reject(@PathVariable UUID proposalId, @RequestBody(required = false) ReviewRequest request) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
            .then(Mono.deferContextual(contextView -> {
                ReviewRequest safe = ReviewRequest.requireReason(request);
                return authorizedProposal(proposalId).then(Mono.defer(() -> curatorService.reject(
                    proposalId, authenticatedActor(contextView), safe.reason()
                )));
            }));
    }

    @PostMapping("/proposals/{proposalId}/request-changes")
    @Operation(summary = "Request changes for a skill proposal")
    public Mono<AgentSkillProposal> requestChanges(@PathVariable UUID proposalId, @RequestBody(required = false) ReviewRequest request) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
            .then(Mono.deferContextual(contextView -> {
                ReviewRequest safe = ReviewRequest.requireReason(request);
                return authorizedProposal(proposalId).then(Mono.defer(() -> curatorService.requestChanges(
                    proposalId, authenticatedActor(contextView), safe.reason()
                )));
            }));
    }

    @PostMapping("/proposals/{proposalId}/apply")
    @Operation(summary = "Apply an approved skill proposal through AgentSkillLibraryWriter")
    public Mono<AgentSkillProposal> apply(
        @PathVariable UUID proposalId,
        @RequestParam(defaultValue = "false") boolean dryRun,
        @RequestBody(required = false) ReviewRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
            .then(Mono.deferContextual(contextView -> authorizedProposal(proposalId)
                .then(Mono.defer(() -> curatorService.apply(
                    proposalId, authenticatedActor(contextView), dryRun
                )))));
    }

    @PostMapping("/background/run")
    @Operation(summary = "Run background curator scan once")
    public Mono<AgentSkillCuratorRunReport> runBackground() {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
            .then(Mono.defer(curatorService::runBackgroundCurator));
    }

    private Mono<AgentSkillCandidate> authorizedCandidate(UUID candidateId) {
        return curatorService.getCandidate(candidateId)
            .flatMap(candidate -> requireCandidateAccess(candidate).thenReturn(candidate));
    }

    private Mono<AgentSkillProposal> authorizedProposal(UUID proposalId) {
        return curatorService.getProposal(proposalId)
            .flatMap(proposal -> requireProposalAccess(proposal).thenReturn(proposal));
    }

    private Mono<Void> requireProposalAccess(AgentSkillProposal proposal) {
        return authorizedCandidate(proposal.candidateId()).then();
    }

    private Mono<Void> requireCandidateAccess(AgentSkillCandidate candidate) {
        String projectId = candidate.proposedScope() == null ? null : candidate.proposedScope().projectId();
        UUID sessionId = candidate.evidence() == null ? null : candidate.evidence().sessionId();
        boolean global = candidate.proposedScope() != null && candidate.proposedScope().global();
        return scopeAuthorizer.verifyStringScopes(
                null,
                projectId,
                sessionId == null ? null : sessionId.toString()
            )
            .then(Mono.defer(() -> scopeAuthorizer.verifyGlobalScopeAllowed(global)));
    }

    private String authenticatedActor(ContextView contextView) {
        if (contextView == null || !contextView.hasKey(RequestIdentity.CONTEXT_KEY)) {
            throw new AccessDeniedException("Trusted skill-curator reviewer is required");
        }
        RequestIdentity identity = contextView.get(RequestIdentity.CONTEXT_KEY);
        if (!identity.trustedForWorkflow()) {
            throw new AccessDeniedException("Trusted skill-curator reviewer is required");
        }
        String actor = identity.userId() == null || identity.userId().isBlank()
            ? identity.username()
            : identity.userId();
        if (actor == null || actor.isBlank()) {
            throw new AccessDeniedException("Trusted skill-curator reviewer is required");
        }
        return actor;
    }

    /**
     * Хранит компактный набор данных Review Request, передаваемый внутри контура куратора навыков агентов.
     */
    public record ReviewRequest(String actor, String reason) {
        static ReviewRequest safe(ReviewRequest request) {
            if (request == null) {
                return new ReviewRequest("ui-reviewer", "");
            }
            return new ReviewRequest(
                request.actor() == null || request.actor().isBlank() ? "ui-reviewer" : request.actor().trim(),
                request.reason() == null ? "" : request.reason().trim()
            );
        }

        static ReviewRequest requireReason(ReviewRequest request) {
            ReviewRequest safe = safe(request);
            if (safe.reason().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Reviewer reason is required");
            }
            return safe;
        }
    }
}
