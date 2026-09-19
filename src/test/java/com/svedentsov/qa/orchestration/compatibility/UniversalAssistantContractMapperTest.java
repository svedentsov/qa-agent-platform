package com.svedentsov.qa.orchestration.compatibility;

import com.svedentsov.qa.assistant.contract.AssistantEventPayload;
import com.svedentsov.qa.assistant.contract.AssistantAgentInvocation;
import com.svedentsov.qa.assistant.contract.AssistantErrorCode;
import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.assistant.contract.AssistantMessage;
import com.svedentsov.qa.assistant.contract.AssistantPromptUsage;
import com.svedentsov.qa.assistant.contract.AssistantQueryStep;
import com.svedentsov.qa.assistant.contract.AssistantRagOptions;
import com.svedentsov.qa.assistant.contract.AssistantRuntimeStatus;
import com.svedentsov.qa.assistant.contract.AssistantSkillFile;
import com.svedentsov.qa.assistant.contract.AssistantSkillInvocation;
import com.svedentsov.qa.assistant.contract.AssistantSourceCitation;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.assistant.contract.AssistantTurnOutcome;
import com.svedentsov.qa.agent.buganalysis.model.BugAnalysisReport;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.PromptUsageDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationFileDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.rag.domain.model.QueryFormationStep;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class UniversalAssistantContractMapperTest {

    private final UniversalAssistantContractMapper mapper = new UniversalAssistantContractMapper();

    @Test
    void mapsLegacyRequestWithoutLeakingFeatureDtos() {
        UUID commandId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "create regression plan", sessionId, null, "context", null, null, null,
                List.of(UUID.randomUUID()), List.of(UUID.randomUUID()), null, null, "gpt", InteractionMode.AGENT
        );

        var command = mapper.toCommand(commandId, request);

        assertThat(command.commandId()).isEqualTo(commandId);
        assertThat(command.sessionId()).isEqualTo(sessionId);
        assertThat(command.interactionMode()).isEqualTo("AGENT");
        assertThat(command.attributes()).containsEntry("legacyAdapter", "UniversalRequest");
    }

    @Test
    void mapsTerminalStatusByTypedOutcomeRatherThanMessageText() {
        AssistantEventPayload payload = mapper.toPayload(
                new UniversalResponse.Done("non-empty timeout answer", AgentRuntimeStatus.TIMEOUT)
        );

        assertThat(payload).isEqualTo(new AssistantEventPayload.Completed(
                "non-empty timeout answer", AssistantTurnOutcome.TIMED_OUT
        ));
    }

    @Test
    void mapsOrdinaryDoneToSuccessInsteadOfUnknownRuntimePartial() {
        AssistantEventPayload payload = mapper.toPayload(new UniversalResponse.Done("saved"));

        assertThat(payload).isEqualTo(new AssistantEventPayload.Completed(
                "saved", AssistantTurnOutcome.SUCCEEDED
        ));
    }

    @Test
    void mapsLegacyErrorToSafeStableContractShape() {
        assertThat(mapper.toPayload(new UniversalResponse.Error(
                "operation failed",
                com.svedentsov.qa.assistant.contract.AssistantErrorCode.INTERNAL_FAILURE,
                false,
                "diag-test"
        )))
                .isInstanceOfSatisfying(AssistantEventPayload.Failed.class, failed -> {
                    assertThat(failed.outcome()).isEqualTo(AssistantTurnOutcome.FAILED);
                    assertThat(failed.error().safeMessage()).isEqualTo("operation failed");
                    assertThat(failed.error().retryable()).isFalse();
                });
    }

    @Test
    void mapsCompleteNeutralRequestWithoutLosingLegacyFields() {
        UUID sessionId = UUID.randomUUID();
        UUID promptId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        AssistantSkillInvocation skill = new AssistantSkillInvocation(
                "skill-1", "API testing", "Use for API checks", "# Skill", "https://example.test/skill",
                "2", "version-2", "hash", "VALID", "REMOTE",
                List.of(new AssistantSkillFile("reference.md", "text/markdown", "details", 7L, "sha"))
        );
        AssistantTurnRequest request = new AssistantTurnRequest(
                "create regression plan",
                sessionId,
                UUID.randomUUID(),
                "context",
                null,
                new AssistantRagOptions(UUID.randomUUID(), 5, 0.75d),
                null,
                List.of(fileId),
                List.of(UUID.randomUUID()),
                List.of(new AssistantPromptUsage(promptId, "Regression", Map.of("area", "API"), "rendered", "insert")),
                List.of(new AssistantAgentInvocation(
                        "agent-1", "QA", "Test assistant", "Follow the plan", "gpt",
                        List.of(skill), List.of("skill-1"), true)),
                "gpt",
                AssistantInteractionMode.AGENT,
                UUID.randomUUID()
        );

        UniversalRequest legacy = UniversalAssistantContractMapper.toUniversalRequest(request);

        assertThat(legacy.query()).isEqualTo(request.query());
        assertThat(legacy.sessionId()).isEqualTo(sessionId);
        assertThat(legacy.ragOptions().topK()).isEqualTo(5);
        assertThat(legacy.fileIds()).containsExactly(fileId);
        assertThat(legacy.promptUsages()).singleElement().satisfies(usage ->
                assertThat(usage.promptId()).isEqualTo(promptId));
        assertThat(legacy.agentMentions()).singleElement().satisfies(agent -> {
            assertThat(agent.name()).isEqualTo("QA");
            assertThat(agent.skills()).singleElement().satisfies(mappedSkill ->
                    assertThat(mappedSkill.filesOrEmpty()).singleElement().satisfies(file ->
                            assertThat(file.path()).isEqualTo("reference.md")));
        });
        assertThat(legacy.mode()).isEqualTo(InteractionMode.AGENT);
        assertThat(legacy.clientTurnId()).isEqualTo(request.clientTurnId());
    }

    @Test
    void mapsStreamingEventsBothWaysWithoutChangingTheirMeaning() {
        UniversalResponse.WorkflowTrace legacy = new UniversalResponse.WorkflowTrace(
                "tool", null, "Tool completed", Map.of("result", "ok"));

        AssistantStreamEvent neutral = UniversalAssistantContractMapper.toStreamEvent(legacy);
        UniversalResponse restored = UniversalAssistantContractMapper.toUniversalResponse(neutral);

        assertThat(neutral).isEqualTo(new AssistantStreamEvent.WorkflowTrace(
                "tool", "Tool completed", "Tool completed", Map.of("result", "ok")));
        assertThat(restored).isEqualTo(new UniversalResponse.WorkflowTrace(
                "tool", "Tool completed", "Tool completed", Map.of("result", "ok")));
    }

    @Test
    void mapsEveryStreamAndDurablePayloadVariantIncludingNullBoundaries() {
        UUID id = UUID.randomUUID();
        SourceCitation source = new SourceCitation("kb", "text", Map.of("k", "v"), "chunk", 0.8f);
        QueryFormationStep queryStep = new QueryFormationStep("rewrite", "normalized", List.of("q"));
        BugAnalysisReport report = mock(BugAnalysisReport.class);

        assertThatThrownBy(() -> UniversalAssistantContractMapper.toUniversalRequest(null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapper.toCommand(id, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(UniversalAssistantContractMapper.toAssistantInteractionMode(null)).isNull();
        assertThat(UniversalAssistantContractMapper.toAssistantPromptUsages(null)).isNull();
        assertThat(UniversalAssistantContractMapper.toAssistantAgentInvocations(null)).isNull();
        assertThat(UniversalAssistantContractMapper.toLegacySkillInvocations(null)).isNull();
        assertThat(UniversalAssistantContractMapper.toAssistantSkillInvocations(null)).isNull();

        List<UniversalResponse> responses = List.of(
            new UniversalResponse.TaskStarted(id),
            new UniversalResponse.StatusUpdate("status"),
            new UniversalResponse.ThinkingThought("step", UniversalResponse.ThoughtStatus.COMPLETED),
            new UniversalResponse.Content("content"),
            new UniversalResponse.Sources(List.of(source), List.of(queryStep), "prompt"),
            new UniversalResponse.WorkflowTrace("event", "title", "message", Map.of("k", "v")),
            new UniversalResponse.Code("code", "java", "prompt"),
            new UniversalResponse.BugAnalysis(report),
            new UniversalResponse.Done("done", AgentRuntimeStatus.COMPLETED),
            new UniversalResponse.Error("failed", AssistantErrorCode.INTERNAL_FAILURE, false, "diag"),
            new UniversalResponse.Statistics("model", 7, 11L, 3.5, true)
        );
        for (UniversalResponse response : responses) {
            AssistantStreamEvent neutral = UniversalAssistantContractMapper.toStreamEvent(response);
            assertThat(neutral).isNotNull();
            assertThat(UniversalAssistantContractMapper.toUniversalResponse(neutral)).isNotNull();
            assertThat(mapper.toPayload(response)).isNotNull();
        }

        assertThat(UniversalAssistantContractMapper.toStreamEvent(null))
            .isInstanceOf(AssistantStreamEvent.Error.class);
        assertThat(UniversalAssistantContractMapper.toUniversalResponse(null))
            .isInstanceOf(UniversalResponse.Error.class);
        assertThat(mapper.toPayload(null)).isInstanceOf(AssistantEventPayload.Failed.class);
        assertThat(mapper.toPayload(new UniversalResponse.Code(null, null, null)))
            .isEqualTo(new AssistantEventPayload.Code("", "", ""));
        assertThat(mapper.toPayload(new UniversalResponse.Sources(null, null, null)))
            .isEqualTo(new AssistantEventPayload.Sources(List.of(), List.of(), ""));
        assertThat(mapper.toPayload(new UniversalResponse.BugAnalysis(null)))
            .isEqualTo(new AssistantEventPayload.LegacyData("bugAnalysis", Map.of("present", false)));
        assertThat(UniversalAssistantContractMapper.toUniversalResponse(
            new AssistantStreamEvent.BugAnalysis("not-a-report")))
            .isEqualTo(new UniversalResponse.BugAnalysis(null));
        assertThat(UniversalAssistantContractMapper.toUniversalResponse(
            new AssistantStreamEvent.Done("done", null)))
            .isEqualTo(new UniversalResponse.Done("done", null));
        assertThat(UniversalAssistantContractMapper.toUniversalResponse(
            new AssistantStreamEvent.Done("done", AssistantRuntimeStatus.COMPLETED)))
            .isEqualTo(new UniversalResponse.Done("done", AgentRuntimeStatus.COMPLETED));

        assertThat(mapper.toContractOutcome(null)).isEqualTo(AssistantTurnOutcome.PARTIAL);
        assertThat(mapper.toContractOutcome(TurnOutcome.SUCCEEDED)).isEqualTo(AssistantTurnOutcome.SUCCEEDED);

        UniversalRequest neutralRequest = new UniversalRequest(
            "q", id, null, null, null, null, null, null, null,
            null, null, null, null);
        assertThat(mapper.toCommand(UUID.randomUUID(), neutralRequest).interactionMode()).isNull();

        AssistantTurnRequest minimal = new AssistantTurnRequest(
            "q", id, null, null, null, null, null, null, null,
            null, null, null, null, UUID.randomUUID());
        assertThat(UniversalAssistantContractMapper.toUniversalRequest(minimal).ragOptions()).isNull();
        assertThat(UniversalAssistantContractMapper.toUniversalRequest(minimal).mode()).isNull();

        AssistantSourceCitation neutralSource = new AssistantSourceCitation(
            "kb", "text", Map.of(), "chunk", null);
        AssistantQueryStep neutralStep = new AssistantQueryStep("step", "description", "result");
        UniversalResponse restoredSources = UniversalAssistantContractMapper.toUniversalResponse(
            new AssistantStreamEvent.Sources(List.of(neutralSource), List.of(neutralStep), "prompt"));
        assertThat(restoredSources).isInstanceOf(UniversalResponse.Sources.class);
    }

    @Test
    void scalarAndNestedDtoHelpersPreserveValuesAndAcceptNullableLegacyElements() {
        UUID promptId = UUID.randomUUID();
        AssistantPromptUsage assistantPrompt = new AssistantPromptUsage(
            promptId, "prompt", Map.of("k", "v"), "hash", "insert");
        PromptUsageDto legacyPrompt = new PromptUsageDto(
            promptId, "prompt", Map.of("k", "v"), "hash", "insert");
        AssistantSkillFile assistantFile = new AssistantSkillFile(
            "ref.md", "text/markdown", "body", 4L, "sha");
        SkillInvocationFileDto legacyFile = new SkillInvocationFileDto(
            "ref.md", "text/markdown", "body", 4L, "sha");
        AssistantSkillInvocation assistantSkill = new AssistantSkillInvocation(
            "skill", "Skill", "description", "# Skill", null, "1", null,
            null, null, null, List.of(assistantFile));
        SkillInvocationDto legacySkill = new SkillInvocationDto(
            "skill", "Skill", "description", "# Skill", null, "1", null,
            null, null, null, List.of(legacyFile));
        AssistantAgentInvocation assistantAgent = new AssistantAgentInvocation(
            "agent", "Agent", "description", "prompt", "model",
            List.of(assistantSkill), List.of("skill"), true);
        AgentInvocationDto legacyAgent = new AgentInvocationDto(
            "agent", "Agent", "description", "prompt", "model",
            List.of(legacySkill), List.of("skill"), true);

        assertThat(UniversalAssistantContractMapper.toAssistantInteractionMode(InteractionMode.CHAT))
            .isEqualTo(AssistantInteractionMode.CHAT);
        assertThat(UniversalAssistantContractMapper.toAssistantPromptUsages(List.of(legacyPrompt)))
            .containsExactly(assistantPrompt);
        assertThat(UniversalAssistantContractMapper.toAssistantAgentInvocations(List.of(legacyAgent)))
            .containsExactly(assistantAgent);
        assertThat(UniversalAssistantContractMapper.toLegacySkillInvocations(List.of(assistantSkill)))
            .containsExactly(legacySkill);
        assertThat(UniversalAssistantContractMapper.toAssistantSkillInvocations(List.of(legacySkill)))
            .containsExactly(assistantSkill);
        assertThat(UniversalAssistantContractMapper.toStreamEvent(new UniversalResponse.Done("done", null)))
            .isEqualTo(new AssistantStreamEvent.Done("done", null));

        assertThat(invokeStatic("toLegacyMessage", AssistantMessage.class, null)).isNull();
        assertThat(invokeStatic("toLegacyMessage", AssistantMessage.class,
            new AssistantMessage("user", "hello"))).isNotNull();
        assertThat(invokeStatic("toLegacyPromptUsage", AssistantPromptUsage.class, null)).isNull();
        assertThat(invokeStatic("toLegacyPromptUsage", AssistantPromptUsage.class, assistantPrompt)).isNotNull();
        assertThat(invokeStatic("toAssistantPromptUsage", PromptUsageDto.class, null)).isNull();
        assertThat(invokeStatic("toAssistantPromptUsage", PromptUsageDto.class, legacyPrompt)).isNotNull();
        assertThat(invokeStatic("toLegacyAgent", AssistantAgentInvocation.class, null)).isNull();
        assertThat(invokeStatic("toLegacyAgent", AssistantAgentInvocation.class, assistantAgent)).isNotNull();
        assertThat(invokeStatic("toAssistantAgent", AgentInvocationDto.class, null)).isNull();
        assertThat(invokeStatic("toAssistantAgent", AgentInvocationDto.class, legacyAgent)).isNotNull();
        assertThat(invokeStatic("toLegacySkill", AssistantSkillInvocation.class, null)).isNull();
        assertThat(invokeStatic("toLegacySkill", AssistantSkillInvocation.class, assistantSkill)).isNotNull();
        assertThat(invokeStatic("toAssistantSkill", SkillInvocationDto.class, null)).isNull();
        assertThat(invokeStatic("toAssistantSkill", SkillInvocationDto.class, legacySkill)).isNotNull();
        assertThat(invokeStatic("toLegacySkillFile", AssistantSkillFile.class, null)).isNull();
        assertThat(invokeStatic("toLegacySkillFile", AssistantSkillFile.class, assistantFile)).isNotNull();
        assertThat(invokeStatic("toAssistantSkillFile", SkillInvocationFileDto.class, null)).isNull();
        assertThat(invokeStatic("toAssistantSkillFile", SkillInvocationFileDto.class, legacyFile)).isNotNull();
        assertThat(invokeStatic("toAssistantSource", SourceCitation.class, null)).isNull();
        assertThat(invokeStatic("toAssistantSource", SourceCitation.class,
            new SourceCitation("kb", "text", Map.of(), "chunk", null))).isNotNull();
        assertThat(invokeStatic("toAssistantQueryStep", QueryFormationStep.class, null)).isNull();
        assertThat(invokeStatic("toAssistantQueryStep", QueryFormationStep.class,
            new QueryFormationStep("step", "description", "result"))).isNotNull();
        assertThat(invokeStatic("toLegacySource", AssistantSourceCitation.class, null)).isNull();
        assertThat(invokeStatic("toLegacySource", AssistantSourceCitation.class,
            new AssistantSourceCitation("kb", "text", Map.of(), "chunk", 0.5))).isNotNull();
        assertThat(invokeStatic("toLegacyQueryStep", AssistantQueryStep.class, null)).isNull();
        assertThat(invokeStatic("toLegacyQueryStep", AssistantQueryStep.class,
            new AssistantQueryStep("step", "description", "result"))).isNotNull();
    }

    private Object invokeStatic(String name, Class<?> parameterType, Object argument) {
        try {
            Method method = UniversalAssistantContractMapper.class.getDeclaredMethod(name, parameterType);
            method.setAccessible(true);
            return method.invoke(null, argument);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
