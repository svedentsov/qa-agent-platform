package com.svedentsov.rag.orchestration.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.svedentsov.rag.agent.buganalysis.model.BugAnalysisReport;
import com.svedentsov.rag.agent.codegeneration.api.dto.CodeGenerationResponse;
import com.svedentsov.rag.rag.api.dto.StreamingResponsePart;
import com.svedentsov.rag.rag.domain.model.QueryFormationStep;
import com.svedentsov.rag.rag.domain.model.SourceCitation;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = UniversalResponse.TaskStarted.class, name = "task_started"),
        @JsonSubTypes.Type(value = UniversalResponse.StatusUpdate.class, name = "status_update"),
        @JsonSubTypes.Type(value = UniversalResponse.ThinkingThought.class, name = "thinking_thought"),
        @JsonSubTypes.Type(value = UniversalResponse.Content.class, name = "content"),
        @JsonSubTypes.Type(value = UniversalResponse.Sources.class, name = "sources"),
        @JsonSubTypes.Type(value = UniversalResponse.Code.class, name = "code"),
        @JsonSubTypes.Type(value = UniversalResponse.Done.class, name = "done"),
        @JsonSubTypes.Type(value = UniversalResponse.Error.class, name = "error"),
        @JsonSubTypes.Type(value = UniversalResponse.BugAnalysis.class, name = "bugAnalysis"),
        @JsonSubTypes.Type(value = UniversalResponse.Statistics.class, name = "stats")})
@JsonInclude(JsonInclude.Include.NON_NULL)
public sealed interface UniversalResponse {

    record TaskStarted(UUID taskId) implements UniversalResponse {
    }

    record StatusUpdate(String text) implements UniversalResponse {
    }

    record ThinkingThought(String stepName, ThoughtStatus status) implements UniversalResponse {
    }

    enum ThoughtStatus {RUNNING, COMPLETED}

    record Content(String text) implements UniversalResponse {
    }

    record Sources(List<SourceCitation> sources, List<QueryFormationStep> queryFormationHistory,
                   String finalPrompt) implements UniversalResponse {
    }

    record Code(String generatedCode, String language, String finalPrompt) implements UniversalResponse {
    }

    record BugAnalysis(BugAnalysisReport analysis) implements UniversalResponse {
    }

    record Done(String message) implements UniversalResponse {
    }

    record Error(String message) implements UniversalResponse {
    }

    @Schema(description = "Метрики генерации (модель, скорость, токены)")
    record Statistics(
            String model,
            Integer totalTokens,
            Long durationMs,
            Double tokensPerSecond
    ) implements UniversalResponse {
    }

    static UniversalResponse from(StreamingResponsePart part) {
        return switch (part) {
            case StreamingResponsePart.Content c -> new Content(c.text());
            case StreamingResponsePart.Sources s ->
                    new Sources(s.sources(), s.queryFormationHistory(), s.finalPrompt());
            case StreamingResponsePart.Done d -> new Done(d.message());
            case StreamingResponsePart.Error e -> new Error(e.message());
            case StreamingResponsePart.Statistics s ->
                    new Statistics(s.model(), s.totalTokens(), s.durationMs(), s.tokensPerSecond());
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
}
