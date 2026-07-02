package com.svedentsov.qa.chat.domain.model;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.PromptUsageDto;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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

    @Column("final_prompt")
    private String finalPrompt;

    @Column("model_name")
    private String modelName;

    @Column("total_tokens")
    private Integer totalTokens;

    @Column("duration_ms")
    private Long durationMs;

    @Column("attachments")
    private List<Map<String, String>> attachments;

    @Column("prompt_usages")
    private List<PromptUsageDto> promptUsages;

    @Column("workflow_trace")
    private Json workflowTrace;

    @Column("source_citations")
    private List<SourceCitation> sourceCitations;

    @Column("interaction_mode")
    private InteractionMode interactionMode;

    @NotNull
    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @Version
    private Long version;
}
