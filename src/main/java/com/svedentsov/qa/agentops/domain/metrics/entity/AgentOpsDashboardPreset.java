package com.svedentsov.qa.agentops.domain.metrics.entity;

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

@Table("agentops_dashboard_presets")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsDashboardPreset {

    @Id
    private UUID id;

    @Column("user_id")
    private String userId;

    @Column("name")
    private String name;

    @Column("filter_config")
    private Json filterConfig;

    @Column("layout_config")
    private Json layoutConfig;

    @Builder.Default
    @Column("is_default")
    private boolean isDefault = false;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
