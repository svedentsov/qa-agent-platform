package com.example.ragollama.consciousness.model;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Сущность, представляющая один исторический срез "эмоционального" состояния AI.
 * <p>
 * Каждая запись в этой таблице — это "снимок" состояния из {@link com.example.ragollama.consciousness.AiEmotionState}
 * в определенный момент времени.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("ai_emotion_state_history")
public class AiEmotionStateHistory {

    @Id
    private UUID id;

    @NotNull
    @Column("personality_id")
    private String personalityId;

    @NotNull
    private Double confidence;

    @NotNull
    private Double curiosity;

    @NotNull
    private Double fatigue;

    @NotNull
    private Double satisfaction;

    @NotNull
    private Double boredom;

    @NotNull
    private Double growth;

    @NotNull
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
