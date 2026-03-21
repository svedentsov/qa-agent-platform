package com.example.ragollama.tms.domain.integration.entity;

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

/**
 * Сохранённые фильтры пользователей.
 */
@Table("test_case_saved_filters")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCaseSavedFilter {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    @Column("user_id")
    private String userId;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Column("filter_config")
    private Json filterConfig;

    @Builder.Default
    @Column("is_public")
    private boolean isPublic = false;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}