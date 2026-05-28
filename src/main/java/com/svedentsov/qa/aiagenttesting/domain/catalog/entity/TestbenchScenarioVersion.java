package com.svedentsov.qa.aiagenttesting.domain.catalog.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_testbench_scenario_versions")
public class TestbenchScenarioVersion {

    @Id
    private UUID id;
    private UUID scenarioId;
    private String version;
    @Column("is_active")
    private Boolean active;
    private Json inputPayload;
    private Json expectedBehavior;
    private Json policyConstraints;
    private Json qualityProfile;
    private Json modelConfig;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
