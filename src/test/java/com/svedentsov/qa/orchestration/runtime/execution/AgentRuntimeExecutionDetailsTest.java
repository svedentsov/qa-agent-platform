package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionRepairDetails;

import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationFileDto;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposal;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlannerDecisionRepairDetails;
import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolRepairDetails;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeExecutionDetailsTest {

    @Test
    void exportsPipelineFailureDetails() {
        Map<String, Object> missingTarget = AgentRuntimePipelineFailureDetails.missingTarget().toMap();
        Map<String, Object> unavailableTarget = AgentRuntimePipelineFailureDetails
                .unavailableTarget("release-pipeline")
                .toMap();
        Map<String, Object> executionError = AgentRuntimePipelineFailureDetails
                .executionError(new IllegalStateException("boom"))
                .toMap();
        Map<String, Object> unknownExecutionError = AgentRuntimePipelineFailureDetails
                .executionError(null)
                .toMap();

        assertThat(missingTarget)
                .containsEntry("decisionType", "CALL_PIPELINE")
                .doesNotContainKey("target");
        assertThat(unavailableTarget)
                .containsEntry("target", "release-pipeline")
                .doesNotContainKey("decisionType");
        assertThat(executionError)
                .containsEntry("errorType", "IllegalStateException");
        assertThat(unknownExecutionError)
                .containsEntry("errorType", "Неизвестный тип ошибки");
        assertThatThrownBy(() -> missingTarget.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> unavailableTarget.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> executionError.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsSkillViewFailureDetails() {
        Map<String, Object> missingTarget = AgentRuntimeSkillViewFailureDetails.missingTarget().toMap();
        Map<String, Object> serviceUnavailable = AgentRuntimeSkillViewFailureDetails
                .serviceUnavailable("skill:test", "agent:test")
                .toMap();
        Map<String, Object> executionError = AgentRuntimeSkillViewFailureDetails
                .executionError("skill:test", "test", "agent:test", new IllegalArgumentException("bad"))
                .toMap();
        Map<String, Object> unknownExecutionError = AgentRuntimeSkillViewFailureDetails
                .executionError("skill:test", "test", "agent:test", null)
                .toMap();

        assertThat(missingTarget)
                .containsEntry("decisionType", "SKILL_VIEW")
                .doesNotContainKey("target");
        assertThat(serviceUnavailable)
                .containsEntry("target", "skill:test")
                .containsEntry("ownerAgent", "agent:test")
                .doesNotContainKey("skillId");
        assertThat(executionError)
                .containsEntry("target", "skill:test")
                .containsEntry("skillId", "test")
                .containsEntry("ownerAgent", "agent:test")
                .containsEntry("errorType", "IllegalArgumentException");
        assertThat(unknownExecutionError)
                .containsEntry("errorType", "Неизвестный тип ошибки");
        assertThatThrownBy(() -> missingTarget.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> serviceUnavailable.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> executionError.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void pipelineAndSkillViewFailureDetailsRedactTargetsBeforeExportingMaps() {
        Map<String, Object> pipelineDetails = AgentRuntimePipelineFailureDetails
                .unavailableTarget("pipeline TOKEN_SECRET_FAILURE_DETAILS_20260630")
                .toMap();
        Map<String, Object> skillDetails = AgentRuntimeSkillViewFailureDetails
                .executionError(
                        "skill TOKEN_SECRET_FAILURE_DETAILS_20260630",
                        "skill-id TOKEN_SECRET_FAILURE_DETAILS_20260630",
                        "agent TOKEN_SECRET_FAILURE_DETAILS_20260630",
                        new IllegalArgumentException("bad")
                )
                .toMap();

        assertThat(pipelineDetails.toString())
                .doesNotContain("TOKEN_SECRET_FAILURE_DETAILS_20260630")
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(skillDetails.toString())
                .doesNotContain("TOKEN_SECRET_FAILURE_DETAILS_20260630")
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void exportsUpdateProposalDetails() {
        Map<String, Object> payload = Map.of("summary", "Обновить", "targetRef", "memory:user");
        UUID proposalId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeUpdateProposal proposal = new AgentRuntimeUpdateProposal();
        proposal.setId(proposalId);
        proposal.setProposalType("MEMORY_UPDATE");
        proposal.setStatus("PENDING");
        proposal.setTargetRef("memory:user");
        proposal.setSessionId(sessionId);

        assertThat(AgentRuntimeUpdateProposalDetails.serviceUnavailable("MEMORY_PROPOSE").toMap())
                .containsEntry("decisionType", "MEMORY_PROPOSE")
                .doesNotContainKey("payloadRedacted");
        assertThat(AgentRuntimeUpdateProposalDetails.transientMemoryCandidate(payload).toMap())
                .containsEntry("memoryWriteRefused", true)
                .containsEntry("reason", "transient_todo")
                .containsEntry("payloadRedacted", true)
                .containsEntry("argumentKeys", List.of("summary", "targetRef"));
        assertThat(AgentRuntimeUpdateProposalDetails.request("SKILL_UPDATE_PROPOSE", payload).toMap())
                .containsEntry("decisionType", "SKILL_UPDATE_PROPOSE")
                .containsEntry("payloadRedacted", true)
                .containsEntry("argumentKeys", List.of("summary", "targetRef"));
        assertThat(AgentRuntimeUpdateProposalDetails.created(proposal).toMap())
                .containsEntry("proposalId", proposalId.toString())
                .containsEntry("proposalType", "MEMORY_UPDATE")
                .containsEntry("status", "PENDING")
                .containsEntry("targetRef", "memory:user")
                .containsEntry("sessionId", sessionId.toString())
                .containsEntry("payloadRedacted", true)
                .containsEntry("detailsRedacted", true);
        assertThat(AgentRuntimeUpdateProposalDetails.created(null).toMap())
                .containsEntry("payloadRedacted", true)
                .doesNotContainKey("detailsRedacted");
        assertThat(AgentRuntimeUpdateProposalDetails.creationError(new IllegalStateException("bad")).toMap())
                .containsEntry("errorType", "IllegalStateException")
                .containsEntry("payloadRedacted", true);
        assertThat(AgentRuntimeUpdateProposalDetails.creationError(null).toMap())
                .containsEntry("errorType", "Неизвестный тип ошибки")
                .containsEntry("payloadRedacted", true);
    }

    @Test
    void updateProposalDetailsRedactTargetsAndArgumentKeysBeforeExportingMaps() {
        String secret = "TOKEN_SECRET_UPDATE_PROPOSAL_DETAILS_20260630";
        Map<String, Object> payload = Map.of(
                "summary token=" + secret, "value",
                "targetRef", "memory token=" + secret
        );
        AgentRuntimeUpdateProposal proposal = new AgentRuntimeUpdateProposal();
        proposal.setId(UUID.randomUUID());
        proposal.setProposalType("MEMORY_UPDATE token=" + secret);
        proposal.setStatus("PENDING token=" + secret);
        proposal.setTargetRef("memory:user token=" + secret);
        proposal.setSessionId(UUID.randomUUID());

        Map<String, Object> requestDetails = AgentRuntimeUpdateProposalDetails
                .request("MEMORY_PROPOSE token=" + secret, payload)
                .toMap();
        Map<String, Object> createdDetails = AgentRuntimeUpdateProposalDetails
                .created(proposal)
                .toMap();

        assertThat(requestDetails.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(createdDetails.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void exportsDecisionRepairDetails() {
        Map<String, Object> contentPolicyBlock = AgentRuntimeDecisionRepairDetails.contentPolicyBlock("blocked").toMap();
        Map<String, Object> invalidDecisionObject = AgentRuntimeDecisionRepairDetails
                .invalidDecisionObject("not-object", "{}")
                .toMap();
        Map<String, Object> invalidJson = AgentRuntimeDecisionRepairDetails
                .invalidJson(new IllegalArgumentException("bad"), "raw")
                .toMap();

        assertThat(contentPolicyBlock)
                .containsEntry("repairCode", "CONTENT_POLICY_BLOCK")
                .containsEntry("plannerFailure", true)
                .containsEntry("rawResponsePreview", "blocked")
                .doesNotContainKey("error");
        assertThat(invalidDecisionObject)
                .containsEntry("error", "not-object")
                .containsEntry("rawResponsePreview", "{}")
                .doesNotContainKey("repairCode");
        assertThat(invalidJson)
                .containsEntry("rawResponsePreview", "raw");
        assertThat(invalidJson.get("error").toString())
                .contains("IllegalArgumentException", "diagnostic=runtime-error-")
                .doesNotContain("bad");
        assertThatThrownBy(() -> contentPolicyBlock.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> invalidDecisionObject.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> invalidJson.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsProviderToolRepairDetails() {
        Map<String, Object> providerMetadata = AgentRuntimeProviderToolRepairDetails
                .providerToolMetadata("PROVIDER_TOOL_CALL_ID_REQUIRED", null, "CALL_AGENT", List.of("CALL_AGENT"))
                .toMap();

        assertThat(AgentRuntimeProviderToolRepairDetails.toolCallsArrayRequired("OBJECT").toMap())
                .containsEntry("repairCode", "PROVIDER_TOOL_CALLS_ARRAY_REQUIRED")
                .containsEntry("nodeType", "OBJECT");
        assertThat(AgentRuntimeProviderToolRepairDetails.singleToolCallRequired(2).toMap())
                .containsEntry("repairCode", "PROVIDER_SINGLE_TOOL_CALL_REQUIRED")
                .containsEntry("toolCallCount", 2);
        assertThat(providerMetadata)
                .containsEntry("repairCode", "PROVIDER_TOOL_CALL_ID_REQUIRED")
                .containsEntry("providerToolName", "CALL_AGENT")
                .containsEntry("allowedTypes", List.of("CALL_AGENT"))
                .doesNotContainKey("providerToolCallId");
        assertThat(AgentRuntimeProviderToolRepairDetails.invalidArguments("call-1", "CALL_AGENT", 8).toMap())
                .containsEntry("repairCode", "PROVIDER_TOOL_CALL_ARGUMENTS_INVALID")
                .containsEntry("providerToolCallId", "call-1")
                .containsEntry("providerToolName", "CALL_AGENT")
                .containsEntry("argumentEncoding", "string")
                .containsEntry("argumentLength", 8)
                .containsEntry("argumentsRedacted", true);
        assertThat(AgentRuntimeProviderToolRepairDetails
                .argumentsObjectRequired("call-1", "CALL_AGENT", "ARRAY")
                .toMap())
                .containsEntry("repairCode", "PROVIDER_TOOL_CALL_ARGUMENTS_OBJECT_REQUIRED")
                .containsEntry("argumentNodeType", "ARRAY")
                .containsEntry("argumentsRedacted", true);
        assertThat(AgentRuntimeProviderToolRepairDetails.unknownDecisionType(null, List.of("FINAL_ANSWER")).toMap())
                .containsEntry("decisionType", "")
                .containsEntry("allowedTypes", List.of("FINAL_ANSWER"))
                .doesNotContainKey("repairCode");
        assertThatThrownBy(() -> providerMetadata.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> list(providerMetadata.get("allowedTypes")).add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsPlannerDecisionRepairDetails() {
        Map<String, Object> unknownTarget = AgentRuntimePlannerDecisionRepairDetails
                .unknownTarget("CALL_AGENT", null, List.of("root-cause-analyzer"))
                .toMap();

        assertThat(AgentRuntimePlannerDecisionRepairDetails.emptyType(List.of("FINAL_ANSWER")).toMap())
                .containsEntry("allowedTypes", List.of("FINAL_ANSWER"))
                .doesNotContainKey("decisionType");
        assertThat(AgentRuntimePlannerDecisionRepairDetails
                .finalAnswerMissing(Map.of("response", "", "answer", ""))
                .toMap())
                .containsEntry("decisionType", "FINAL_ANSWER")
                .containsEntry("argumentKeys", List.of("answer", "response"));
        assertThat(AgentRuntimePlannerDecisionRepairDetails.toolCallAsData("{\"tool_calls\":[]}").toMap())
                .containsEntry("decisionType", "FINAL_ANSWER")
                .containsEntry("repairCode", "TOOL_CALL_AS_DATA")
                .containsEntry("answerLength", "{\"tool_calls\":[]}".length())
                .containsEntry("answerRedacted", true);
        assertThat(unknownTarget)
                .containsEntry("decisionType", "CALL_AGENT")
                .containsEntry("target", "")
                .containsEntry("allowedTargets", List.of("root-cause-analyzer"));
        assertThat(AgentRuntimePlannerDecisionRepairDetails
                .unknownDecisionType("bad-type", List.of("FINAL_ANSWER"))
                .toMap())
                .containsEntry("decisionType", "bad-type")
                .containsEntry("allowedTypes", List.of("FINAL_ANSWER"));
        assertThatThrownBy(() -> unknownTarget.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> list(unknownTarget.get("allowedTargets")).add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void repairDetailsRedactSecretsBeforeExportingMaps() {
        Map<String, Object> decisionRepair = AgentRuntimeDecisionRepairDetails.invalidJson(
                new IllegalArgumentException("bad token=TOKEN_SECRET_DECISION_REPAIR_20260630"),
                "raw authorization=Bearer TOKEN_SECRET_DECISION_REPAIR_20260630"
        ).toMap();
        assertThat(decisionRepair.toString())
                .doesNotContain("TOKEN_SECRET_DECISION_REPAIR_20260630")
                .contains(AgentRuntimeRedactor.REDACTED);

        Map<String, Object> plannerRepair = AgentRuntimePlannerDecisionRepairDetails
                .unknownTarget(
                        "CALL_AGENT token=TOKEN_SECRET_PLANNER_REPAIR_20260630",
                        "agent TOKEN_SECRET_PLANNER_REPAIR_20260630",
                        List.of("root-cause-analyzer", "TOKEN_SECRET_PLANNER_REPAIR_20260630")
                )
                .toMap();
        assertThat(plannerRepair.toString())
                .doesNotContain("TOKEN_SECRET_PLANNER_REPAIR_20260630")
                .contains(AgentRuntimeRedactor.REDACTED);

        Map<String, Object> providerRepair = AgentRuntimeProviderToolRepairDetails.providerToolMetadata(
                "PROVIDER_TOOL_CALL_ID_REQUIRED",
                "call TOKEN_SECRET_PROVIDER_REPAIR_20260630",
                "CALL_AGENT token=TOKEN_SECRET_PROVIDER_REPAIR_20260630",
                List.of("FINAL_ANSWER", "TOKEN_SECRET_PROVIDER_REPAIR_20260630")
        ).toMap();
        assertThat(providerRepair.toString())
                .doesNotContain("TOKEN_SECRET_PROVIDER_REPAIR_20260630")
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void exportsSkillViewSuccessDetailsWithRedactedContent() {
        SkillInvocationFileDto file = new SkillInvocationFileDto(
                "refs/example.md",
                "text/markdown",
                "file body",
                9L,
                "sha-file"
        );
        SkillInvocationDto skill = new SkillInvocationDto(
                "skill-test",
                "Тестовый навык",
                "Описание",
                "SKILL.md body",
                "https://example.test/skill",
                "1",
                "version-1",
                "sha-skill",
                "VALID",
                "LOCAL",
                List.of(file)
        );
        AgentInvocationDto owner = new AgentInvocationDto(
                "agent-test",
                "Агент",
                "Описание",
                "Промпт",
                null,
                List.of(skill),
                true
        );
        AgentCapability capability = new AgentCapability(
                "skill:skill-test",
                AgentCapabilityType.SKILL,
                "Навык",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                null,
                Map.of("id", "skill-test"),
                List.of()
        );

        Map<String, Object> details = AgentRuntimeSkillViewDetails.from(capability, owner, skill).toMap();

        assertThat(details)
                .containsEntry("capabilityName", "skill:skill-test")
                .containsEntry("ownerAgent", "agent-test")
                .containsEntry("id", "skill-test")
                .containsEntry("name", "Тестовый навык")
                .containsEntry("version", "1")
                .containsEntry("versionId", "version-1")
                .containsEntry("contentHash", "sha-skill")
                .containsEntry("validationStatus", "VALID")
                .containsEntry("sourceType", "LOCAL")
                .containsEntry("contentRedacted", true)
                .containsEntry("sourceUrlRedacted", true)
                .containsEntry("skillMdChars", "SKILL.md body".length())
                .containsEntry("fileCount", 1);
        assertThat(details.get("skillUsage")).isInstanceOf(Map.class);
        assertThat(map(details.get("skillUsage")))
                .containsEntry("eventType", "SKILL_VIEW")
                .containsEntry("traceRecorded", true)
                .containsEntry("persistentCountersUpdated", false)
                .containsEntry("viewCountDelta", 1)
                .containsEntry("useCountDelta", 0)
                .containsEntry("patchCountDelta", 0)
                .containsEntry("capabilityName", "skill:skill-test")
                .containsEntry("ownerAgent", "agent-test")
                .containsEntry("skillId", "skill-test")
                .containsEntry("skillVersionId", "version-1")
                .containsEntry("contentHash", "sha-skill");
        assertThat(details.get("files")).isInstanceOf(List.class);
        List<?> files = (List<?>) details.get("files");
        assertThat(files).hasSize(1);
        assertThat(files.get(0)).isInstanceOf(Map.class);
        assertThat(map(files.get(0)))
                .containsEntry("path", "refs/example.md")
                .containsEntry("mimeType", "text/markdown")
                .containsEntry("sizeBytes", 9L)
                .containsEntry("sha256", "sha-file")
                .containsEntry("contentTextChars", "file body".length())
                .containsEntry("contentRedacted", true);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> map(details.get("skillUsage")).put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> list(details.get("files")).add(Map.of()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> map(files.get(0)).put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void skillViewSuccessDetailsRedactMetadataBeforeExportingMap() {
        String secret = "TOKEN_SECRET_SKILL_VIEW_DETAILS_20260630";
        SkillInvocationFileDto file = new SkillInvocationFileDto(
                "refs/token=" + secret + ".md",
                "text/markdown token=" + secret,
                "file body token=" + secret,
                9L,
                "sha-file-" + secret
        );
        SkillInvocationDto skill = new SkillInvocationDto(
                "skill-" + secret,
                "skill token=" + secret,
                "description token=" + secret,
                "SKILL.md body token=" + secret,
                "https://example.test/skill?token=" + secret,
                "1 token=" + secret,
                "version-" + secret,
                "sha-skill-" + secret,
                "VALID token=" + secret,
                "LOCAL token=" + secret,
                List.of(file)
        );
        AgentInvocationDto owner = new AgentInvocationDto(
                "agent-" + secret,
                "agent token=" + secret,
                "description token=" + secret,
                "prompt token=" + secret,
                null,
                List.of(skill),
                true
        );
        AgentCapability capability = new AgentCapability(
                "skill token=" + secret,
                AgentCapabilityType.SKILL,
                "capability token=" + secret,
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                null,
                Map.of("id", "skill-" + secret),
                List.of()
        );

        Map<String, Object> details = AgentRuntimeSkillViewDetails.from(capability, owner, skill).toMap();

        assertThat(details)
                .containsEntry("contentRedacted", true)
                .containsEntry("sourceUrlRedacted", true)
                .containsEntry("skillMdChars", ("SKILL.md body token=" + secret).length())
                .containsEntry("fileCount", 1);
        assertThat(details.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private List<Object> list(Object value) {
        return (List<Object>) value;
    }
}
