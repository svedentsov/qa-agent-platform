package com.example.ragollama.consciousness;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;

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
    @Column("boredom")
    private Double boredom;

    @NotNull
    @Column("growth")
    private Double growth;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
