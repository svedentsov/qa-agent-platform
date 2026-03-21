package com.example.ragollama.tms.domain.testcase.entity;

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
 * Метки/лейблы для организации тест-кейсов.
 */
@Table("test_case_labels")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCaseLabel {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    @Column("name")
    private String name;

    @Builder.Default
    @Column("color")
    private String color = "#6c757d";

    @Column("icon")
    private String icon;

    @Column("description")
    private String description;

    @Builder.Default
    @Column("priority")
    private int priority = 0;

    @Column("created_by")
    private String createdBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;
}