package com.svedentsov.qa.orchestration.doctor;

import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Doctor Audit Event, используемый в контуре диагностики Agent Doctor.
 */
@Getter
@Setter
@Table("agent_doctor_audit_events")
public class AgentDoctorAuditEvent {
    @Id
    private UUID id;
    private UUID scanId;
    private UUID diagnosisId;
    private UUID repairId;
    private String eventType;
    private String actor;
    private String reason;
    private String detailsJson;
    private Instant createdAt;
}
