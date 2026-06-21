package com.svedentsov.qa.orchestration.dto;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.codegeneration.api.dto.CodeGenerationRequest;
import com.svedentsov.qa.agent.openapi.api.dto.OpenApiSourceRequest;
import com.svedentsov.qa.chat.api.dto.ChatRequest;
import com.svedentsov.qa.orchestration.validation.ValidRequestPayload;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Schema(description = "Универсальный DTO для запросов к AI-оркестратору")
@ValidRequestPayload
public record UniversalRequest(
        @Schema(description = "Основной запрос или инструкция от пользователя")
        @Size(max = 4096)
        String query,

        @Schema(description = "Опциональный ID сессии")
        UUID sessionId,

        @Schema(description = "Опциональный ID родительского сообщения")
        UUID parentMessageId,

        @Schema(description = "Опциональный дополнительный контекст")
        String context,

        @Schema(description = "Опциональная история сообщений")
        @Valid
        List<MessageDto> history,

        @Schema(description = "Опциональные параметры для RAG-поиска")
        @Valid
        RagOptions ragOptions,

        @Schema(description = "Опциональный источник OpenAPI спецификации")
        @Valid
        OpenApiSourceRequest openApiSource,

        @Schema(description = "Опциональный список ID файлов")
        List<UUID> fileIds,

        @Schema(description = "Опциональный список ID страниц базы знаний")
        List<UUID> knowledgePageIds,

        @Schema(description = "Prompts applied to the user chat message")
        @Valid
        List<PromptUsageDto> promptUsages,

        @Schema(description = "Agents explicitly selected in the chat input")
        @Valid
        @Size(max = 5)
        List<AgentInvocationDto> agentMentions,

        @Schema(description = "Опциональное имя LLM-модели для выполнения запроса")
        @Size(max = 128)
        String modelName,

        @Schema(description = "Режим обработки сообщения. CHAT - обычный чат, AGENT - агентский workflow")
        InteractionMode mode
) {

    public AgentContext toAgentContext() {
        Map<String, Object> payload = new HashMap<>();
        if (query != null) payload.put("query", query);
        if (sessionId != null) payload.put("sessionId", sessionId);
        if (context != null) payload.put("context", context);
        if (history != null) payload.put("history", history);
        if (ragOptions != null) payload.put("ragOptions", ragOptions);
        if (openApiSource != null) payload.put("source", openApiSource);
        if (fileIds != null) payload.put("fileIds", fileIds);
        if (knowledgePageIds != null) payload.put("knowledgePageIds", knowledgePageIds);
        if (promptUsages != null) payload.put("promptUsages", promptUsages);
        if (agentMentions != null) payload.put("agentMentions", agentMentions);
        if (modelName != null) payload.put("modelName", modelName);
        if (mode != null) payload.put("mode", mode.name());
        return new AgentContext(payload);
    }

    @Schema(description = "Параметры для RAG-поиска")
    public record RagOptions(
            @Min(value = 1) @Max(value = 10) Integer topK,
            @DecimalMin("0.1") @DecimalMax("1.0") Double similarityThreshold
    ) {
    }

    public RagQueryRequest toRagQueryRequest() {
        Integer topK = (this.ragOptions != null) ? this.ragOptions.topK() : null;
        Double similarityThreshold = (this.ragOptions != null) ? this.ragOptions.similarityThreshold() : null;
        return new RagQueryRequest(this.query, this.sessionId, this.parentMessageId, topK, similarityThreshold, this.fileIds, this.knowledgePageIds, this.promptUsages, this.modelName);
    }

    public ChatRequest toChatRequest() {
        return new ChatRequest(this.query, this.sessionId, this.parentMessageId, this.promptUsages, this.agentMentions, this.modelName, this.mode);
    }

    public CodeGenerationRequest toCodeGenerationRequest() {
        return new CodeGenerationRequest(this.query, this.context != null ? this.context : "");
    }
}
