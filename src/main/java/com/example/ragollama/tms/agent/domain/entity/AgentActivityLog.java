package com.example.ragollama.tms.agent.domain.entity;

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

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_activity_log")
public class AgentActivityLog {

    @Id
    private UUID id;

    @Column("agent_name")
    private String agentName;

    @Column("project_id")
    private UUID projectId;

    @Column("test_case_id")
    private UUID testCaseId;

    @Column("activity_type")
    private String activityType;

    @Column("details")
    private Map<String, Object> details;

    @Column("status")
    @Builder.Default
    private String status = Status.ACTIVE.name();

    @Column("started_at")
    private OffsetDateTime startedAt;

    @Column("last_heartbeat")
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
