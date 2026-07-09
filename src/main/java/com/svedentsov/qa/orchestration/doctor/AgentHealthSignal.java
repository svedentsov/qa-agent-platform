package com.svedentsov.qa.orchestration.doctor;

import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Health Signal, используемый в контуре диагностики Agent Doctor.
 */
@Getter
@Setter
@Table("agent_health_signals")
public class AgentHealthSignal {
    @Id
    private UUID id;
    private UUID scanId;
    private String agentId;
    private String runtimeMode;
    private String type;
    private String severity;
    private String title;
    private String summary;
    private String measurementsJson;
    private String evidenceJson;
    private Instant observedAt;
}
