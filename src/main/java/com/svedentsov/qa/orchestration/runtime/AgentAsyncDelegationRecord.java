package com.svedentsov.qa.orchestration.runtime;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * R2DBC-запись долговременного дескриптора фоновой дочерней делегации.
 *
 * <p>Запись хранит только безопасный снимок аудита: идентификаторы, статус, предпросмотр и
 * область сессии. Сырой промпт и произвольные метаданные не сохраняются, чтобы восстановление после
 * рестарта не превращалось в новый канал утечки данных.</p>
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_async_delegations")
public class AgentAsyncDelegationRecord {

    @Id
    @Column("handle_id")
    private UUID handleId;

    @Column("parent_execution_id")
    private UUID parentExecutionId;

    @Column("child_execution_id")
    private UUID childExecutionId;

    @Column("session_id")
    private UUID sessionId;

    @Column("target")
    private String target;

    @Column("subtask_preview")
    private String subtaskPreview;

    @Column("status")
    private String status;

    @Column("result_summary_preview")
    private String resultSummaryPreview;

    @Column("failure_reason")
    private String failureReason;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;

    static AgentAsyncDelegationRecord from(AgentAsyncDelegationRegistry.Entry entry) {
        if (entry == null) {
            return null;
        }
        return AgentAsyncDelegationRecord.builder()
                .handleId(entry.handleId())
                .parentExecutionId(entry.parentExecutionId())
                .childExecutionId(entry.childExecutionId())
                .sessionId(AgentAsyncDelegationMetadata.from(entry.metadata()).sessionId())
                .target(entry.target())
                .subtaskPreview(entry.subtaskPreview())
                .status(entry.status() == null ? AgentAsyncDelegationRegistry.Status.FAILED.name() : entry.status().name())
                .resultSummaryPreview(entry.resultSummaryPreview())
                .failureReason(entry.failureReason())
                .createdAt(toOffsetDateTime(entry.createdAt()))
                .updatedAt(toOffsetDateTime(entry.updatedAt()))
                .build();
    }

    AgentAsyncDelegationRegistry.Entry toEntry() {
        return new AgentAsyncDelegationRegistry.Entry(
                handleId,
                parentExecutionId,
                childExecutionId,
                target,
                subtaskPreview,
                status(status),
                createdAt == null ? Instant.now() : createdAt.toInstant(),
                updatedAt == null ? Instant.now() : updatedAt.toInstant(),
                AgentAsyncDelegationMetadata.durableAudit(sessionId).toMap(),
                resultSummaryPreview == null ? "" : resultSummaryPreview,
                failureReason == null ? "" : failureReason
        );
    }

    private static OffsetDateTime toOffsetDateTime(Instant instant) {
        return instant == null ? OffsetDateTime.now(ZoneOffset.UTC) : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static AgentAsyncDelegationRegistry.Status status(String value) {
        if (value == null || value.isBlank()) {
            return AgentAsyncDelegationRegistry.Status.FAILED;
        }
        try {
            return AgentAsyncDelegationRegistry.Status.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            return AgentAsyncDelegationRegistry.Status.FAILED;
        }
    }
}
