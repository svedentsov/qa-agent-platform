package com.example.ragollama.consciousness.model;

import com.example.ragollama.consciousness.CoreEmotionStateService;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * Сущность, представляющая одно событие, повлиявшее на "эмоциональное" состояние AI.
 * Хранит полный контекст для обеспечения возможности глубокого самоанализа.
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("emotion_event_log")
public class EmotionEventLog {

    @Id
    private UUID id;

    @NotNull
    @Column("personality_id")
    private String personalityId;

    @NotNull
    @Column("event_type")
    private CoreEmotionStateService.EmotionEvent eventType;

    @Column("source_agent")
    private String sourceAgent;

    @Column("context")
    private Map<String, Object> context;

    @Column("impact")
    private Map<String, Double> impact;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;
}
