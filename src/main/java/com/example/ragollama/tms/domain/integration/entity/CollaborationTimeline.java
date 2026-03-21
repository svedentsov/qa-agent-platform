package com.example.ragollama.tms.domain.integration.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Table("collaboration_timeline")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CollaborationTimeline {

    @Id
    private UUID id;

    @Column("test_case_id")
    private UUID testCaseId;

    @Column("project_id")
    private UUID projectId;

    @Column("agent_name")
    private String agentName;

    @Column("event_type")
    private String eventType;

    @Column("event_data")
    private Map<String, Object> eventData;

    @Column("previous_value")
    private Map<String, Object> previousValue;

    @Column("new_value")
    private Map<String, Object> newValue;

    @Column("description")
    private String description;

    @Column("related_agent")
    private String relatedAgent;

    @Column("is_ai_generated")
    private Boolean isAiGenerated;

    @Column("created_at")
    private OffsetDateTime createdAt;

    public enum EventType {
        CREATED,
        UPDATED,
        REVIEWED,
        APPROVED,
        REJECTED,
        COMMENTED,
        DELEGATED,
        COMPLETED,
        BLOCKED,
        UNBLOCKED,
        MENTIONED,
        STATUS_CHANGED
    }
}
