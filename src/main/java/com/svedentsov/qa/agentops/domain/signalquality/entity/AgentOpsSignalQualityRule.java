package com.svedentsov.qa.agentops.domain.signalquality.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Transient;
import org.springframework.data.domain.Persistable;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_signal_quality_rules")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsSignalQualityRule implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column("code")
    private String code;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Column("signal_code")
    private String signalCode;

    @Column("condition_type")
    private String conditionType;

    @Column("condition_config")
    private Json conditionConfig;

    @Column("severity")
    private String severity;

    @Column("action")
    private String action;

    @Column("domain")
    private String domain;

    @Column("group_id")
    private UUID groupId;

    @Column("metric_codes")
    private Json metricCodes;

    @Column("enabled")
    private boolean enabled;

    @Column("last_triggered_at")
    private OffsetDateTime lastTriggeredAt;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;

    @Column("changed_by")
    private String changedBy;

    @Transient
    @Builder.Default
    private boolean newEntity = false;

    @Override
    public boolean isNew() {
        return newEntity;
    }
}
