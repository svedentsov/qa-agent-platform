package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.execution.AgentRuntimeApprovalRequiredTraceDetails;

import com.svedentsov.qa.orchestration.runtime.execution.AgentRuntimeAgentResultDetails;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePromptObservationView;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeNullableMapContractsTest {

    @Test
    void decisionArgumentsPreserveNullableJsonValues() {
        Map<String, Object> arguments = mapWithNull("optionalField");

        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent("root-cause-analyzer", arguments, "nullable json");

        assertThat(decision.arguments()).containsEntry("optionalField", null);
        assertThatThrownBy(() -> decision.arguments().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void nullableMapHelperSnapshotsNestedValuesAndPreservesNulls() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "before");
        nested.put("nullable", null);
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("details", nested);

        Map<String, Object> snapshot = AgentRuntimeImmutableMaps.copyNullableValues(source);

        nested.put("status", "after");
        Map<String, Object> exportedDetails = (Map<String, Object>) snapshot.get("details");

        assertThat(exportedDetails)
                .containsEntry("status", "before")
                .containsEntry("nullable", null);
        assertThatThrownBy(() -> snapshot.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedDetails.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void artifactMetadataPreservesNullableJsonValues() {
        AgentRuntimeArtifact artifact = new AgentRuntimeArtifact(
                "artifact-1",
                "runtime-observation",
                "hash-1",
                42,
                "preview",
                Instant.parse("2026-06-29T10:00:00Z"),
                mapWithNull("sourceLine")
        );

        assertThat(artifact.metadata()).containsEntry("sourceLine", null);
    }

    @Test
    @SuppressWarnings("unchecked")
    void artifactMetadataSnapshotsNestedValuesAndExportsDeepImmutableMap() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "исходный");
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("details", nested);

        AgentRuntimeArtifact artifact = new AgentRuntimeArtifact(
                "artifact-1",
                "runtime-observation",
                "hash-1",
                42,
                "preview",
                Instant.parse("2026-06-29T10:00:00Z"),
                metadata
        );

        nested.put("status", "измененный");
        Map<String, Object> details = (Map<String, Object>) artifact.metadata().get("details");
        assertThat(details).containsEntry("status", "исходный");
        assertThatThrownBy(() -> artifact.metadata().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void approvalExtraDetailsPreserveNullableJsonValues() {
        AgentCapability capability = new AgentCapability(
                "file-writer",
                AgentCapabilityType.RUNTIME_ACTION,
                "Запись файла",
                CapabilityProfile.AGENT,
                true,
                false,
                true,
                CapabilityAvailability.available(),
                Map.of(),
                List.of()
        );
        PendingApproval approval = PendingApproval.builder().id("approval-1").build();

        Map<String, Object> details = AgentRuntimeApprovalRequiredTraceDetails.from(
                capability,
                AgentRuntimeDecision.callAgent("file-writer", Map.of("path", "README.md"), "side effect"),
                null,
                null,
                approval,
                mapWithNull("approvalPersisted")
        ).toMap();

        assertThat(details).containsEntry("approvalPersisted", null);
    }

    @Test
    void contextReferenceMetadataPreservesNullableJsonValues() {
        Map<String, Object> metadata = mapWithNull("sourceLine");

        AgentContextReference reference = new AgentContextReference(
                "ref-1",
                AgentContextReferenceType.KNOWLEDGE_PAGE,
                "session:1",
                "source-1",
                "knowledge:source-1",
                "hash-1",
                "v1",
                "rag",
                "ALLOWED",
                metadata
        );
        Map<String, Object> traceDetails = reference.toTraceDetails();

        assertThat(reference.metadata()).containsEntry("sourceLine", null);
        assertThat(new AgentContextReferenceMetadata(metadata).toMap()).containsEntry("sourceLine", null);
        Map<?, ?> traceMetadata = (Map<?, ?>) traceDetails.get("metadata");
        assertThat(traceMetadata.get("sourceLine")).isNull();
    }

    @Test
    void promptBoundaryAndObservationViewPreserveNullableJsonValues() {
        AgentRuntimePromptBoundaryPolicy policy = new AgentRuntimePromptBoundaryPolicy(
                "turn:1",
                "turn",
                false,
                true,
                mapWithNull("parentMessageId"),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                "Правило"
        );
        AgentRuntimePromptObservationView view = new AgentRuntimePromptObservationView(
                "CALL_RAG",
                "SUCCESS",
                "Найдено",
                mapWithNull("providerToolCallId")
        );

        assertThat(policy.requestShape()).containsEntry("parentMessageId", null);
        assertThat(view.message()).containsEntry("providerToolCallId", null);
    }

    @Test
    @SuppressWarnings("unchecked")
    void promptBoundarySnapshotsNestedRequestShapeAndExportsImmutableTraceSummary() {
        Map<String, Object> filters = new LinkedHashMap<>();
        filters.put("mode", "agent");
        Map<String, Object> requestShape = new LinkedHashMap<>();
        requestShape.put("filters", filters);

        AgentRuntimePromptBoundaryPolicy policy = new AgentRuntimePromptBoundaryPolicy(
                "turn:1",
                "turn",
                false,
                true,
                requestShape,
                List.of(),
                List.of("memory"),
                List.of("message"),
                List.of("skill_update"),
                "Правило"
        );
        filters.put("mode", "chat");

        Map<String, Object> exportedFilters = (Map<String, Object>) policy.requestShape().get("filters");
        Map<String, Object> traceSummary = policy.traceSummary();

        assertThat(exportedFilters).containsEntry("mode", "agent");
        assertThatThrownBy(() -> policy.requestShape().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedFilters.put("mode", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> traceSummary.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ((List<String>) traceSummary.get("immutableRuntimeSurfaces")).add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void skillWriteDecisionDetailsPreserveNullableJsonValues() {
        AgentSkillLifecyclePolicy.SkillWriteDecision decision = new AgentSkillLifecyclePolicy.SkillWriteDecision(
                true,
                "proposal_required",
                mapWithNull("auditSource")
        );

        assertThat(decision.details()).containsEntry("auditSource", null);
        assertThatThrownBy(() -> decision.details().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void backgroundDelegationPayloadPreservesNullableBaseValues() {
        Map<String, Object> payload = new AgentBackgroundDelegationContextPayload(
                mapWithNull("parentScope"),
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                AgentAsyncDelegationRegistry.Status.RUNNING
        ).toMap();

        assertThat(payload).containsEntry("parentScope", null);
        assertThat(payload).containsEntry("background", true);
    }

    @Test
    void childRuntimeObservationDetailsPreserveNullableResultDetails() {
        Map<String, Object> details = new AgentChildRuntimeObservationDetails(
                "read-only-checklist",
                "parent",
                "child",
                false,
                "SUCCESS",
                "Готово",
                mapWithNull("sourceLine"),
                false,
                0,
                0,
                0,
                null,
                null,
                Map.of()
        ).toMap();

        Map<?, ?> resultDetails = (Map<?, ?>) details.get("resultDetails");

        assertThat(resultDetails.get("sourceLine")).isNull();
    }

    @Test
    void directAgentResultDetailsPreserveNullableResultDetails() {
        Map<String, Object> details = new AgentRuntimeAgentResultDetails(
                "read-only-checklist",
                "SUCCESS",
                "Готово",
                mapWithNull("sourceLine")
        ).toMap();

        Map<?, ?> resultDetails = (Map<?, ?>) details.get("resultDetails");

        assertThat(resultDetails.get("sourceLine")).isNull();
    }

    @Test
    void typedRequestContextPreservesNullableValues() {
        Map<String, Object> payload = new LinkedHashMap<>();
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "read-only-checklist",
                Map.of("context", mapWithNull("sourceLine")),
                "nullable typed context"
        );

        Map<String, Object> context = AgentRuntimeRequestPayloadDefaults.contextPayload(
                payload,
                decision,
                Map.of()
        );

        assertThat(context).containsEntry("sourceLine", null);
        assertThatThrownBy(() -> context.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void typedRequestContextSnapshotsNestedValuesAndExportsImmutablePayload() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("line", "before");
        Map<String, Object> requestContext = new LinkedHashMap<>();
        requestContext.put("metadata", metadata);
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("context", requestContext, "subtask", "Проверь подзадачу"),
                "nullable typed context"
        );

        Map<String, Object> context = AgentRuntimeRequestPayloadDefaults.contextPayload(
                new LinkedHashMap<>(),
                decision,
                Map.of()
        );
        metadata.put("line", "after");

        Map<String, Object> exportedMetadata = (Map<String, Object>) context.get("metadata");

        assertThat(exportedMetadata).containsEntry("line", "before");
        assertThatThrownBy(() -> context.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedMetadata.put("line", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private Map<String, Object> mapWithNull(String key) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put(key, null);
        return values;
    }
}
