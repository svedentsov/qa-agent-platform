package com.svedentsov.qa.agentops.domain.scenariolibrary.entity;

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

@Table("agentops_scenario_package_rollback_tests")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsScenarioPackageRollbackTest {

    @Id
    private UUID id;

    @Column("package_id")
    private UUID packageId;

    @Column("run_id")
    private UUID runId;

    @Column("status")
    private String status;

    @Column("target_version")
    private String targetVersion;

    @Column("details")
    private Json details;

    @Column("started_at")
    private OffsetDateTime startedAt;

    @Column("finished_at")
    private OffsetDateTime finishedAt;

    @Column("created_by")
    private String createdBy;

    @Column("created_at")
    private OffsetDateTime createdAt;
}
