package com.example.ragollama.consciousness;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;

/**
 * Сущность, представляющая текущее "эмоциональное" состояние AI.
 *
 * @param personalityId Уникальный идентификатор "личности".
 * @param confidence    Уверенность (0.0 - 1.0).
 * @param curiosity     Любопытство (0.0 - 1.0).
 * @param fatigue       Усталость (0.0 - 1.0).
 * @param satisfaction  Удовлетворение (0.0 - 1.0).
 * @param boredom       Скука (0.0 - 1.0).
 * @param growth        Накопленное стремление к росту.
 * @param updatedAt     Время последнего обновления.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("ai_emotion_state")
public class AiEmotionState {

    @Id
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

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
