package com.example.ragollama.consciousness;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Transient;
import org.springframework.data.domain.Persistable;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Сущность для журнала "сознания" AI, реализующая Persistable.
 * <p>
 * Реализация интерфейса {@link Persistable} позволяет явно управлять состоянием
 * "новизны" сущности. Это необходимо, когда ID генерируется на стороне приложения,
 * чтобы Spring Data R2DBC выполнял INSERT вместо UPDATE для новых записей.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("ai_consciousness_log")
public class AiConsciousnessLog implements Persistable<UUID> {

    @Id
    private UUID id;

    @NotNull
    @Column("personality_id")
    private String personalityId;

    @NotNull
    @Column("log_entry")
    private String logEntry;

    @Column("triggering_event")
    private String triggeringEvent;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @Transient
    @Builder.Default
    private boolean isNew = false;

    /**
     * {@inheritDoc}
     * <p>
     * Определяет, является ли сущность новой.
     *
     * @return {@code true}, если флаг {@code isNew} установлен или если поле
     * {@code createdAt} (управляемое аудитом) еще не заполнено.
     */
    @Override
    public boolean isNew() {
        return this.isNew || this.createdAt == null;
    }
}
