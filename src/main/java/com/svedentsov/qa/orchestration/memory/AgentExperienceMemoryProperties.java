package com.svedentsov.qa.orchestration.memory;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Описывает вложенный компонент Agent Experience Memory Properties, используемый в контуре памяти опыта агентов.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.agent-experience-memory")
public class AgentExperienceMemoryProperties {

    private boolean enabled = false;
    private boolean extractionEnabled = false;
    private boolean retrievalEnabled = false;
    private boolean reviewRequiredForGlobal = true;
    private boolean curatorEnabled = false;
    private int defaultTtlDays = 90;
    private int maxRetrievalRecords = 6;
    private double activeConfidenceThreshold = 0.65d;
}
