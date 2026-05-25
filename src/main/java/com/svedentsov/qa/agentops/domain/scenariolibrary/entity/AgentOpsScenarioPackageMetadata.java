package com.svedentsov.qa.agentops.domain.scenariolibrary.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_scenario_package_metadata")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsScenarioPackageMetadata {

    @Id
    private UUID id;

    @Column("package_id")
    private UUID packageId;

    @Column("check_type")
    private String checkType;

    @Column("agent_type")
    private String agentType;

    @Column("owner")
    private String owner;

    @Column("lifecycle_status")
    private String lifecycleStatus;

    @Column("approval_status")
    private String approvalStatus;

    @Column("version")
    private String version;

    @Column("baseline_run_id")
    private UUID baselineRunId;

    @Column("baseline_scorecard_id")
    private UUID baselineScorecardId;

    @Column("dataset_refs")
    private Json datasetRefs;

    @Column("tags")
    private Json tags;

    @Column("agent_levels")
    private Json agentLevels;

    @Column("quality_gate_profile_code")
    private String qualityGateProfileCode;

    @Column("attention_policy")
    private Json attentionPolicy;

    @Column("review_sla_hours")
    private Integer reviewSlaHours;

    @Column("stale_after_days")
    private Integer staleAfterDays;

    @Column("approval_reason_code")
    private String approvalReasonCode;

    @Column("quality_gate_proposal")
    private Json qualityGateProposal;

    @Column("approval_requested_by")
    private String approvalRequestedBy;

    @Column("approval_requested_at")
    private OffsetDateTime approvalRequestedAt;

    @Column("approved_by")
    private String approvedBy;

    @Column("approved_at")
    private OffsetDateTime approvedAt;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
