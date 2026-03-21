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

@Table("agent_delegation")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AgentDelegation {

    @Id
    private UUID id;

    @Column("delegator_agent")
    private String delegatorAgent;

    @Column("delegate_agent")
    private String delegateAgent;

    @Column("test_case_id")
    private UUID testCaseId;

    @Column("project_id")
    private UUID projectId;

    @Column("task_type")
    private String taskType;

    @Column("task_description")
    private String taskDescription;

    @Column("status")
    @Builder.Default
    private String status = "PENDING";

    @Column("priority")
    @Builder.Default
    private Integer priority = 0;

    @Column("due_at")
    private OffsetDateTime dueAt;

    @Column("context")
    private String context;

    @Column("result")
    private String result;

    @Column("delegation_reason")
    private String delegationReason;

    @Column("rejection_reason")
    private String rejectionReason;

    @Column("completed_at")
    private OffsetDateTime completedAt;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;

    public enum Status {
        PENDING,
        ACCEPTED,
        REJECTED,
        COMPLETED,
        CANCELLED
    }
}
