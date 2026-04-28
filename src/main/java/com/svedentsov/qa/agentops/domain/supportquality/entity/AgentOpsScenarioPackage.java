package com.svedentsov.qa.agentops.domain.supportquality.entity;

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

@Table("agentops_scenario_packages")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsScenarioPackage {

    @Id
    private UUID id;

    @Column("code")
    private String code;

    @Column("name")
    private String name;

    @Column("domain_code")
    private String domainCode;

    @Column("description")
    private String description;

    @Column("icon")
    private String icon;

    @Column("color")
    private String color;

    @Column("scenario_count_cache")
    private int scenarioCountCache;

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
