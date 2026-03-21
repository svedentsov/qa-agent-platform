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

@Table("agent_notifications")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AgentNotification {

    @Id
    private UUID id;

    @Column("agent_name")
    private String agentName;

    @Column("test_case_id")
    private UUID testCaseId;

    @Column("project_id")
    private UUID projectId;

    @Column("notification_type")
    private String notificationType;

    @Column("title")
    private String title;

    @Column("message")
    private String message;

    @Column("priority")
    private String priority;

    @Column("status")
    private String status;

    @Column("context")
    private Map<String, Object> context;

    @Column("action_url")
    private String actionUrl;

    @Column("sent_at")
    private OffsetDateTime sentAt;

    @Column("read_at")
    private OffsetDateTime readAt;

    @Column("acknowledged_at")
    private OffsetDateTime acknowledgedAt;

    @Column("created_at")
    private OffsetDateTime createdAt;

    public enum NotificationType {
        TASK_ASSIGNED,
        TASK_COMPLETED,
        APPROVAL_REQUIRED,
        BLOCKED,
        MENTIONED,
        DELEGATED,
        STATUS_CHANGED
    }

    public enum Priority {
        LOW,
        NORMAL,
        HIGH,
        URGENT
    }

    public enum Status {
        PENDING,
        SENT,
        READ,
        ACKNOWLEDGED,
        DISMISSED
    }
}
