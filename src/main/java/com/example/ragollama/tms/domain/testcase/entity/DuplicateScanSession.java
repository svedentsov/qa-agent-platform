package com.example.ragollama.tms.domain.testcase.entity;

import com.example.ragollama.tms.api.dto.DuplicateScanDtos.ScanStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Сущность для хранения истории сессий сканирования на дубликаты.
 */
@Table("duplicate_scan_sessions")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DuplicateScanSession {

    @Id
    private UUID id;

    @Column("project_id")
    private UUID projectId;

    @Column("status")
    private String status;

    @Column("total_scanned")
    private Integer totalScanned;

    @Column("duplicates_found")
    private Integer duplicatesFound;

    @Column("similarity_threshold")
    private Double similarityThreshold;

    @Column("include_actions")
    private Boolean includeActions;

    @Column("auto_apply")
    private Boolean autoApply;

    @Column("started_at")
    private OffsetDateTime startedAt;

    @Column("completed_at")
    private OffsetDateTime completedAt;

    @Column("duration_ms")
    private Long durationMs;

    @Column("error_message")
    private String errorMessage;

    @Column("created_by")
    private String createdBy;

    @Column("created_at")
    private OffsetDateTime createdAt;

    /**
     * Создаёт новую сессию сканирования.
     */
    public static DuplicateScanSession create(UUID projectId, double similarityThreshold, boolean includeActions, boolean autoApply) {
        return DuplicateScanSession.builder()
                .id(UUID.randomUUID())
                .projectId(projectId)
                .status(ScanStatus.PENDING.name())
                .totalScanned(0)
                .duplicatesFound(0)
                .similarityThreshold(similarityThreshold)
                .includeActions(includeActions)
                .autoApply(autoApply)
                .startedAt(OffsetDateTime.now())
                .createdAt(OffsetDateTime.now())
                .build();
    }

    /**
     * Помечает сессию как начатую.
     */
    public void markAsInProgress() {
        this.status = ScanStatus.IN_PROGRESS.name();
        this.startedAt = OffsetDateTime.now();
    }

    /**
     * Помечает сессию как завершённую.
     */
    public void markAsCompleted(int totalScanned, int duplicatesFound) {
        this.status = ScanStatus.COMPLETED.name();
        this.totalScanned = totalScanned;
        this.duplicatesFound = duplicatesFound;
        this.completedAt = OffsetDateTime.now();
        if (this.startedAt != null && this.completedAt != null) {
            this.durationMs = this.completedAt.toInstant().toEpochMilli() - this.startedAt.toInstant().toEpochMilli();
        }
    }

    /**
     * Помечает сессию как неудачную.
     */
    public void markAsFailed(String errorMessage) {
        this.status = ScanStatus.FAILED.name();
        this.errorMessage = errorMessage;
        this.completedAt = OffsetDateTime.now();
        if (this.startedAt != null && this.completedAt != null) {
            this.durationMs = this.completedAt.toInstant().toEpochMilli() - this.startedAt.toInstant().toEpochMilli();
        }
    }

    /**
     * Возвращает статус сессии как enum.
     */
    public ScanStatus getScanStatus() {
        return status != null ? ScanStatus.valueOf(status) : ScanStatus.PENDING;
    }
}