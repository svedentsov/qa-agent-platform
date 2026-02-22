package com.example.ragollama.agent.pipelines.core.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Сущность для хранения пользовательских пайплайнов.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("custom_pipelines")
public class CustomPipeline {

    @Id
    private UUID id;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Column("stages")
    private List<PipelineStageConfig> stages;

    @Column("created_by")
    private String createdBy;

    @Column("is_template")
    private Boolean isTemplate;

    @Column("tags")
    private List<String> tags;

    @Column("created_at")
    private Instant createdAt;

    @Column("updated_at")
    private Instant updatedAt;

    /**
     * Конфигурация этапа пайплайна.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PipelineStageConfig {
        private int order;
        private List<AgentConfig> agents;
        private boolean parallel;
    }

    /**
     * Конфигурация агента в этапе.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AgentConfig {
        private String agentName;
        private String description;
        private boolean required;
    }
}
