package com.svedentsov.qa.orchestration.skillcurator.api;

import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillCandidate;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillCurationResult;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillCuratorDiagnosticsResponse;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillCuratorRunReport;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillCuratorService;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillProposal;
import com.svedentsov.qa.orchestration.skillcurator.CandidateStatus;
import com.svedentsov.qa.orchestration.skillcurator.ProposalAction;
import com.svedentsov.qa.orchestration.skillcurator.ProposalStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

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
                .then(Mono.defer(() -> curatorService.extractFromTrajectory(trajectoryId)));
    }

    @GetMapping("/candidates")
    @Operation(summary = "List skill candidates")
    public Flux<AgentSkillCandidate> candidates(
            @RequestParam(required = false) CandidateStatus status,
            @RequestParam(defaultValue = "100") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(Flux.defer(() -> curatorService.listCandidates(status, limit)));
    }

    @GetMapping("/candidates/{candidateId}")
    @Operation(summary = "Get skill candidate detail")
    public Mono<AgentSkillCandidate> candidate(@PathVariable UUID candidateId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(Mono.defer(() -> curatorService.getCandidate(candidateId)));
    }

    @GetMapping("/proposals")
    @Operation(summary = "List skill proposals")
    public Flux<AgentSkillProposal> proposals(
            @RequestParam(required = false) ProposalStatus status,
            @RequestParam(required = false) ProposalAction action,
            @RequestParam(defaultValue = "100") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .thenMany(Flux.defer(() -> curatorService.listProposals(status, action, limit)));
    }

    @GetMapping("/proposals/{proposalId}")
    @Operation(summary = "Get skill proposal detail")
    public Mono<AgentSkillProposal> proposal(@PathVariable UUID proposalId) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(Mono.defer(() -> curatorService.getProposal(proposalId)));
    }

    @PostMapping("/proposals/{proposalId}/approve")
    @Operation(summary = "Approve a skill proposal")
    public Mono<AgentSkillProposal> approve(@PathVariable UUID proposalId, @RequestBody(required = false) ReviewRequest request) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> {
                    ReviewRequest safe = ReviewRequest.requireReason(request);
                    return curatorService.approve(proposalId, safe.actor(), safe.reason());
                }));
    }

    @PostMapping("/proposals/{proposalId}/reject")
    @Operation(summary = "Reject a skill proposal")
    public Mono<AgentSkillProposal> reject(@PathVariable UUID proposalId, @RequestBody(required = false) ReviewRequest request) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> {
                    ReviewRequest safe = ReviewRequest.requireReason(request);
                    return curatorService.reject(proposalId, safe.actor(), safe.reason());
                }));
    }

    @PostMapping("/proposals/{proposalId}/request-changes")
    @Operation(summary = "Request changes for a skill proposal")
    public Mono<AgentSkillProposal> requestChanges(@PathVariable UUID proposalId, @RequestBody(required = false) ReviewRequest request) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> {
                    ReviewRequest safe = ReviewRequest.requireReason(request);
                    return curatorService.requestChanges(proposalId, safe.actor(), safe.reason());
                }));
    }

    @PostMapping("/proposals/{proposalId}/apply")
    @Operation(summary = "Apply an approved skill proposal through AgentSkillLibraryWriter")
    public Mono<AgentSkillProposal> apply(
            @PathVariable UUID proposalId,
            @RequestParam(defaultValue = "false") boolean dryRun,
            @RequestBody(required = false) ReviewRequest request
    ) {
        ReviewRequest safe = ReviewRequest.safe(request);
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(() -> curatorService.apply(proposalId, safe.actor(), dryRun)));
    }

    @PostMapping("/background/run")
    @Operation(summary = "Run background curator scan once")
    public Mono<AgentSkillCuratorRunReport> runBackground() {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(Mono.defer(curatorService::runBackgroundCurator));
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
