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

@Table("agentops_scenario_package_publication_schedules")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsScenarioPackagePublicationSchedule {

    @Id
    private UUID id;

    @Column("package_id")
    private UUID packageId;

    @Column("target_environment")
    private String targetEnvironment;

    @Column("strategy")
    private String strategy;

    @Column("window_start")
    private OffsetDateTime windowStart;

    @Column("window_end")
    private OffsetDateTime windowEnd;

    @Column("notifications_enabled")
    private boolean notificationsEnabled;

    @Column("status")
    private String status;

    @Column("idempotency_key")
    private String idempotencyKey;

    @Column("created_by")
    private String createdBy;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
