package com.svedentsov.rag.issues.domain.entity;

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
 * Связь задачи с тест-кейсом из TMS.
 */
@Table("issue_test_case_links")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IssueTestCaseLink {

    @Id
    private UUID id;

    @Column("issue_id")
    private UUID issueId;

    @Column("test_case_id")
    private UUID testCaseId;

    @Column("link_type")
    @Builder.Default
    private LinkType linkType = LinkType.VERIFIES;

    @Column("created_by")
    private UUID createdBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    /**
     * Типы связей между задачей и тест-кейсом.
     */
    public enum LinkType {
        /**
         * Тест-кейс проверяет исправление в задаче.
         */
        VERIFIES,

        /**
         * Регрессионный тест для задачи.
         */
        REGRESSION,

        /**
         * Связанный тест-кейс.
         */
        RELATED,

        /**
         * Тест-кейс создан на основе бага.
         */
        GENERATED_FROM_BUG
    }
}
