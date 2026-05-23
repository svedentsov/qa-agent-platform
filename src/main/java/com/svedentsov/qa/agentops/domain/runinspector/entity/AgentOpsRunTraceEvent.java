package com.svedentsov.qa.agentops.domain.runinspector.entity;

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

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_run_trace_events")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsRunTraceEvent implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column("run_id")
    private UUID runId;

    @Column("parent_event_id")
    private UUID parentEventId;

    @Column("trace_id")
    private String traceId;

    @Column("span_id")
    private String spanId;

    @Column("parent_span_id")
    private String parentSpanId;

    @Column("span_kind")
    private String spanKind;

    @Column("scorecard_id")
    private UUID scorecardId;

    @Column("scenario_id")
    private UUID scenarioId;

    @Column("model_version_id")
    private UUID modelVersionId;

    @Column("event_type")
    private String eventType;

    @Column("name")
    private String name;

    @Column("status")
    private String status;

    @Column("started_at")
    private OffsetDateTime startedAt;

    @Column("completed_at")
    private OffsetDateTime completedAt;

    @Column("offset_ms")
    private Long offsetMs;

    @Column("duration_ms")
    private Long durationMs;

    @Column("agent_name")
    private String agentName;

    @Column("provider")
    private String provider;

    @Column("model_name")
    private String modelName;

    @Column("prompt_version_id")
    private String promptVersionId;

    @Column("tool_name")
    private String toolName;

    @Column("input_tokens")
    private Integer inputTokens;

    @Column("output_tokens")
    private Integer outputTokens;

    @Column("cost_usd")
    private BigDecimal costUsd;

    @Column("error_type")
    private String errorType;

    @Column("decision_reason")
    private String decisionReason;

    @Column("state_delta")
    private Json stateDelta;

    @Column("payload")
    private Json payload;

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
