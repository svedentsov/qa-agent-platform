package com.example.ragollama.tms.agent.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_coverage_detail")
public class AgentCoverageMatrix {

    @Id
    private UUID id;

    private String agentName;
    private UUID projectId;

    // Coverage type: DOMAIN, TEST_TYPE, COMPONENT, FEATURE
    private String coverageType;
    private String coverageKey;

    // Metrics
    private Integer testCasesCount;
    private Double coveragePercentage;
    private OffsetDateTime lastActivityAt;
    private Boolean isActive;

    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public enum CoverageType {
        DOMAIN,
        TEST_TYPE,
        COMPONENT,
        FEATURE
    }
}
