package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированная модель происхождения запроса на подтверждение побочного эффекта.
 */
record AgentRuntimeApprovalProvenanceDetails(
        AgentCapability capability,
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID taskId
) {

    Map<String, Object> toMap() {
        return toMap(
                new SystemOrchestrationIdSource().next("approval-requested-action"),
                new SystemOrchestrationTimeSource().now());
    }

    Map<String, Object> toMap(UUID requestedActionId, Instant requestedAt) {
        Map<String, Object> provenance = new LinkedHashMap<>();
        provenance.put("schema", "agent-runtime-approval-provenance-v1");
        provenance.put("requestedActionId", requestedActionId.toString());
        provenance.put("requestedAt", requestedAt.toString());
        provenance.put("approvalScope", approvalScope());
        provenance.put("sourceSurface", safeText(sourceSurface()));
        provenance.put("requestor", safeText(requestor()));
        provenance.put("exactResumeRequired", true);
        provenance.put("resumeMutationAllowedOnlyAfterApproval", true);
        provenance.put("rawPayloadIncluded", false);
        provenance.put("diffPreview", AgentRuntimeApprovalDiffPreviewDetails.from(decision).toMap());
        provenance.put("sensitivePathDecision", AgentRuntimeSensitivePathDecisionDetails.from(decision).toMap());
        if (taskId != null) {
            provenance.put("taskId", taskId.toString());
        }
        if (decision != null) {
            provenance.put("decisionType", AgentRuntimeApprovalContextValues.decisionType(decision));
            provenance.put("target", safeText(AgentRuntimeApprovalContextValues.target(decision)));
            provenance.put("argumentKeys", AgentRuntimeRedactor.redactValue(
                    "argumentKeys",
                    AgentRuntimeApprovalContextValues.argumentKeys(decision)
            ));
        }
        if (capability != null) {
            provenance.put("capabilityName", safeText(capability.name()));
            provenance.put("capabilityType", capability.type().name());
            provenance.put("requiresApproval", capability.requiresApproval());
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(provenance);
    }

    private String safeText(String value) {
        return AgentRuntimeRedactor.redactText(value);
    }

    private String approvalScope() {
        String raw = AgentRuntimeApprovalContextValues.firstNonBlank(
                AgentRuntimeApprovalContextValues.argument(decision, "approvalScope"),
                AgentRuntimeApprovalContextValues.argument(decision, "scope")
        );
        if (raw == null) {
            return "once";
        }
        String normalized = raw.trim().toLowerCase();
        return switch (normalized) {
            case "once", "session", "permanent", "workspace" -> normalized;
            default -> "once";
        };
    }

    private String sourceSurface() {
        String source = AgentRuntimeApprovalContextValues.firstNonBlank(
                AgentRuntimeApprovalContextValues.stringValue(
                        AgentRuntimeApprovalContextValues.runtimeContextValue(state, "requestSource"))
        );
        if (source != null) {
            return source;
        }
        AgentRuntimeIsolationEnvelope envelope = AgentRuntimeApprovalContextValues.isolationEnvelope(state);
        return AgentRuntimeApprovalContextValues.firstNonBlank(
                envelope == null ? null : envelope.requestSource(),
                state == null || state.request() == null || state.request().mode() == null
                        ? null
                        : state.request().mode().name(),
                "agent-runtime"
        );
    }

    private String requestor() {
        AgentRuntimeIsolationEnvelope envelope = AgentRuntimeApprovalContextValues.isolationEnvelope(state);
        return AgentRuntimeApprovalContextValues.firstNonBlank(
                envelope == null ? null : envelope.userId(),
                envelope == null ? null : envelope.username(),
                AgentRuntimeApprovalContextValues.stringValue(
                        AgentRuntimeApprovalContextValues.runtimeContextValue(state, "requestor")),
                "agent-runtime-user"
        );
    }
}
