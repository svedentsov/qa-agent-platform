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

@Table("agent_testcase_mapping")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AgentTestCaseMapping {

    @Id
    private UUID id;

    @Column("agent_name")
    private String agentName;

    @Column("test_case_id")
    private UUID testCaseId;

    @Column("project_id")
    private UUID projectId;

    @Column("role")
    @Builder.Default
    private String role = "CONTRIBUTOR";

    @Column("assigned_at")
    private OffsetDateTime assignedAt;

    @Column("assigned_by")
    private String assignedBy;

    @Column("is_active")
    @Builder.Default
    private Boolean isActive = true;

    @Column("auto_assigned")
    @Builder.Default
    private Boolean autoAssigned = false;

    @Column("assignment_criteria")
    private String assignmentCriteria;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;

    public enum Role {
        OWNER,
        CONTRIBUTOR,
        REVIEWER,
        OBSERVER,
        DELEGATE
    }
}
