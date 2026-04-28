package com.svedentsov.qa.agentops.domain.sourcehealth.entity;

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

@Table("agentops_signal_quality_events")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsSignalQualityEvent {

    @Id
    private UUID id;

    @Column("source_id")
    private UUID sourceId;

    @Column("event_type")
    private String eventType;

    @Column("severity")
    private String severity;

    @Column("environment")
    private String environment;

    @Column("title")
    private String title;

    @Column("description")
    private String description;

    @Column("payload")
    private Json payload;

    @Column("detected_at")
    private OffsetDateTime detectedAt;

    @Column("resolved_at")
    private OffsetDateTime resolvedAt;
}
