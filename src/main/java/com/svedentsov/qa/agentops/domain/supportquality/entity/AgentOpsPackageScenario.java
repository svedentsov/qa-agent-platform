package com.svedentsov.qa.agentops.domain.supportquality.entity;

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

@Table("agentops_package_scenarios")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsPackageScenario {

    @Id
    private UUID id;

    @Column("package_id")
    private UUID packageId;

    @Column("code")
    private String code;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Column("locale")
    private String locale;

    @Column("input_payload")
    private Json inputPayload;

    @Column("expected_outcome")
    private Json expectedOutcome;

    @Column("risk_tags")
    private Json riskTags;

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
