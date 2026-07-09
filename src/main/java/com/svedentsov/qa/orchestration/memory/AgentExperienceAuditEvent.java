package com.svedentsov.qa.orchestration.memory;

import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Experience Audit Event, используемый в контуре памяти опыта агентов.
 */
@Getter
@Setter
@Table("agent_experience_audit_events")
public class AgentExperienceAuditEvent {

    @Id
    private UUID id;
    private UUID recordId;
    private String eventType;
    private String actor;
    private String reason;
    private String detailsJson;
    private Instant createdAt;
}
