package com.example.ragollama.tms.domain.testcase.entity;

import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestType;
import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("test_case_templates")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCaseTemplate {

    @Id
    private UUID id;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Column("type")
    private TestType type;

    @Column("category")
    private TemplateCategory category;

    @Column("default_priority")
    private Priority defaultPriority;

    @Column("structure")
    private Json structureJson;

    @Column("prompt_template")
    private String promptTemplate;

    @Column("examples")
    private Json examplesJson;

    @Column("is_default")
    private boolean isDefault;

    @Column("is_active")
    private boolean isActive;

    @Column("created_by")
    private String createdBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    public enum TemplateCategory {
        FUNCTIONAL, SECURITY, PERFORMANCE, USABILITY, COMPATIBILITY, REGRESSION, EXPLORATORY, CUSTOM
    }
}