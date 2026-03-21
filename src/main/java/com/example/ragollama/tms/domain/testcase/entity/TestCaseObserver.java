package com.example.ragollama.tms.domain.testcase.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("test_case_observers")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TestCaseObserver {

    @Id
    private UUID id;

    @Column("test_case_id")
    private UUID testCaseId;

    @Column("project_id")
    private UUID projectId;

    @Column("observer_type")
    private String observerType;

    @Column("observer_identifier")
    private String observerIdentifier;

    @Column("watch_events")
    private String watchEvents;

    @Column("notification_channel")
    private String notificationChannel;

    @Column("is_active")
    private Boolean isActive;

    @Column("last_notified_at")
    private OffsetDateTime lastNotifiedAt;

    @Column("created_at")
    private OffsetDateTime createdAt;

    public enum ObserverType {
        AGENT,
        USER,
        SYSTEM
    }
}
