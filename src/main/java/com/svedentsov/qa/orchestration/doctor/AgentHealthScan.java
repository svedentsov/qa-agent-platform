package com.svedentsov.qa.orchestration.doctor;

import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Health Scan, используемый в контуре диагностики Agent Doctor.
 */
@Getter
@Setter
@Table("agent_health_scans")
public class AgentHealthScan {
    @Id
    private UUID id;
    private String agentId;
    private String runtimeMode;
    private String projectId;
    private Instant windowStart;
    private Instant windowEnd;
    private String scoreJson;
    private int signalCount;
    private int symptomCount;
    private int diagnosisCount;
    private int criticalCount;
    private Instant createdAt;
}
