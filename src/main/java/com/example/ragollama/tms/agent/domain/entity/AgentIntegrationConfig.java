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
@Table("agent_integration_configs")
public class AgentIntegrationConfig {

    @Id
    private UUID id;

    private UUID projectId;

    // Integration type: JIRA, CONFLUENCE, CICD
    private String integrationType;

    // Configuration
    private String configName;
    private String baseUrl;
    private String apiKeyEncrypted;
    private String username;
    private String authTokenEncrypted;

    // Settings (JSON)
    private String settings;

    private Boolean isActive;

    // Webhook configs
    private String webhookUrl;
    private String webhookSecretEncrypted;

    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public enum IntegrationType {
        JIRA,
        CONFLUENCE,
        CICD
    }
}
