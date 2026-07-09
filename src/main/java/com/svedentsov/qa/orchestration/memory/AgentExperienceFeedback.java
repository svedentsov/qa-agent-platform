package com.svedentsov.qa.orchestration.memory;

import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Experience Feedback, используемый в контуре памяти опыта агентов.
 */
@Getter
@Setter
@Table("agent_experience_feedback")
public class AgentExperienceFeedback {

    @Id
    private UUID id;
    private UUID recordId;
    private UUID taskId;
    private String rating;
    private String comment;
    private String actor;
    private Instant createdAt;
}
