package com.svedentsov.qa.orchestration.compatibility;

import com.svedentsov.qa.agent.buganalysis.model.BugAnalysisReport;
import com.svedentsov.qa.agent.openapi.api.dto.OpenApiSourceRequest;
import com.svedentsov.qa.assistant.contract.*;
import com.svedentsov.qa.orchestration.OrchestrationErrorFactory;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.dto.PromptUsageDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationFileDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.rag.domain.model.QueryFormationStep;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Adapter kept outside assistant-contract so legacy feature DTOs cannot leak into the neutral API. */
@Component
public class UniversalAssistantContractMapper {

    public static UniversalRequest toUniversalRequest(AssistantTurnRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request is required");
        }
        UniversalRequest.RagOptions ragOptions = request.ragOptions() == null
                ? null
                : new UniversalRequest.RagOptions(
                        request.ragOptions().projectId(),
                        request.ragOptions().topK(), request.ragOptions().similarityThreshold());
        return new UniversalRequest(
                request.query(),
                request.sessionId(),
                request.parentMessageId(),
                request.context(),
                mapNullable(request.history(), UniversalAssistantContractMapper::toLegacyMessage),
                ragOptions,
                toLegacyOpenApiSource(request.openApiSource()),
                request.fileIds(),
                request.knowledgePageIds(),
                mapNullable(request.promptUsages(), UniversalAssistantContractMapper::toLegacyPromptUsage),
                mapNullable(request.agentMentions(), UniversalAssistantContractMapper::toLegacyAgent),
                request.modelName(),
                request.mode() == null ? null : InteractionMode.valueOf(request.mode().name()),
                request.clientTurnId()
        );
    }

    public static AssistantTurnRequest toAssistantTurnRequest(UniversalRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request is required");
        }
        AssistantRagOptions ragOptions = request.ragOptions() == null
                ? null
                : new AssistantRagOptions(
                        request.ragOptions().projectId(),
                        request.ragOptions().topK(), request.ragOptions().similarityThreshold());
        return new AssistantTurnRequest(
                request.query(),
                request.sessionId(),
                request.parentMessageId(),
                request.context(),
                mapNullable(request.history(), UniversalAssistantContractMapper::toAssistantMessage),
                ragOptions,
                toAssistantOpenApiSource(request.openApiSource()),
                request.fileIds(),
                request.knowledgePageIds(),
                toAssistantPromptUsages(request.promptUsages()),
                toAssistantAgentInvocations(request.agentMentions()),
                request.modelName(),
                toAssistantInteractionMode(request.mode()),
                request.clientTurnId()
        );
    }

    public static List<AssistantPromptUsage> toAssistantPromptUsages(List<PromptUsageDto> values) {
        return mapNullable(values, UniversalAssistantContractMapper::toAssistantPromptUsage);
    }

    public static List<AssistantAgentInvocation> toAssistantAgentInvocations(List<AgentInvocationDto> values) {
        return mapNullable(values, UniversalAssistantContractMapper::toAssistantAgent);
    }

    public static List<SkillInvocationDto> toLegacySkillInvocations(List<AssistantSkillInvocation> values) {
        return mapNullable(values, UniversalAssistantContractMapper::toLegacySkill);
    }

    public static List<AssistantSkillInvocation> toAssistantSkillInvocations(List<SkillInvocationDto> values) {
        return mapNullable(values, UniversalAssistantContractMapper::toAssistantSkill);
    }

    public static AssistantInteractionMode toAssistantInteractionMode(InteractionMode mode) {
        return mode == null ? null : AssistantInteractionMode.valueOf(mode.name());
    }

    public static AssistantStreamEvent toStreamEvent(UniversalResponse response) {
        if (response == null) {
            return new AssistantStreamEvent.Error(
                    "Assistant returned no event.", AssistantErrorCode.INTERNAL_FAILURE, false, "");
        }
        return switch (response) {
            case UniversalResponse.TaskStarted value -> new AssistantStreamEvent.TaskStarted(value.taskId());
            case UniversalResponse.StatusUpdate value -> new AssistantStreamEvent.StatusUpdate(value.text());
            case UniversalResponse.ThinkingThought value -> new AssistantStreamEvent.ThinkingThought(
                    value.stepName(), AssistantStreamEvent.ThoughtStatus.valueOf(value.status().name()));
            case UniversalResponse.Content value -> new AssistantStreamEvent.Content(value.text());
            case UniversalResponse.Sources value -> new AssistantStreamEvent.Sources(
                    mapNullable(value.sources(), UniversalAssistantContractMapper::toAssistantSource),
                    mapNullable(value.queryFormationHistory(), UniversalAssistantContractMapper::toAssistantQueryStep),
                    value.finalPrompt());
            case UniversalResponse.WorkflowTrace value -> new AssistantStreamEvent.WorkflowTrace(
                    value.event(), value.title(), value.message(), value.details());
            case UniversalResponse.Code value -> new AssistantStreamEvent.Code(
                    value.generatedCode(), value.language(), value.finalPrompt());
            case UniversalResponse.BugAnalysis value -> new AssistantStreamEvent.BugAnalysis(value.analysis());
            case UniversalResponse.Done value -> new AssistantStreamEvent.Done(
                    value.message(), value.runtimeStatus() == null
                            ? null
                            : AssistantRuntimeStatus.valueOf(value.runtimeStatus().name()));
            case UniversalResponse.Error value -> new AssistantStreamEvent.Error(
                    value.message(), value.code(), value.retryable(), value.diagnosticReference());
            case UniversalResponse.Statistics value -> new AssistantStreamEvent.Statistics(
                    value.model(), value.totalTokens(), value.durationMs(), value.tokensPerSecond(),
                    value.tokenMetricsApplicable());
        };
    }

    public static UniversalResponse toUniversalResponse(AssistantStreamEvent event) {
        if (event == null) {
            return OrchestrationErrorFactory.of(
                    AssistantErrorCode.INTERNAL_FAILURE,
                    "Assistant returned no event.");
        }
        return switch (event) {
            case AssistantStreamEvent.TaskStarted value -> new UniversalResponse.TaskStarted(value.taskId());
            case AssistantStreamEvent.StatusUpdate value -> new UniversalResponse.StatusUpdate(value.text());
            case AssistantStreamEvent.ThinkingThought value -> new UniversalResponse.ThinkingThought(
                    value.stepName(), UniversalResponse.ThoughtStatus.valueOf(value.status().name()));
            case AssistantStreamEvent.Content value -> new UniversalResponse.Content(value.text());
            case AssistantStreamEvent.Sources value -> new UniversalResponse.Sources(
                    mapNullable(value.sources(), UniversalAssistantContractMapper::toLegacySource),
                    mapNullable(value.queryFormationHistory(), UniversalAssistantContractMapper::toLegacyQueryStep),
                    value.finalPrompt());
            case AssistantStreamEvent.WorkflowTrace value -> new UniversalResponse.WorkflowTrace(
                    value.event(), value.title(), value.message(), value.details());
            case AssistantStreamEvent.Code value -> new UniversalResponse.Code(
                    value.generatedCode(), value.language(), value.finalPrompt());
            case AssistantStreamEvent.BugAnalysis value -> new UniversalResponse.BugAnalysis(
                    value.analysis() instanceof BugAnalysisReport report ? report : null);
            case AssistantStreamEvent.Done value -> new UniversalResponse.Done(
                    value.message(), value.runtimeStatus() == null
                            ? null
                            : AgentRuntimeStatus.valueOf(value.runtimeStatus().name()));
            case AssistantStreamEvent.Error value -> OrchestrationErrorFactory.of(
                    value.code(), value.message(), value.diagnosticReference());
            case AssistantStreamEvent.Statistics value -> new UniversalResponse.Statistics(
                    value.model(), value.totalTokens(), value.durationMs(), value.tokensPerSecond(),
                    value.tokenMetricsApplicable());
        };
    }

    public AssistantTurnCommand toCommand(UUID commandId, UniversalRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request is required");
        }
        return new AssistantTurnCommand(
                commandId,
                request.sessionId(),
                request.parentMessageId(),
                request.query(),
                request.context(),
                request.modelName(),
                request.mode() == null ? null : request.mode().name(),
                request.fileIds(),
                request.knowledgePageIds(),
                Map.of("legacyAdapter", "UniversalRequest")
        );
    }

    public AssistantEventPayload toPayload(UniversalResponse response) {
        if (response == null) {
            return new AssistantEventPayload.Failed(
                    new AssistantError(AssistantErrorCode.INTERNAL_FAILURE, "Assistant returned no event.", ""),
                    AssistantTurnOutcome.PARTIAL
            );
        }
        return switch (response) {
            case UniversalResponse.TaskStarted value -> new AssistantEventPayload.RunStarted(value.taskId());
            case UniversalResponse.StatusUpdate value -> new AssistantEventPayload.Progress("status", value.text());
            case UniversalResponse.ThinkingThought value ->
                    new AssistantEventPayload.Progress(value.stepName(), value.status().name());
            case UniversalResponse.Content value -> new AssistantEventPayload.Content(value.text());
            case UniversalResponse.WorkflowTrace value ->
                    new AssistantEventPayload.Trace(value.event(), value.title(), value.message(), value.details());
            case UniversalResponse.Done value -> new AssistantEventPayload.Completed(
                    value.message(), value.runtimeStatus() == null
                            ? AssistantTurnOutcome.SUCCEEDED
                            : toContractOutcome(TurnOutcome.fromRuntimeStatus(value.runtimeStatus()))
            );
            case UniversalResponse.Error value -> new AssistantEventPayload.Failed(
                    new AssistantError(value.code(), value.message(), value.diagnosticReference()),
                    AssistantTurnOutcome.FAILED
            );
            case UniversalResponse.Code value -> new AssistantEventPayload.Code(
                    safe(value.generatedCode()), safe(value.language()), safe(value.finalPrompt())
            );
            case UniversalResponse.Sources value -> new AssistantEventPayload.Sources(
                    value.sources() == null ? List.of() : value.sources().stream()
                            .map(source -> new AssistantSourceCitation(
                                    source.sourceName(), source.textSnippet(), source.metadata(), source.chunkId(),
                                    source.similarityScore() == null ? null : source.similarityScore().doubleValue()
                            )).toList(),
                    value.queryFormationHistory() == null ? List.of() : value.queryFormationHistory().stream()
                            .map(step -> new AssistantQueryStep(step.stepName(), step.description(), step.result()))
                            .toList(),
                    safe(value.finalPrompt())
            );
            case UniversalResponse.BugAnalysis value -> new AssistantEventPayload.LegacyData(
                    "bugAnalysis", Map.of("present", value.analysis() != null)
            );
            case UniversalResponse.Statistics value -> new AssistantEventPayload.Statistics(
                    value.model(), value.totalTokens(), value.durationMs(), value.tokensPerSecond(), value.tokenMetricsApplicable()
            );
        };
    }

    public AssistantTurnOutcome toContractOutcome(TurnOutcome outcome) {
        return AssistantTurnOutcome.valueOf((outcome == null ? TurnOutcome.PARTIAL : outcome).name());
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private static MessageDto toLegacyMessage(AssistantMessage message) {
        return message == null ? null : new MessageDto(message.type(), message.content());
    }

    private static AssistantMessage toAssistantMessage(MessageDto message) {
        return message == null ? null : new AssistantMessage(message.type(), message.content());
    }

    private static OpenApiSourceRequest toLegacyOpenApiSource(AssistantOpenApiSource source) {
        return switch (source) {
            case null -> null;
            case AssistantOpenApiSource.ByUrl value -> new OpenApiSourceRequest.ByUrl(value.value());
            case AssistantOpenApiSource.ByContent value -> new OpenApiSourceRequest.ByContent(value.value());
        };
    }

    private static AssistantOpenApiSource toAssistantOpenApiSource(OpenApiSourceRequest source) {
        return switch (source) {
            case null -> null;
            case OpenApiSourceRequest.ByUrl value -> new AssistantOpenApiSource.ByUrl(value.value());
            case OpenApiSourceRequest.ByContent value -> new AssistantOpenApiSource.ByContent(value.value());
        };
    }

    private static PromptUsageDto toLegacyPromptUsage(AssistantPromptUsage usage) {
        return usage == null ? null : new PromptUsageDto(
                usage.promptId(), usage.promptName(), usage.variables(), usage.renderedContentHash(), usage.insertMode());
    }

    private static AssistantPromptUsage toAssistantPromptUsage(PromptUsageDto usage) {
        return usage == null ? null : new AssistantPromptUsage(
                usage.promptId(), usage.promptName(), usage.variables(), usage.renderedContentHash(), usage.insertMode());
    }

    private static AgentInvocationDto toLegacyAgent(AssistantAgentInvocation agent) {
        return agent == null ? null : new AgentInvocationDto(
                agent.id(), agent.name(), agent.description(), agent.prompt(), agent.modelName(),
                mapNullable(agent.skills(), UniversalAssistantContractMapper::toLegacySkill),
                agent.skillIds(), agent.custom());
    }

    private static AssistantAgentInvocation toAssistantAgent(AgentInvocationDto agent) {
        return agent == null ? null : new AssistantAgentInvocation(
                agent.id(), agent.name(), agent.description(), agent.prompt(), agent.modelName(),
                mapNullable(agent.skills(), UniversalAssistantContractMapper::toAssistantSkill),
                agent.skillIds(), agent.custom());
    }

    private static SkillInvocationDto toLegacySkill(AssistantSkillInvocation skill) {
        return skill == null ? null : new SkillInvocationDto(
                skill.id(), skill.name(), skill.description(), skill.skillMd(), skill.sourceUrl(), skill.version(),
                skill.versionId(), skill.contentHash(), skill.validationStatus(), skill.sourceType(),
                mapNullable(skill.files(), UniversalAssistantContractMapper::toLegacySkillFile));
    }

    private static AssistantSkillInvocation toAssistantSkill(SkillInvocationDto skill) {
        return skill == null ? null : new AssistantSkillInvocation(
                skill.id(), skill.name(), skill.description(), skill.skillMd(), skill.sourceUrl(), skill.version(),
                skill.versionId(), skill.contentHash(), skill.validationStatus(), skill.sourceType(),
                mapNullable(skill.files(), UniversalAssistantContractMapper::toAssistantSkillFile));
    }

    private static SkillInvocationFileDto toLegacySkillFile(AssistantSkillFile file) {
        return file == null ? null : new SkillInvocationFileDto(
                file.path(), file.mimeType(), file.contentText(), file.sizeBytes(), file.sha256());
    }

    private static AssistantSkillFile toAssistantSkillFile(SkillInvocationFileDto file) {
        return file == null ? null : new AssistantSkillFile(
                file.path(), file.mimeType(), file.contentText(), file.sizeBytes(), file.sha256());
    }

    private static AssistantSourceCitation toAssistantSource(SourceCitation source) {
        return source == null ? null : new AssistantSourceCitation(
                source.sourceName(), source.textSnippet(), source.metadata(), source.chunkId(),
                source.similarityScore() == null ? null : source.similarityScore().doubleValue());
    }

    private static AssistantQueryStep toAssistantQueryStep(QueryFormationStep step) {
        return step == null ? null : new AssistantQueryStep(step.stepName(), step.description(), step.result());
    }

    private static SourceCitation toLegacySource(AssistantSourceCitation source) {
        return source == null ? null : new SourceCitation(
                source.sourceName(), source.textSnippet(), source.metadata(), source.chunkId(),
                source.similarityScore() == null ? null : source.similarityScore().floatValue());
    }

    private static QueryFormationStep toLegacyQueryStep(AssistantQueryStep step) {
        return step == null ? null : new QueryFormationStep(step.stepName(), step.description(), step.result());
    }

    private static <S, T> List<T> mapNullable(List<S> values, java.util.function.Function<S, T> mapper) {
        return values == null ? null : values.stream().map(mapper).toList();
    }
}
