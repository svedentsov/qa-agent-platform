package com.example.ragollama.chat.domain.model;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Сущность, представляющая одно сообщение в диалоге, адаптированная для R2DBC.
 * <p>
 * В эту версию добавлены поля для хранения полного контекста генерации:
 * <ul>
 *     <li>{@code finalPrompt}: для полной воспроизводимости и отладки.</li>
 * </ul>
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@ToString(exclude = {"content", "finalPrompt"})
@EqualsAndHashCode(of = "id")
@Table("chat_messages")
public class ChatMessage {

    @Id
    private UUID id;

    @Column("session_id")
    private UUID sessionId;

    @Column("parent_id")
    private UUID parentId;

    @Column("task_id")
    private UUID taskId;

    @NotNull
    @Column("role")
    private MessageRole role;

    @NotNull
    @Column("content")
    private String content;

    /**
     * Финальный промпт, который был отправлен в LLM для генерации этого сообщения.
     * Сохраняется для обеспечения полной наблюдаемости и возможности отладки.
     */
    @Column("final_prompt")
    private String finalPrompt;

    @NotNull
    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @Version
    private Long version;
}
