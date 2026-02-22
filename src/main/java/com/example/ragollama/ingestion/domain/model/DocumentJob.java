package com.example.ragollama.ingestion.domain.model;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@ToString(exclude = {"textContent", "errorMessage"})
@EqualsAndHashCode(of = "id")
@Table("document_jobs")
public class DocumentJob {

    @Id
    private UUID id;

    @NotNull
    @Column("source_name")
    private String sourceName;

    @NotNull
    @Column("status")
    private JobStatus status;

    @NotNull
    @Column("text_content")
    private String textContent;

    @Column("metadata")
    private Map<String, Object> metadata;

    @Column("error_message")
    private String errorMessage;

    /**
     * ID интеграции (если задача создана из внешней интеграции)
     */
    @Column("integration_id")
    private UUID integrationId;

    /**
     * Тип источника: MANUAL, INTEGRATION, UPLOAD, API
     */
    @Column("source_type")
    private SourceType sourceType;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    public void markAsCompleted() {
        this.status = JobStatus.COMPLETED;
        this.errorMessage = null;
    }

    public void markAsFailed(String reason) {
        this.status = JobStatus.FAILED;
        this.errorMessage = reason;
    }

    public enum SourceType {
        MANUAL,      // Ручное создание
        INTEGRATION, // Из внешней интеграции (Confluence, Jira и т.д.)
        UPLOAD,      // Загрузка файла
        API          // Через API
    }
}
