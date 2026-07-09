package com.svedentsov.qa.orchestration.memory;

import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Experience Record, используемый в контуре памяти опыта агентов.
 */
@Getter
@Setter
@Table("agent_experience_records")
public class AgentExperienceRecord {

    @Id
    private UUID id;
    private String type;
    private String status;
    private String title;
    private String summary;
    private String lesson;
    private String applicabilityJson;
    private String constraintsJson;
    private String scopeJson;
    private String evidenceJson;
    private String confidenceJson;
    private String tagsJson;
    private String metadataJson;
    private String tenantId;
    private String projectId;
    private String repository;
    private String domain;
    private boolean globalScope;
    private double confidenceOverall;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant expiresAt;
}
