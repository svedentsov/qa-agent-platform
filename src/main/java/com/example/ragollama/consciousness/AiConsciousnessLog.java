package com.example.ragollama.consciousness;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Сущность для журнала "сознания" AI.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("ai_consciousness_log")
public class AiConsciousnessLog {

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
}
