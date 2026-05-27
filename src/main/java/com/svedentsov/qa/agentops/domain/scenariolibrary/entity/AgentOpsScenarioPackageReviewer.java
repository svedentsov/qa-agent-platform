package com.svedentsov.qa.agentops.domain.scenariolibrary.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_scenario_package_reviewers")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsScenarioPackageReviewer {

    @Id
    private UUID id;

    @Column("package_id")
    private UUID packageId;

    @Column("role_code")
    private String roleCode;

    @Column("role_label")
    private String roleLabel;

    @Column("reviewer_id")
    private String reviewerId;

    @Column("reviewer_name")
    private String reviewerName;

    @Column("status")
    private String status;

    @Column("required")
    private boolean required;

    @Column("comment")
    private String comment;

    @Column("sla_due_at")
    private OffsetDateTime slaDueAt;

    @Column("acted_at")
    private OffsetDateTime actedAt;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
