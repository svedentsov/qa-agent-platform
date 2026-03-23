package com.example.ragollama.tms.domain.testcase.entity;

import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import com.example.ragollama.tms.domain.testcase.model.TestType;
import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.annotation.ReadOnlyProperty;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

import static com.example.ragollama.tms.domain.testcase.model.TestCaseStatus.*;

@Table("test_cases")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCase {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    @Column("source_id")
    private UUID sourceId;  // может быть null при ручном создании

    @Column("checklist_draft_id")
    private UUID checklistDraftId;

    @Column("title")
    private String title;

    @Column("description")
    private String description;

    @Column("type")
    private TestType type;

    @Builder.Default
    @Column("priority")
    private Priority priority = Priority.MEDIUM;

    @Builder.Default
    @Column("status")
    private TestCaseStatus status = TestCaseStatus.DRAFT;

    @Column("preconditions")
    private String preconditions;

    // Используем Json тип для корректного маппинга в JSONB
    @Column("steps")
    private Json stepsJson;

    @Column("expected_result")
    private String expectedResult;

    @Column("test_data")
    private Json testDataJson;

    @Builder.Default
    @Column("automated")
    private boolean automated = false;

    @Column("automated_test_id")
    private UUID automatedTestId;

    @Builder.Default
    @Column("input_tokens")
    private Long inputTokens = 0L;

    @Builder.Default
    @Column("output_tokens")
    private Long outputTokens = 0L;

    @Builder.Default
    @Column("generation_duration_ms")
    private Long generationDurationMs = 0L;

    @Builder.Default
    @Column("progress")
    private Integer progress = 0; // Прогресс детализации/обогащения (0-100)

    @Column("created_by")
    private String createdBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_by")
    private String updatedBy;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    @Column("approved_by")
    private String approvedBy;

    @Column("approved_at")
    private OffsetDateTime approvedAt;

    @ReadOnlyProperty
    @Column("search_vector")
    private String searchVector;

    // ==================== Domain Methods ====================

    /**
     * Утверждает тест-кейс ревьюером.
     */
    public void approveBy(String reviewer) {
        this.status = ACTIVE;
        this.approvedBy = reviewer;
        this.approvedAt = OffsetDateTime.now();
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Отклоняет тест-кейс, возвращая в черновики.
     */
    public void reject() {
        this.status = DRAFT;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Отправляет тест-кейс на доработку.
     */
    public void sendForEditing() {
        this.status = EDITING;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Обновляет тест-кейс с указанием автора изменений.
     */
    public void updateBy(String updatedBy) {
        this.updatedBy = updatedBy;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Архивирует тест-кейс.
     */
    public void archive() {
        this.status = ARCHIVED;
        this.updatedAt = OffsetDateTime.now();
    }
}
