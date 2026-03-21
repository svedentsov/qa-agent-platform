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
 * Избранные тест-кейсы пользователей.
 */
@Table("test_case_favorites")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCaseFavorite {

    @Id
    private UUID id;

    @Column("test_case_id")
    private UUID testCaseId;

    @Column("user_id")
    private String userId;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;
}