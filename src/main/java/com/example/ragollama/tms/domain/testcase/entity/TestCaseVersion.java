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
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Версия тест-кейса для истории изменений.
 */
@Table("test_case_versions")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCaseVersion {

    @Id
    private UUID id;

    @Column("test_case_id")
    private UUID testCaseId;

    @Column("version_number")
    private Integer versionNumber;

    // Снимок данных
    @Column("title")
    private String title;

    @Column("description")
    private String description;

    @Column("type")
    private TestType type;

    @Column("priority")
    private Priority priority;

    @Column("status")
    private TestCaseStatus status;

    @Column("preconditions")
    private String preconditions;

    @Column("steps")
    private Json steps;

    @Column("expected_result")
    private String expectedResult;

    @Column("test_data")
    private Json testData;

    @Builder.Default
    @Column("automated")
    private Boolean automated = false;

    // Метаданные изменения
    @Column("change_type")
    private ChangeType changeType;

    @Column("change_summary")
    private String changeSummary;

    @Column("changed_fields")
    private String[] changedFields;

    @Column("diff")
    private Json diff;

    @Column("changed_by")
    private String changedBy;

    @CreatedDate
    @Column("changed_at")
    private OffsetDateTime changedAt;

    @Column("previous_version_id")
    private UUID previousVersionId;

    /**
     * Тип изменения.
     */
    public enum ChangeType {
        CREATED, UPDATED, STATUS_CHANGE, RESTORED
    }
}