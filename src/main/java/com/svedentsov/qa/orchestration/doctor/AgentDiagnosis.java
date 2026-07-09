package com.svedentsov.qa.orchestration.doctor;

import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Diagnosis, используемый в контуре диагностики Agent Doctor.
 */
@Getter
@Setter
@Table("agent_diagnoses")
public class AgentDiagnosis {
    @Id
    private UUID id;
    private UUID scanId;
    private String status;
    private String category;
    private String severity;
    private String title;
    private String explanation;
    private String symptomsJson;
    private String probableCausesJson;
    private String evidenceJson;
    private double confidence;
    private Instant createdAt;
    private Instant updatedAt;
}
