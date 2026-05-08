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
