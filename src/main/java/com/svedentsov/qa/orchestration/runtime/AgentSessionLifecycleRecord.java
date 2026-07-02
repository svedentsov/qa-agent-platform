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
 * R2DBC-представление устойчивого состояния агентской сессии.
 *
 * <p>Запись хранит только данные, необходимые для восстановления runtime после
 * рестарта: активную задачу, признак чистого завершения, защиту от зависшего
 * процесса и счетчик повторных запусков. Бизнес-переходы остаются в
 * {@link AgentSessionLifecycleService}; entity отвечает за сохранение и обратное
 * преобразование в доменное состояние.</p>
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_session_lifecycle")
public class AgentSessionLifecycleRecord {

    @Id
    @Column("session_id")
    private UUID sessionId;

    @Column("active_task_id")
    private UUID activeTaskId;

    @Column("status")
    private String status;

    @Column("resume_reason")
    private String resumeReason;

    @Column("restart_count")
    private int restartCount;

    @Column("clean_shutdown_marker")
    private boolean cleanShutdownMarker;

    @Column("active_process_guard")
    private boolean activeProcessGuard;

    @Column("resume_pending")
    private boolean resumePending;

    @Column("updated_at")
    private OffsetDateTime updatedAt;

    static AgentSessionLifecycleRecord from(AgentSessionLifecycleService.AgentSessionLifecycleState state) {
        if (state == null) {
            return null;
        }
        return AgentSessionLifecycleRecord.builder()
                .sessionId(state.sessionId())
                .activeTaskId(state.activeTaskId())
                .status(state.status() == null ? AgentSessionLifecycleService.AgentSessionStatus.NEW.name() : state.status().name())
                .resumeReason(state.resumeReason())
                .restartCount(state.restartCount())
                .cleanShutdownMarker(state.cleanShutdownMarker())
                .activeProcessGuard(state.activeProcessGuard())
                .resumePending(state.resumePending())
                .updatedAt(toOffsetDateTime(state.updatedAt()))
                .build();
    }

    AgentSessionLifecycleService.AgentSessionLifecycleState toState() {
        return new AgentSessionLifecycleService.AgentSessionLifecycleState(
                sessionId,
                activeTaskId,
                status(status),
                resumeReason,
                restartCount,
                cleanShutdownMarker,
                activeProcessGuard,
                resumePending,
                updatedAt == null ? Instant.now() : updatedAt.toInstant()
        );
    }

    private static OffsetDateTime toOffsetDateTime(Instant instant) {
        return instant == null ? OffsetDateTime.now(ZoneOffset.UTC) : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static AgentSessionLifecycleService.AgentSessionStatus status(String value) {
        if (value == null || value.isBlank()) {
            return AgentSessionLifecycleService.AgentSessionStatus.NEW;
        }
        try {
            return AgentSessionLifecycleService.AgentSessionStatus.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            return AgentSessionLifecycleService.AgentSessionStatus.SUSPENDED;
        }
    }
}
