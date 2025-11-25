package com.example.ragollama.consciousness;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;

/**
 * Сущность, хранящая текущий психологический портрет системы.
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
    private Double confidence; // Уверенность

    @NotNull
    private Double curiosity; // Любопытство (триггер для RAG)

    @NotNull
    private Double fatigue; // Усталость (триггер для кратких ответов)

    @NotNull
    private Double satisfaction; // Удовлетворение (награда)

    @NotNull
    @Column("boredom")
    private Double boredom; // Скука (триггер для самообучения)

    @NotNull
    @Column("growth")
    private Double growth; // Стремление к росту (триггер для рефакторинга)

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
