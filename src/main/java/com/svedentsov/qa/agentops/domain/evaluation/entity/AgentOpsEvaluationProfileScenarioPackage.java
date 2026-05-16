package com.svedentsov.qa.agentops.domain.evaluation.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_evaluation_profile_scenario_packages")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsEvaluationProfileScenarioPackage {

    @Id
    private UUID id;

    @Column("model_version_id")
    private UUID modelVersionId;

    @Column("package_id")
    private UUID packageId;

    @Builder.Default
    @Column("is_required")
    private boolean required = false;

    @Column("sort_order")
    private int sortOrder;

    @Column("added_by")
    private String addedBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;
}
