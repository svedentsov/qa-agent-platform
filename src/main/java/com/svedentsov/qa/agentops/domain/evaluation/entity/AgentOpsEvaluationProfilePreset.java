package com.svedentsov.qa.agentops.domain.evaluation.entity;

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

@Table("agentops_evaluation_profile_presets")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsEvaluationProfilePreset {

    @Id
    private UUID id;

    @Column("code")
    private String code;

    @Column("name")
    private String name;

    @Column("subtitle")
    private String subtitle;

    @Column("agent_class")
    private String agentClass;

    @Column("domain_code")
    private String domainCode;

    @Column("description")
    private String description;

    @Column("icon")
    private String icon;

    @Column("color")
    private String color;

    @Column("metric_profile")
    private String metricProfile;

    @Builder.Default
    @Column("recommended_metric_codes")
    private Json recommendedMetricCodes = Json.of("[]");

    @Builder.Default
    @Column("required_metric_codes")
    private Json requiredMetricCodes = Json.of("[]");

    @Builder.Default
    @Column("scenario_package_codes")
    private Json scenarioPackageCodes = Json.of("[]");

    @Builder.Default
    @Column("default_policy_settings")
    private Json defaultPolicySettings = Json.of("{}");

    @Builder.Default
    @Column("is_active")
    private boolean active = true;

    @Column("sort_order")
    private int sortOrder;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
