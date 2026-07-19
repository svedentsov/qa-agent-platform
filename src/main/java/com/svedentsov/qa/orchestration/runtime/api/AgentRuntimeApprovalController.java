package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.runtime.approval.AgentRuntimeApprovalDecisionResult;
import com.svedentsov.qa.orchestration.runtime.approval.AgentRuntimeApprovalResumeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/** HTTP interface for agent-runtime approval cards. */
@RestController
@RequestMapping("/api/v1/orchestrator/agent-runtime")
@RequiredArgsConstructor
@Tag(name = "Agent runtime", description = "Approve or reject agent runtime actions")
public class AgentRuntimeApprovalController {

    private final AgentRuntimeApprovalResumeService approvalResumeService;

    @GetMapping("/approvals/{approvalId}")
    @Operation(summary = "Get a stored agent-runtime approval")
    public Mono<ApprovalView> getRuntimeApproval(@PathVariable UUID approvalId) {
        return approvalResumeService.readForCurrentReviewer(approvalId).map(ApprovalView::from);
    }

    @PostMapping("/approvals/{approvalId}/approve")
    @Operation(summary = "Approve and execute a stored agent-runtime action")
    public Mono<AgentRuntimeApprovalDecisionResult> approveRuntimeApproval(
            @PathVariable UUID approvalId,
            @RequestBody(required = false) AgentRuntimeApprovalDecisionRequest request
    ) {
        AgentRuntimeApiDecisionInput decision = AgentRuntimeApiDecisionInput.from(request);
        return Mono.deferContextual(contextView -> approvalResumeService.approveAndExecute(
                approvalId,
                decision.authenticatedActor(contextView),
                decision.comment()
        ));
    }

    @PostMapping("/approvals/{approvalId}/reject")
    @Operation(summary = "Reject a stored agent-runtime action")
    public Mono<ApprovalView> rejectRuntimeApproval(
            @PathVariable UUID approvalId,
            @RequestBody(required = false) AgentRuntimeApprovalDecisionRequest request
    ) {
        AgentRuntimeApiDecisionInput decision = AgentRuntimeApiDecisionInput.from(request);
        return Mono.deferContextual(contextView -> approvalResumeService.rejectAndPublish(
                approvalId,
                decision.authenticatedActor(contextView),
                decision.rejectionReasonOr("Rejected from the agent-runtime approval card.")
        )).map(ApprovalView::from);
    }

    /** Public projection intentionally excludes the persisted context and transferable signature. */
    public record ApprovalView(
            String id,
            String actionToApprove,
            String approver,
            String status,
            Instant createdAt,
            Instant expiresAt,
            String approvedBy,
            Instant approvedAt,
            String rejectedBy,
            Instant rejectedAt,
            String rejectionReason,
            String comment
    ) {
        static ApprovalView from(PendingApproval approval) {
            return new ApprovalView(
                    approval.getId(),
                    approval.getActionToApprove(),
                    approval.getApprover(),
                    approval.getStatus() == null ? null : approval.getStatus().name(),
                    approval.getCreatedAt(),
                    approval.getExpiresAt(),
                    approval.getApprovedBy(),
                    approval.getApprovedAt(),
                    approval.getRejectedBy(),
                    approval.getRejectedAt(),
                    approval.getRejectionReason(),
                    approval.getComment()
            );
        }
    }
}
