package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeApprovalResumeContextTest {

    @Test
    void readsResumeValueWithRootContextFallback() {
        AgentRuntimeApprovalResumeContext context = AgentRuntimeApprovalResumeContext.from(Map.of(
                "decisionType", "CALL_AGENT",
                "target", "root-target",
                "sideEffectCheckpoint", Map.of("checkpointId", "root-checkpoint"),
                "resume", Map.of(
                        "target", "resume-target",
                        "arguments", Map.of("query", "run approved action"),
                        "tags", java.util.List.of("approved", " side-effect ")
                )
        ));

        assertThat(context.value("decisionType")).isEqualTo("CALL_AGENT");
        assertThat(context.value("target")).isEqualTo("resume-target");
        assertThat(context.resumeMap("arguments")).containsEntry("query", "run approved action");
        assertThat(context.resumeStringList("tags")).containsExactly("approved", " side-effect ");
        assertThat(context.sideEffectCheckpoint()).containsEntry("checkpointId", "root-checkpoint");
    }

    @Test
    void resumeCheckpointOverridesRootCheckpoint() {
        AgentRuntimeApprovalResumeContext context = AgentRuntimeApprovalResumeContext.from(Map.of(
                "sideEffectCheckpoint", Map.of("checkpointId", "root-checkpoint"),
                "resume", Map.of(
                        "sideEffectCheckpoint", Map.of("checkpointId", "resume-checkpoint")
                )
        ));

        assertThat(context.sideEffectCheckpoint()).containsEntry("checkpointId", "resume-checkpoint");
    }

    @Test
    @SuppressWarnings("unchecked")
    void resumeMapsAndCheckpointReturnDeepImmutableSnapshots() {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("query", "run approved action");
        arguments.put("metadata", new LinkedHashMap<>(Map.of("source", "approval-context")));
        Map<String, Object> checkpoint = new LinkedHashMap<>();
        checkpoint.put("checkpointId", "resume-checkpoint");
        checkpoint.put("details", new LinkedHashMap<>(Map.of("storage", "pending_approvals.context")));
        Map<String, Object> resume = new LinkedHashMap<>();
        resume.put("arguments", arguments);
        resume.put("sideEffectCheckpoint", checkpoint);
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("resume", resume);

        AgentRuntimeApprovalResumeContext context = AgentRuntimeApprovalResumeContext.from(root);
        arguments.put("lateMutation", "ignored");
        checkpoint.put("lateMutation", "ignored");

        Map<String, Object> normalizedArguments = context.resumeMap("arguments");
        Map<String, Object> normalizedMetadata = (Map<String, Object>) normalizedArguments.get("metadata");
        Map<String, Object> normalizedCheckpoint = context.sideEffectCheckpoint();
        Map<String, Object> normalizedCheckpointDetails = (Map<String, Object>) normalizedCheckpoint.get("details");
        assertThat(normalizedArguments)
                .containsEntry("query", "run approved action")
                .doesNotContainKey("lateMutation");
        assertThat(normalizedMetadata).containsEntry("source", "approval-context");
        assertThat(normalizedCheckpoint)
                .containsEntry("checkpointId", "resume-checkpoint")
                .doesNotContainKey("lateMutation");
        assertThat(normalizedCheckpointDetails).containsEntry("storage", "pending_approvals.context");
        assertThatThrownBy(() -> normalizedArguments.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> normalizedMetadata.put("source", "mutated"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> normalizedCheckpoint.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> normalizedCheckpointDetails.put("storage", "mutated"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void restoresTypedDecisionAndResumeValues() {
        UUID taskId = UUID.randomUUID();
        AgentRuntimeApprovalResumeContext context = AgentRuntimeApprovalResumeContext.from(Map.of(
                "resume", Map.of(
                        "decisionType", "CALL_PIPELINE",
                        "target", "knowledge-ci-cd-pipeline",
                        "arguments", Map.of("query", "run approved action"),
                        "rationale", "confirmed",
                        "taskId", taskId.toString(),
                        "profile", "CI_CD",
                        "mode", "AGENT",
                        "capabilityType", "PIPELINE",
                        "deferrable", "false",
                        "requiresApproval", true
                )
        ));

        assertThat(context.decision().type()).isEqualTo(AgentRuntimeDecisionType.CALL_PIPELINE);
        assertThat(context.decision().target()).isEqualTo("knowledge-ci-cd-pipeline");
        assertThat(context.resumeMap("arguments")).containsEntry("query", "run approved action");
        assertThat(context.uuidValue("taskId")).isEqualTo(taskId);
        assertThat(context.profile()).isEqualTo(CapabilityProfile.CI_CD);
        assertThat(context.mode()).isEqualTo(InteractionMode.AGENT);
        assertThat(context.capabilityTypeOr(AgentCapabilityType.RUNTIME_ACTION)).isEqualTo(AgentCapabilityType.PIPELINE);
        assertThat(context.resumeBoolean("deferrable", true)).isFalse();
        assertThat(context.resumeBoolean("requiresApproval", false)).isTrue();
    }

    @Test
    void fallsBackForOptionalMalformedResumeValues() {
        AgentRuntimeApprovalResumeContext context = AgentRuntimeApprovalResumeContext.from(Map.of(
                "resume", Map.of(
                        "decisionType", "CALL_AGENT",
                        "taskId", "not-a-uuid",
                        "profile", "bad-profile",
                        "mode", "bad-mode",
                        "capabilityType", "bad-capability",
                        "coreVisible", " "
                )
        ));

        assertThat(context.uuidValue("taskId")).isNull();
        assertThat(context.profile()).isEqualTo(CapabilityProfile.AGENT);
        assertThat(context.mode()).isEqualTo(InteractionMode.AGENT);
        assertThat(context.capabilityTypeOr(AgentCapabilityType.RUNTIME_ACTION)).isEqualTo(AgentCapabilityType.RUNTIME_ACTION);
        assertThat(context.resumeBoolean("coreVisible", true)).isTrue();
    }

    @Test
    void rejectsMissingDecisionType() {
        AgentRuntimeApprovalResumeContext context = AgentRuntimeApprovalResumeContext.from(Map.of(
                "resume", Map.of("target", "agent")
        ));

        assertThatThrownBy(context::decision)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("В контексте возобновления отсутствует тип решения");
    }
}
