package com.svedentsov.qa.chat.api.dto;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.assistant.contract.AssistantPromptUsage;
import com.svedentsov.qa.assistant.contract.AssistantRuntimeStatus;
import com.svedentsov.qa.evaluation.model.ValidationReport;
import com.svedentsov.qa.monitoring.model.RagAuditLog;
import com.svedentsov.qa.optimization.model.TrustScoreReport;
import com.svedentsov.qa.rag.domain.model.QueryFormationStep;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Schema(description = "DTO для одного сообщения в чате с полным RAG-контекстом и вложениями")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChatMessageDto(
        UUID id,
        UUID parentId,
        MessageRole role,
        String content,

        @Schema(description = "Дата создания сообщения", type = "string", format = "date-time")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        OffsetDateTime createdAt,

        UUID taskId,
        String requestId,
        List<SourceCitation> sourceCitations,
        List<QueryFormationStep> queryFormationHistory,
        String finalPrompt,
        TrustScoreReport trustScoreReport,
        ValidationReport validationReport,
        GenerationStatsDto generationStats,
        List<Map<String, String>> attachments,
        List<AssistantPromptUsage> promptUsages,
        List<Map<String, Object>> workflowTrace,
        AssistantInteractionMode interactionMode,
        AssistantRuntimeStatus runtimeStatus,
        UUID branchId,
        UUID turnId
) {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final TypeReference<List<Map<String, Object>>> WORKFLOW_TRACE_TYPE = new TypeReference<>() {
    };

    public ChatMessageDto {
        sourceCitations = immutableSourceCitations(sourceCitations);
        queryFormationHistory = immutableQueryFormationHistory(queryFormationHistory);
        attachments = immutableStringMapList(attachments);
        promptUsages = immutableList(promptUsages);
        workflowTrace = immutableWorkflowTrace(workflowTrace);
    }

    @Schema(description = "Метрики генерации ответа")
    public record GenerationStatsDto(
            String model,
            Integer totalTokens,
            Long durationMs,
            Double tokensPerSecond,
            boolean tokenMetricsApplicable
    ) {
    }

    public static ChatMessageDto fromEntity(ChatMessage entity) {
        return createDto(entity, null, entity.getSourceCitations(), null, null, null, null);
    }

    public static ChatMessageDto fromEntityWithAudit(ChatMessage message, RagAuditLog auditLog) {
        return createDto(
                message,
                auditLog.getRequestId(),
                effectiveCitations(message, auditLog.getSourceCitations()),
                auditLog.getQueryFormationHistory(),
                auditLog.getFinalPrompt(),
                null,
                null
        );
    }

    private static ChatMessageDto createDto(
            ChatMessage entity,
            String requestId,
            List<SourceCitation> citations,
            List<QueryFormationStep> history,
            String auditPrompt,
            TrustScoreReport trustReport,
            ValidationReport validationReport
    ) {
        GenerationStatsDto stats = generationStats(entity);
        String finalPromptToUse = auditPrompt != null ? auditPrompt : entity.getFinalPrompt();
        String feedbackTargetId = requestId != null
                ? requestId
                : entity.getRole() == MessageRole.ASSISTANT && entity.getId() != null
                        ? entity.getId().toString()
                        : null;
        return new ChatMessageDto(
                entity.getId(),
                entity.getParentId(),
                entity.getRole(),
                entity.getContent(),
                entity.getCreatedAt(),
                entity.getTaskId(),
                feedbackTargetId,
                citations,
                history,
                finalPromptToUse,
                trustReport,
                validationReport,
                stats,
                entity.getAttachments(),
                entity.getPromptUsages(),
                workflowTrace(entity),
                entity.getInteractionMode(),
                entity.getRuntimeStatus(),
                entity.getBranchId(),
                entity.getTurnId()
        );
    }

    /**
     * History projection with an explicit authority order. Runtime agent messages may expose only
     * durable Evidence Ledger citations. Non-runtime agent paths (for example, the deterministic
     * extractive fast path) may reuse only citations stored atomically on their own assistant row;
     * audit-log citations never become an agent-message fallback. Legacy audit citations remain a
     * fallback for CHAT/RAG messages that predate the runtime ledger.
     */
    public static ChatMessageDto fromEntityWithResolvedCitations(
            ChatMessage message,
            RagAuditLog auditLog,
            List<SourceCitation> durableCitations
    ) {
        List<SourceCitation> citations;
        if (durableCitations != null && !durableCitations.isEmpty()) {
            citations = durableCitations;
        } else if (message.getInteractionMode() == AssistantInteractionMode.AGENT) {
            citations = message.getRuntimeStatus() == null
                    ? storedCitations(message)
                    : List.of();
        } else {
            citations = effectiveCitations(
                    message,
                    auditLog == null ? null : auditLog.getSourceCitations()
            );
        }
        return createDto(
                message,
                auditLog == null ? null : auditLog.getRequestId(),
                citations,
                auditLog == null ? null : auditLog.getQueryFormationHistory(),
                auditLog == null ? null : auditLog.getFinalPrompt(),
                null,
                null
        );
    }

    private static List<SourceCitation> storedCitations(ChatMessage message) {
        List<SourceCitation> citations = message.getSourceCitations();
        return citations == null ? List.of() : citations;
    }

    private static List<Map<String, Object>> workflowTrace(ChatMessage entity) {
        if (entity.getWorkflowTrace() == null) {
            return null;
        }
        String json = entity.getWorkflowTrace().asString();
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return OBJECT_MAPPER.readValue(json, WORKFLOW_TRACE_TYPE);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private static GenerationStatsDto generationStats(ChatMessage entity) {
        String model = entity.getModelName() != null && !entity.getModelName().isBlank()
                ? entity.getModelName()
                : null;
        Integer totalTokens = entity.getTotalTokens() != null && entity.getTotalTokens() > 0
                ? entity.getTotalTokens()
                : null;
        Long durationMs = entity.getDurationMs() != null && entity.getDurationMs() > 0
                ? entity.getDurationMs()
                : null;
        Double speed = null;
        if (totalTokens != null && durationMs != null && durationMs > 0) {
            speed = (double) totalTokens / (durationMs / 1000.0);
        }
        if (model == null && totalTokens == null && durationMs == null) {
            return null;
        }
        return new GenerationStatsDto(model, totalTokens, durationMs, speed, totalTokens != null);
    }

    private static List<SourceCitation> effectiveCitations(ChatMessage message, List<SourceCitation> auditCitations) {
        if (auditCitations != null && !auditCitations.isEmpty()) {
            return auditCitations;
        }
        return message.getSourceCitations();
    }

    private static <T> List<T> immutableList(List<T> values) {
        return values == null ? null : Collections.unmodifiableList(new ArrayList<>(values));
    }

    private static List<SourceCitation> immutableSourceCitations(List<SourceCitation> values) {
        if (values == null) {
            return null;
        }
        List<SourceCitation> snapshot = new ArrayList<>(values.size());
        for (SourceCitation citation : values) {
            snapshot.add(citation == null ? null : new SourceCitation(
                    citation.sourceName(),
                    citation.textSnippet(),
                    immutableObjectMap(citation.metadata()),
                    citation.chunkId(),
                    citation.similarityScore()
            ));
        }
        return Collections.unmodifiableList(snapshot);
    }

    private static List<QueryFormationStep> immutableQueryFormationHistory(List<QueryFormationStep> values) {
        if (values == null) {
            return null;
        }
        List<QueryFormationStep> snapshot = new ArrayList<>(values.size());
        for (QueryFormationStep step : values) {
            snapshot.add(step == null ? null : new QueryFormationStep(
                    step.stepName(),
                    step.description(),
                    immutableJsonValue(step.result())
            ));
        }
        return Collections.unmodifiableList(snapshot);
    }

    private static List<Map<String, String>> immutableStringMapList(List<Map<String, String>> values) {
        if (values == null) {
            return null;
        }
        List<Map<String, String>> snapshot = new ArrayList<>(values.size());
        for (Map<String, String> value : values) {
            snapshot.add(value == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(value)));
        }
        return Collections.unmodifiableList(snapshot);
    }

    private static List<Map<String, Object>> immutableWorkflowTrace(List<Map<String, Object>> values) {
        if (values == null) {
            return null;
        }
        List<Map<String, Object>> snapshot = new ArrayList<>(values.size());
        for (Map<String, Object> value : values) {
            snapshot.add(immutableObjectMap(workflowTraceWithTitle(value)));
        }
        return Collections.unmodifiableList(snapshot);
    }

    private static Map<String, Object> workflowTraceWithTitle(Map<String, Object> value) {
        if (value == null) {
            return null;
        }
        String title = workflowTraceTitle(value);
        Map<String, Object> snapshot = new LinkedHashMap<>();
        boolean titleWritten = false;
        for (Map.Entry<String, Object> entry : value.entrySet()) {
            if ("title".equals(entry.getKey())) {
                if (hasText(entry.getValue())) {
                    snapshot.put(entry.getKey(), entry.getValue());
                    titleWritten = true;
                }
                continue;
            }
            snapshot.put(entry.getKey(), entry.getValue());
            if ("event".equals(entry.getKey()) && title != null) {
                snapshot.put("title", title);
                titleWritten = true;
            }
        }
        if (!titleWritten && title != null) {
            snapshot.put("title", title);
        }
        return snapshot;
    }

    private static String workflowTraceTitle(Map<String, Object> value) {
        if (value == null) {
            return null;
        }
        String title = textValue(value.get("title"));
        if (title != null) {
            return title;
        }
        title = traceDetailText(value.get("details"), "title", "summary", "reason");
        if (title != null) {
            return title;
        }
        title = traceNestedDetailText(value.get("details"), "title", "summary", "reason", "message");
        if (title != null) {
            return title;
        }
        title = textValue(value.get("message"));
        if (title != null) {
            return title;
        }
        return null;
    }

    private static String traceDetailText(Object details, String... keys) {
        if (!(details instanceof Map<?, ?> map) || map.isEmpty()) {
            return null;
        }
        for (String key : keys) {
            String value = textValue(map.get(key));
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private static String traceNestedDetailText(Object details, String... keys) {
        if (!(details instanceof Map<?, ?> map)) {
            return null;
        }
        return traceDetailText(map.get("details"), keys);
    }

    private static boolean hasText(Object value) {
        return textValue(value) != null;
    }

    private static String textValue(Object value) {
        if (value instanceof String string && !string.isBlank()) {
            return string.trim();
        }
        if (value instanceof Number || value instanceof Boolean) {
            return value.toString();
        }
        return null;
    }

    private static Map<String, Object> immutableObjectMap(Map<String, Object> values) {
        if (values == null) {
            return null;
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        values.forEach((key, value) -> snapshot.put(key, immutableJsonValue(value)));
        return Collections.unmodifiableMap(snapshot);
    }

    private static Object immutableJsonValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> snapshot = new LinkedHashMap<>();
            map.forEach((key, nestedValue) -> snapshot.put(key, immutableJsonValue(nestedValue)));
            return Collections.unmodifiableMap(snapshot);
        }
        if (value instanceof List<?> list) {
            List<Object> snapshot = new ArrayList<>(list.size());
            for (Object item : list) {
                snapshot.add(immutableJsonValue(item));
            }
            return Collections.unmodifiableList(snapshot);
        }
        return value;
    }
}
