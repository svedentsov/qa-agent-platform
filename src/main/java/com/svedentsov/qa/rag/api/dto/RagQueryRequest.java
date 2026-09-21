package com.svedentsov.qa.rag.api.dto;

import com.svedentsov.qa.assistant.contract.AssistantPromptUsage;
import com.svedentsov.qa.assistant.contract.AssistantRagOptions;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Schema(description = "DTO для RAG-запроса с поддержкой сессий, файлов и базы знаний")
public record RagQueryRequest(
        @Schema(description = "Вопрос пользователя", requiredMode = Schema.RequiredMode.REQUIRED, example = "Что такое Spring Boot?")
        @NotBlank(message = "Запрос не может быть пустым")
        @Size(max = 2048, message = "Запрос не должен превышать 2048 символов")
        String query,

        @Schema(description = "Опциональный ID сессии для продолжения диалога")
        UUID sessionId,

        @Schema(description = "Опциональный ID родительского сообщения")
        UUID parentMessageId,

        @Schema(description = "Количество извлекаемых чанков", defaultValue = "4")
        Integer topK,

        @Schema(description = "Порог схожести (0.1-1.0)", defaultValue = "0.7")
        Double similarityThreshold,

        @Schema(description = "Опциональный список ID файлов для контекста")
        List<UUID> fileIds,

        @Schema(description = "Опциональный список ID страниц базы знаний для контекста")
        List<UUID> knowledgePageIds,

        @Schema(description = "Промпты, примененные к сообщению пользователя")
        List<AssistantPromptUsage> promptUsages,

        @Schema(description = "Опциональное имя LLM-модели для выполнения запроса")
        @Size(max = 128)
        String modelName,

        @Schema(
                description = "Стабильный идентификатор пользовательского хода для безопасного повтора",
                requiredMode = Schema.RequiredMode.REQUIRED
        )
        @NotNull(message = "Идентификатор пользовательского хода обязателен")
        UUID clientTurnId
) {
    public RagQueryRequest {
        fileIds = immutableList(fileIds);
        knowledgePageIds = immutableList(knowledgePageIds);
        promptUsages = immutableList(promptUsages);
        if (topK == null) topK = 4;
        if (similarityThreshold == null) similarityThreshold = 0.7;
    }

    /** Временный конструктор только для исходной совместимости внутренних вычислений. */
    public RagQueryRequest(
            String query,
            UUID sessionId,
            UUID parentMessageId,
            Integer topK,
            Double similarityThreshold,
            List<UUID> fileIds,
            List<UUID> knowledgePageIds,
            List<AssistantPromptUsage> promptUsages,
            String modelName
    ) {
        this(query, sessionId, parentMessageId, topK, similarityThreshold, fileIds, knowledgePageIds,
                promptUsages, modelName, null);
    }

    public AssistantTurnRequest toAssistantTurnRequest(UUID projectId) {
        AssistantRagOptions ragOptions = new AssistantRagOptions(projectId, this.topK, this.similarityThreshold);
        return new AssistantTurnRequest(
                this.query, this.sessionId, this.parentMessageId, null, null, ragOptions,
                null,
                this.fileIds, this.knowledgePageIds, this.promptUsages, null, this.modelName, null,
                this.clientTurnId);
    }

    private static <T> List<T> immutableList(List<T> values) {
        return values == null ? null : Collections.unmodifiableList(new ArrayList<>(values));
    }
}
