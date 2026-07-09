package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeApprovalContextDetailsTest {

    @Test
    void diffPreviewRedactsSecretWithoutRawPayload() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.callPipeline(
                "knowledge-ci-cd-pipeline",
                Map.of("diff", "+ token=SECRET_APPROVAL_DIFF_123"),
                "explicit"
        );

        Map<String, Object> details = AgentRuntimeApprovalDiffPreviewDetails.from(decision).toMap();

        assertThat(details)
                .containsEntry("available", true)
                .containsEntry("rawPayloadIncluded", false)
                .containsEntry("truncated", false);
        assertThat(details.get("preview").toString()).doesNotContain("SECRET_APPROVAL_DIFF_123");
        assertThatThrownBy(() -> details.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void sensitivePathDecisionBypassesAutoApprovalForSecretPath() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.callPipeline(
                "knowledge-ci-cd-pipeline",
                Map.of("path", "C:/work/project/.ssh/id_rsa"),
                "explicit"
        );

        Map<String, Object> details = AgentRuntimeSensitivePathDecisionDetails.from(decision).toMap();

        assertThat(details)
                .containsEntry("pathProvided", true)
                .containsEntry("sensitivePathDetected", true)
                .containsEntry("autoApprovalAllowed", false)
                .containsEntry("autoApprovalBypassed", true)
                .containsEntry("pathRedacted", true);
        assertThatThrownBy(() -> details.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void provenanceUsesRuntimeEnvelopeAndKeepsOnlyArgumentKeys() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.callPipeline(
                "knowledge-ci-cd-pipeline",
                Map.of(
                        "approvalScope", "workspace",
                        "diff", "+ password=SECRET_APPROVAL_DIFF_456",
                        "path", "C:/repo/.env"
                ),
                "explicit"
        );

        Map<String, Object> details = new AgentRuntimeApprovalProvenanceDetails(
                capability(),
                decision,
                state(),
                UUID.randomUUID()
        ).toMap();

        assertThat(details)
                .containsEntry("schema", "agent-runtime-approval-provenance-v1")
                .containsEntry("approvalScope", "workspace")
                .containsEntry("sourceSurface", "chat")
                .containsEntry("requestor", "user-42")
                .containsEntry("rawPayloadIncluded", false);
        assertThat(details).containsKey("argumentKeys");
        assertThat(details).doesNotContainKey("arguments");
        assertThat(details.toString()).doesNotContain("SECRET_APPROVAL_DIFF_456");
        assertThatThrownBy(() -> details.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> map(details.get("diffPreview")).put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> map(details.get("sensitivePathDecision")).put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void sideEffectCheckpointPersistsGuardMetadataWithoutRawArguments() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.callPipeline(
                "knowledge-ci-cd-pipeline",
                Map.of("query", "run gated pipeline"),
                "explicit"
        );

        Map<String, Object> details = new AgentRuntimeSideEffectCheckpointDetails(
                capability(),
                decision,
                state(),
                UUID.randomUUID()
        ).toMap();

        assertThat(details)
                .containsEntry("checkpointType", "pre_side_effect")
                .containsEntry("storage", "pending_approvals.context")
                .containsEntry("persistedBeforeMutation", true)
                .containsEntry("mutationsBlockedUntilApproval", true)
                .containsEntry("payloadRedacted", true);
        assertThat(details).containsKey("argumentKeys");
        assertThat(details).doesNotContainKey("arguments");
        assertThatThrownBy(() -> details.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void contextPayloadKeepsRootAndResumeCheckpointInSync() {
        UUID taskId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.callPipeline(
                "knowledge-ci-cd-pipeline",
                Map.of("query", "run gated pipeline"),
                "explicit"
        );

        Map<String, Object> context = new AgentRuntimeApprovalPendingContextPayload(
                capability(),
                decision,
                state(),
                taskId
        ).toMap();
        Map<String, Object> checkpoint = map(context.get("sideEffectCheckpoint"));
        Map<String, Object> resume = map(context.get("resume"));
        Map<String, Object> resumeCheckpoint = map(resume.get("sideEffectCheckpoint"));

        assertThat(context)
                .containsEntry("source", "agent-runtime")
                .containsEntry("sideEffectBlocked", true)
                .containsEntry("sideEffectCheckpointPersisted", true)
                .containsEntry("taskId", taskId.toString())
                .containsKey("approvalProvenance")
                .containsKey("resume");
        assertThat(context.get("sideEffectCheckpointId"))
                .isEqualTo(checkpoint.get("checkpointId"))
                .isEqualTo(resume.get("sideEffectCheckpointId"))
                .isEqualTo(resumeCheckpoint.get("checkpointId"));
        assertThat(resume)
                .containsEntry("decisionType", "CALL_PIPELINE")
                .containsEntry("target", "knowledge-ci-cd-pipeline")
                .containsEntry("profile", "AGENT")
                .containsEntry("requiresApproval", true);
    }

    @Test
    void contextPayloadExportsImmutableNestedRootAndResumeMaps() {
        Map<String, Object> context = new AgentRuntimeApprovalPendingContextPayload(
                capability(),
                AgentRuntimeDecision.callPipeline(
                        "knowledge-ci-cd-pipeline",
                        Map.of("query", "run gated pipeline"),
                        "explicit"
                ),
                state(),
                UUID.randomUUID()
        ).toMap();

        Map<String, Object> checkpoint = map(context.get("sideEffectCheckpoint"));
        Map<String, Object> provenance = map(context.get("approvalProvenance"));
        Map<String, Object> resume = map(context.get("resume"));
        Map<String, Object> resumeCheckpoint = map(resume.get("sideEffectCheckpoint"));

        assertThatThrownBy(() -> context.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> checkpoint.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> provenance.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> resume.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> resumeCheckpoint.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void provenanceAndCheckpointRedactTargetAndArgumentKeysBeforeExportingDetails() {
        String secret = "TOKEN_SECRET_APPROVAL_PROVENANCE_20260630";
        AgentRuntimeDecision decision = AgentRuntimeDecision.callPipeline(
                "knowledge-ci-cd-pipeline token=" + secret,
                Map.of(secret, "unsafe argument key"),
                "explicit"
        );

        Map<String, Object> provenance = new AgentRuntimeApprovalProvenanceDetails(
                capability(),
                decision,
                state(),
                UUID.randomUUID()
        ).toMap();
        Map<String, Object> checkpoint = new AgentRuntimeSideEffectCheckpointDetails(
                capability(),
                decision,
                state(),
                UUID.randomUUID()
        ).toMap();

        assertThat(provenance.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(checkpoint.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(provenance.get("target").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(provenance.get("argumentKeys").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(checkpoint.get("target").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(checkpoint.get("argumentKeys").toString()).contains(AgentRuntimeRedactor.REDACTED);
    }

    private AgentRuntimeState state() {
        UUID sessionId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "run gated pipeline",
                sessionId,
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                InteractionMode.AGENT
        );
        AgentRuntimeIsolationEnvelope envelope = new AgentRuntimeIsolationEnvelope(
                sessionId,
                "qa-user",
                "user-42",
                List.of("QA"),
                List.of("agent:run"),
                "tenant-1",
                "project-1",
                List.of("tenant-1"),
                List.of("project-1"),
                InteractionMode.AGENT,
                CapabilityProfile.AGENT,
                "chat"
        );
        AgentContext context = AgentContext.builder()
                .traceId("trace-approval")
                .input(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY, envelope)
                .build();
        return new AgentRuntimeState(request, context, null, List.of(), 0);
    }

    private AgentCapability capability() {
        return new AgentCapability(
                "knowledge-ci-cd-pipeline",
                AgentCapabilityType.PIPELINE,
                "Pipeline",
                CapabilityProfile.AGENT,
                false,
                true,
                true,
                CapabilityAvailability.available(),
                Map.of(),
                List.of("pipeline")
        );
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> raw ? (Map<String, Object>) raw : Map.of();
    }
}
