package com.example.ragollama.agent.pipelines.core.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Сущность для хранения шаблонов запуска пайплайнов (пресетов аргументов).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("pipeline_run_templates")
public class PipelineRunTemplate {

    @Id
    private UUID id;

    @Column("pipeline_name")
    private String pipelineName;

    @Column("template_name")
    private String templateName;

    @Column("description")
    private String description;

    @Column("arguments")
    private Map<String, Object> arguments;

    @Column("created_by")
    private String createdBy;

    @Column("is_default")
    private Boolean isDefault;

    @Column("created_at")
    private Instant createdAt;

    @Column("updated_at")
    private Instant updatedAt;
}
