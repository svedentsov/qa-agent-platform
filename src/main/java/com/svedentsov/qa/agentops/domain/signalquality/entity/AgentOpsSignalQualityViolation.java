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

@Table("agentops_signal_quality_violations")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsSignalQualityViolation implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column("check_id")
    private UUID checkId;

    @Column("rule_id")
    private UUID ruleId;

    @Column("rule_code")
    private String ruleCode;

    @Column("rule_name")
    private String ruleName;

    @Column("signal_code")
    private String signalCode;

    @Column("severity")
    private String severity;

    @Column("action")
    private String action;

    @Column("actual_value")
    private Json actualValue;

    @Column("expected_value")
    private Json expectedValue;

    @Column("message")
    private String message;

    @Column("metric_codes")
    private Json metricCodes;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Transient
    @Builder.Default
    private boolean newEntity = false;

    @Override
    public boolean isNew() {
        return newEntity;
    }
}
