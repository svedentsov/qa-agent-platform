package com.example.ragollama.testcases.domain.entity;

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

    public enum TestType {
        POSITIVE, NEGATIVE, EDGE_CASE, SECURITY, PERFORMANCE, USABILITY,
        COMPATIBILITY, REGRESSION, SMOKE, E2E, API, UI, UNIT, INTEGRATION
    }

    public enum Priority { HIGH, MEDIUM, LOW }

    public enum TestCaseStatus {
        DRAFT, DETAILING, EDITING, PENDING_APPROVAL, APPROVED, ACTIVE, ARCHIVED
    }
}
