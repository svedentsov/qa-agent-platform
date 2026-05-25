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

@Table("agentops_scenario_coverage_matrix_saved_views")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsScenarioCoverageMatrixSavedView {

    @Id
    private UUID id;

    @Column("owner")
    private String owner;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Column("filters")
    private Json filters;

    @Column("visible_dimensions")
    private Json visibleDimensions;

    @Column("density")
    private String density;

    @Column("color_mode")
    private String colorMode;

    @Column("shared")
    private boolean shared;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
