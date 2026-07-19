package com.svedentsov.qa.chat.domain.model;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.assistant.contract.AssistantPromptUsage;
import com.svedentsov.qa.assistant.contract.AssistantRuntimeStatus;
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

    @Column("branch_id")
    private UUID branchId;

    @Column("turn_id")
    private UUID turnId;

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
    private List<AssistantPromptUsage> promptUsages;

    @Column("workflow_trace")
    private Json workflowTrace;

    @Column("runtime_status")
    private AssistantRuntimeStatus runtimeStatus;

    @Column("source_citations")
    private List<SourceCitation> sourceCitations;

    @Column("interaction_mode")
    private AssistantInteractionMode interactionMode;

    @NotNull
    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @Version
    private Long version;
}
