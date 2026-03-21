package com.example.ragollama.tms.agent.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_activity_log")
public class AgentActivityLog {

    @Id
    private UUID id;

    private String agentName;
    private UUID projectId;
    private UUID testCaseId;

    // Activity type: EDITING, VIEWING, COMMENTING, DELEGATING, APPROVING
    private String activityType;

    // Details (JSON)
    private String details;

    // Status for editing
    private String status; // ACTIVE, IDLE, DISCONNECTED

    private OffsetDateTime startedAt;
    private OffsetDateTime lastHeartbeat;

    public enum ActivityType {
        EDITING,
        VIEWING,
        COMMENTING,
        DELEGATING,
        APPROVING,
        TESTING,
        REVIEWING
    }

    public enum Status {
        ACTIVE,
        IDLE,
        DISCONNECTED
    }
}
