package com.example.ragollama.tms.agent.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agent_approval_workflow")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AgentApprovalWorkflow {

    @Id
    private UUID id;

    @Column("test_case_id")
    private UUID testCaseId;

    @Column("draft_id")
    private UUID draftId;

    @Column("project_id")
    private UUID projectId;

    @Column("workflow_type")
    private String workflowType;

    @Column("requesting_agent")
    private String requestingAgent;

    @Column("approving_agent")
    private String approvingAgent;

    @Column("approval_type")
    private String approvalType;

    @Column("status")
    @Builder.Default
    private String status = "PENDING";

    @Column("priority")
    @Builder.Default
    private Integer priority = 0;

    @Column("context")
    private String context;

    @Column("approval_notes")
    private String approvalNotes;

    @Column("rejection_reason")
    private String rejectionReason;

    @Column("due_at")
    private OffsetDateTime dueAt;

    @Column("approved_at")
    private OffsetDateTime approvedAt;

    @Column("rejected_at")
    private OffsetDateTime rejectedAt;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;

    public enum WorkflowType {
        GENERATION,
        REVIEW,
        EDITION,
        DETAILING,
        APPROVAL
    }

    public enum ApprovalType2 {
        AUTO,
        MANUAL,
        DELEGATED
    }

    public enum Status {
        PENDING,
        IN_REVIEW,
        APPROVED,
        REJECTED,
        CANCELLED
    }
}
