package com.svedentsov.qa.orchestration.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.svedentsov.qa.agent.buganalysis.model.BugAnalysisReport;
import com.svedentsov.qa.agent.codegeneration.api.dto.CodeGenerationResponse;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.assistant.contract.AssistantErrorCode;
import com.svedentsov.qa.orchestration.OrchestrationErrorFactory;
import com.svedentsov.qa.rag.api.dto.StreamingResponsePart;
import com.svedentsov.qa.rag.domain.model.QueryFormationStep;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.*;

/**
 * Задает локальный контракт Universal Response для контура DTO универсального orchestration API.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = UniversalResponse.TaskStarted.class, name = "task_started"),
    @JsonSubTypes.Type(value = UniversalResponse.StatusUpdate.class, name = "status_update"),
    @JsonSubTypes.Type(value = UniversalResponse.ThinkingThought.class, name = "thinking_thought"),
    @JsonSubTypes.Type(value = UniversalResponse.Content.class, name = "content"),
    @JsonSubTypes.Type(value = UniversalResponse.Sources.class, name = "sources"),
    @JsonSubTypes.Type(value = UniversalResponse.WorkflowTrace.class, name = "workflow_trace"),
    @JsonSubTypes.Type(value = UniversalResponse.Code.class, name = "code"),
    @JsonSubTypes.Type(value = UniversalResponse.Done.class, name = "done"),
    @JsonSubTypes.Type(value = UniversalResponse.Error.class, name = "error"),
    @JsonSubTypes.Type(value = UniversalResponse.BugAnalysis.class, name = "bugAnalysis"),
    @JsonSubTypes.Type(value = UniversalResponse.Statistics.class, name = "stats")})
@JsonInclude(JsonInclude.Include.NON_NULL)
public sealed interface UniversalResponse {

    /**
     * Хранит компактный набор данных Task Started, передаваемый внутри контура DTO универсального orchestration API.
     */
    record TaskStarted(UUID taskId) implements UniversalResponse {
    }

    /**
     * Хранит компактный набор данных Status Update, передаваемый внутри контура DTO универсального orchestration API.
     */
    record StatusUpdate(String text) implements UniversalResponse {
    }

    /**
     * Хранит компактный набор данных Thinking Thought, передаваемый внутри контура DTO универсального orchestration API.
     */
    record ThinkingThought(String stepName, ThoughtStatus status) implements UniversalResponse {
    }

    /**
     * Перечисляет допустимые значения Thought Status для контура DTO универсального orchestration API.
     */
    enum ThoughtStatus {RUNNING, COMPLETED}

    /**
     * Хранит компактный набор данных Content, передаваемый внутри контура DTO универсального orchestration API.
     */
    record Content(String text) implements UniversalResponse {
    }

    /**
     * Хранит компактный набор данных Sources, передаваемый внутри контура DTO универсального orchestration API.
     */
    record Sources(List<SourceCitation> sources, List<QueryFormationStep> queryFormationHistory,
                   String finalPrompt) implements UniversalResponse {
        public Sources {
            sources = immutableListOrNull(sources);
            queryFormationHistory = immutableListOrNull(queryFormationHistory);
        }
    }

    /**
     * Хранит компактный набор данных Workflow Trace, передаваемый внутри контура DTO универсального orchestration API.
     */
    record WorkflowTrace(String event, String title, String message,
                         Map<String, Object> details) implements UniversalResponse {
        public WorkflowTrace(String event, String message, Map<String, Object> details) {
            this(event, null, message, details);
        }

        public WorkflowTrace {
            details = immutableObjectMapOrNull(details);
            title = workflowTraceTitle(title, message, details, event);
        }
    }

    /**
     * Хранит компактный набор данных Code, передаваемый внутри контура DTO универсального orchestration API.
     */
    record Code(String generatedCode, String language, String finalPrompt) implements UniversalResponse {
    }

    /**
     * Хранит компактный набор данных Bug Analysis, передаваемый внутри контура DTO универсального orchestration API.
     */
    record BugAnalysis(BugAnalysisReport analysis) implements UniversalResponse {
    }

    /**
     * Хранит компактный набор данных Done, передаваемый внутри контура DTO универсального orchestration API.
     */
    record Done(String message, AgentRuntimeStatus runtimeStatus) implements UniversalResponse {
        public Done(String message) {
            this(message, null);
        }
    }

    /**
     * Хранит компактный набор данных Error, передаваемый внутри контура DTO универсального orchestration API.
     */
    record Error(String message, AssistantErrorCode code, boolean retryable, String diagnosticReference)
            implements UniversalResponse {
        public Error {
            message = message == null || message.isBlank() ? "Assistant operation failed." : message.trim();
            code = code == null ? AssistantErrorCode.INTERNAL_FAILURE : code;
            retryable = code.retryable();
            diagnosticReference = diagnosticReference == null ? "" : diagnosticReference.trim();
        }
    }

    /**
     * Хранит компактный набор данных Statistics, передаваемый внутри контура DTO универсального orchestration API.
     */
    @Schema(description = "Метрики генерации (модель, скорость, токены)")
    record Statistics(
        String model,
        Integer totalTokens,
        Long durationMs,
        Double tokensPerSecond,
        boolean tokenMetricsApplicable
    ) implements UniversalResponse {
    }

    static UniversalResponse from(StreamingResponsePart part) {
        return switch (part) {
            case StreamingResponsePart.Content c -> new Content(c.text());
            case StreamingResponsePart.Sources s ->
                new Sources(s.sources(), s.queryFormationHistory(), s.finalPrompt());
            case StreamingResponsePart.Done d -> new Done(d.message());
            case StreamingResponsePart.Error e ->
                OrchestrationErrorFactory.of(AssistantErrorCode.PROVIDER_FAILURE, "Сервис ИИ не смог сформировать ответ.");
            case StreamingResponsePart.Statistics s ->
                new Statistics(s.model(), s.totalTokens(), s.durationMs(), s.tokensPerSecond(), s.tokenMetricsApplicable());
        };
    }

    static UniversalResponse from(String textChunk) {
        return new Content(textChunk);
    }

    static UniversalResponse from(CodeGenerationResponse response) {
        return new Code(response.generatedCode(), response.language(), response.finalPrompt());
    }

    static UniversalResponse from(BugAnalysisReport response) {
        return new BugAnalysis(response);
    }

    static UniversalResponse from(UniversalSyncResponse syncResponse) {
        if (syncResponse.bugAnalysisResponse() != null) {
            return new BugAnalysis(syncResponse.bugAnalysisResponse());
        }
        if (syncResponse.generatedCode() != null) {
            return new Code(syncResponse.generatedCode(), syncResponse.language(), syncResponse.finalPrompt());
        }
        return new Content(syncResponse.answer() != null ? syncResponse.answer() : "");
    }

    private static <T> List<T> immutableListOrNull(List<T> values) {
        return values == null ? null : List.copyOf(values);
    }

    private static Map<String, Object> immutableObjectMapOrNull(Map<String, Object> values) {
        if (values == null) {
            return null;
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        values.forEach((key, value) -> snapshot.put(key, immutableJsonValue(value)));
        return Collections.unmodifiableMap(snapshot);
    }

    private static String workflowTraceTitle(
        String explicitTitle,
        String message,
        Map<String, Object> details,
        String event
    ) {
        String title = textValue(explicitTitle);
        if (title != null) {
            return title;
        }
        title = traceDetailText(details, "title", "summary", "reason");
        if (title != null) {
            return title;
        }
        title = traceNestedDetailText(details, "title", "summary", "reason", "message");
        if (title != null) {
            return title;
        }
        title = textValue(message);
        if (title != null) {
            return title;
        }
        return null;
    }

    private static String traceDetailText(Map<String, Object> details, String... keys) {
        if (details == null || details.isEmpty()) {
            return null;
        }
        for (String key : keys) {
            String value = textValue(details.get(key));
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private static String traceNestedDetailText(Map<String, Object> details, String... keys) {
        if (details == null || !(details.get("details") instanceof Map<?, ?> nested)) {
            return null;
        }
        for (String key : keys) {
            String value = textValue(nested.get(key));
            if (value != null) {
                return value;
            }
        }
        return null;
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
