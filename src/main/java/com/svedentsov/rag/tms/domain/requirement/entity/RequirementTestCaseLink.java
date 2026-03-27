package com.svedentsov.rag.tms.domain.requirement.entity;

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
 * Сущность "Связь требования с тест-кейсом" для матрицы трассировки.
 * <p>
 * Связи могут создаваться AI (автоматически) или вручную пользователем.
 * Каждая связь имеет тип и уверенность сопоставления.
 */
@Table("requirement_test_case_links")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RequirementTestCaseLink {

    @Id
    private UUID id;

    /**
     * Ссылка на требование
     */
    @Column("requirement_id")
    private UUID requirementId;

    /**
     * Ссылка на тест-кейс
     */
    @Column("test_case_id")
    private UUID testCaseId;

    /**
     * Тип связи: COVERS, PARTIALLY_COVERS, RELATED
     */
    @Column("link_type")
    @Builder.Default
    private LinkType linkType = LinkType.RELATED;

    /**
     * Уверенность AI при сопоставлении (0.0 - 1.0)
     */
    @Column("confidence")
    @Builder.Default
    private Float confidence = 1.0f;

    /**
     * Источник связи: AI или MANUAL
     */
    @Column("linked_by")
    @Builder.Default
    private LinkSource linkedBy = LinkSource.MANUAL;

    /**
     * Обоснование связи (для AI-связей)
     */
    @Column("reason")
    private String reason;

    /**
     * Доказательство связи (цитата из документа)
     */
    @Column("evidence")
    private String evidence;

    /**
     * Активна ли связь
     */
    @Column("is_active")
    @Builder.Default
    private Boolean isActive = true;

    @Column("created_by")
    private String createdBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    // ==================== Domain Methods ====================

    /**
     * Деактивирует связь.
     */
    public void deactivate() {
        this.isActive = false;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Проверяет, является ли связь AI-сгенерированной.
     */
    public boolean isAiGenerated() {
        return linkedBy == LinkSource.AI;
    }

    /**
     * Проверяет, покрывает ли связь требование полностью.
     */
    public boolean isFullCoverage() {
        return linkType == LinkType.COVERS;
    }

    /**
     * Проверяет, покрывает ли связь требование частично.
     */
    public boolean isPartialCoverage() {
        return linkType == LinkType.PARTIALLY_COVERS;
    }

    // ==================== Enums ====================

    /**
     * Тип связи между требованием и тест-кейсом.
     */
    public enum LinkType {
        COVERS,            // Тест-кейс полностью покрывает требование
        PARTIALLY_COVERS,  // Тест-кейс частично покрывает требование
        RELATED            // Тест-кейс связан с требованием
    }

    /**
     * Источник связи.
     */
    public enum LinkSource {
        AI,     // Связь создана AI
        MANUAL  // Связь создана вручную пользователем
    }
}
