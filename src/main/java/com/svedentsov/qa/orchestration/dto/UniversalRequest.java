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

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Хранит компактный набор данных Universal Request, передаваемый внутри контура DTO универсального orchestration API.
 */
@Schema(description = "Универсальный объект передачи данных для запросов к ИИ-оркестратору")
@ValidRequestPayload
public record UniversalRequest(
        @Schema(description = "Основной запрос или инструкция от пользователя")
        @Size(max = 4096)
        String query,

        @Schema(description = "Опциональный идентификатор сессии")
        UUID sessionId,

        @Schema(description = "Опциональный идентификатор родительского сообщения")
        UUID parentMessageId,

        @Schema(description = "Опциональный дополнительный контекст")
        String context,

        @Schema(description = "Опциональная история сообщений")
        @Valid
        List<MessageDto> history,

        @Schema(description = "Опциональные параметры для поиска по базе знаний")
        @Valid
        RagOptions ragOptions,

        @Schema(description = "Опциональный источник спецификации интерфейса")
        @Valid
        OpenApiSourceRequest openApiSource,

        @Schema(description = "Опциональный список идентификаторов файлов")
        List<UUID> fileIds,

        @Schema(description = "Опциональный список идентификаторов страниц базы знаний")
        List<UUID> knowledgePageIds,

        @Schema(description = "Промпты, примененные к пользовательскому сообщению чата")
        @Valid
        List<PromptUsageDto> promptUsages,

        @Schema(description = "Агенты, явно выбранные в поле ввода чата")
        @Valid
        @Size(max = 5)
        List<AgentInvocationDto> agentMentions,

        @Schema(description = "Опциональное имя языковой модели для выполнения запроса")
        @Size(max = 128)
        String modelName,

        @Schema(description = "Режим обработки сообщения: обычный чат или агентский рабочий процесс")
        InteractionMode mode
) {

    public UniversalRequest {
        history = immutableList(history);
        fileIds = immutableList(fileIds);
        knowledgePageIds = immutableList(knowledgePageIds);
        promptUsages = immutableList(promptUsages);
        agentMentions = immutableList(agentMentions);
    }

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

    /**
     * Хранит компактный набор данных RAG Options, передаваемый внутри контура DTO универсального orchestration API.
     */
    @Schema(description = "Параметры для поиска по базе знаний")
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

    private static <T> List<T> immutableList(List<T> values) {
        return values == null ? null : Collections.unmodifiableList(new ArrayList<>(values));
    }
}
