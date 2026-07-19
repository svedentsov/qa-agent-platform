package com.svedentsov.qa.orchestration.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.agent.buganalysis.model.BugAnalysisReport;
import com.svedentsov.qa.agent.codegeneration.api.dto.CodeGenerationResponse;
import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.chat.api.dto.ChatResponse;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.rag.api.dto.RagQueryResponse;
import com.svedentsov.qa.rag.domain.model.QueryFormationStep;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Хранит компактный набор данных Universal Sync Response, передаваемый внутри контура DTO универсального orchestration API.
 */
@Schema(description = "Универсальный объект передачи данных для полного непотокового ответа")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record UniversalSyncResponse(
    String answer,
    String generatedCode,
    String language,
    List<SourceCitation> sourceCitations,
    List<QueryFormationStep> queryFormationHistory,
    String finalPrompt,
    UUID sessionId,
    QueryIntent intent,
    BugAnalysisReport bugAnalysisResponse,
    Integer totalTokens,
    Long durationMs,
    String modelName,
    AgentRuntimeStatus runtimeStatus
) {
    public UniversalSyncResponse(
        String answer,
        String generatedCode,
        String language,
        List<SourceCitation> sourceCitations,
        List<QueryFormationStep> queryFormationHistory,
        String finalPrompt,
        UUID sessionId,
        QueryIntent intent,
        BugAnalysisReport bugAnalysisResponse,
        Integer totalTokens,
        Long durationMs,
        String modelName
    ) {
        this(
            answer,
            generatedCode,
            language,
            sourceCitations,
            queryFormationHistory,
            finalPrompt,
            sessionId,
            intent,
            bugAnalysisResponse,
            totalTokens,
            durationMs,
            modelName,
            null
        );
    }

    public static UniversalSyncResponse from(RagQueryResponse response, QueryIntent intent) {
        return new UniversalSyncResponse(
            response.answer(), null, null, response.sourceCitations(),
            response.queryFormationHistory(), response.finalPrompt(),
            response.sessionId(), intent, null,
            response.totalTokens(), response.durationMs(), response.modelName());
    }

    public static UniversalSyncResponse from(ChatResponse response, QueryIntent intent) {
        return new UniversalSyncResponse(
            response.responseMessage(), null, null, null,
            null, response.finalPrompt(),
            response.sessionId(), intent, null,
            null, null, null);
    }

    public static UniversalSyncResponse from(CodeGenerationResponse response, QueryIntent intent) {
        return new UniversalSyncResponse(
            null, response.generatedCode(), response.language(), null,
            null, response.finalPrompt(),
            null, intent, null, null, null, null);
    }

    public static UniversalSyncResponse from(BugAnalysisReport response, QueryIntent intent) {
        return new UniversalSyncResponse(null, null, null, null, null, null, null, intent, response, null, null, null);
    }

    public static UniversalSyncResponse from(String summary, QueryIntent intent) {
        return new UniversalSyncResponse(summary, null, null, null, null, null, null, intent, null, null, null, null);
    }

    public static UniversalSyncResponse from(List<UniversalResponse> parts, QueryIntent intent) {
        String aggregatedContent = parts.stream()
            .filter(p -> p instanceof UniversalResponse.Content)
            .map(p -> ((UniversalResponse.Content) p).text())
            .collect(Collectors.joining());

        UniversalResponse.Sources sourcesPart = parts.stream()
            .filter(p -> p instanceof UniversalResponse.Sources)
            .map(p -> (UniversalResponse.Sources) p)
            .findFirst().orElse(null);

        UniversalResponse.Statistics statsPart = parts.stream()
            .filter(p -> p instanceof UniversalResponse.Statistics)
            .map(p -> (UniversalResponse.Statistics) p)
            .findFirst().orElse(null);

        UniversalResponse.Done donePart = parts.stream()
            .filter(p -> p instanceof UniversalResponse.Done)
            .map(p -> (UniversalResponse.Done) p)
            .reduce((first, second) -> second)
            .orElse(null);

        return new UniversalSyncResponse(
            aggregatedContent.isEmpty() ? null : aggregatedContent,
            null, null,
            (sourcesPart != null) ? sourcesPart.sources() : null,
            (sourcesPart != null) ? sourcesPart.queryFormationHistory() : null,
            (sourcesPart != null) ? sourcesPart.finalPrompt() : null,
            null,
            intent,
            null,
            (statsPart != null) ? statsPart.totalTokens() : null,
            (statsPart != null) ? statsPart.durationMs() : null,
            (statsPart != null) ? statsPart.model() : null,
            (donePart != null) ? donePart.runtimeStatus() : null
        );
    }
}
