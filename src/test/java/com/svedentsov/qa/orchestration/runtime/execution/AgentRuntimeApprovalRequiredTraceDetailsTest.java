package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.model.ApprovalStatus;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeApprovalRequiredTraceDetailsTest {

    @Test
    void exportsApprovalRequiredDetailsToLegacyTraceMap() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AgentCapability capability = new AgentCapability(
                "file-writer",
                AgentCapabilityType.RUNTIME_ACTION,
                "Запись файла",
                CapabilityProfile.AGENT,
                true,
                false,
                true,
                CapabilityAvailability.available(),
                Map.of("riskLevel", "HIGH"),
                List.of("side-effect")
        );
        AgentRuntimeDecision decision = new AgentRuntimeDecision(
                AgentRuntimeDecisionType.CALL_AGENT,
                "file-writer",
                Map.of(
                        "path", "README.md",
                        "approvalScope", "once",
                        "goal", "Обновить документацию безопасным способом"
                ),
                "Нужно обновить файл"
        );
        UniversalRequest request = new UniversalRequest(
                "обнови файл",
                sessionId,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                InteractionMode.AGENT
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(Map.of()),
                new com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog(
                        1,
                        CapabilityProfile.AGENT,
                        Instant.parse("2026-06-29T09:00:00Z"),
                        List.of(capability),
                        List.of()
                ),
                List.of(),
                0
        );
        PendingApproval approval = PendingApproval.builder()
                .id("approval-123")
                .status(ApprovalStatus.PENDING)
                .expiresAt(Instant.parse("2026-06-29T10:00:00Z"))
                .build();

        Map<String, Object> details = AgentRuntimeApprovalRequiredTraceDetails.from(
                capability,
                decision,
                state,
                taskId,
                approval,
                Map.of("approvalPersisted", true, "approvalRawPayloadIncluded", false)
        ).toMap();

        assertThat(details)
                .containsEntry("approvalRequired", true)
                .containsEntry("sideEffectBlocked", true)
                .containsEntry("approvalId", "approval-123")
                .containsEntry("approvalStatus", "PENDING")
                .containsEntry("target", "file-writer")
                .containsEntry("capabilityType", "RUNTIME_ACTION")
                .containsEntry("decisionType", "CALL_AGENT")
                .containsEntry("requiresApproval", true)
                .containsEntry("riskLevel", "HIGH")
                .containsEntry("approvalGoal", "Обновить документацию безопасным способом")
                .containsEntry("expiresAt", "2026-06-29T10:00:00Z")
                .containsEntry("taskId", taskId.toString())
                .containsEntry("sessionId", sessionId.toString())
                .containsEntry("argumentKeys", List.of("approvalScope", "goal", "path"))
                .containsEntry("approvalPersisted", true)
                .containsEntry("approvalRawPayloadIncluded", false);
    }

    @Test
    void extraDetailsCannotOverrideApprovalGuardFieldsAndAreRedacted() {
        String secret = "TOKEN_SECRET_APPROVAL_REQUIRED_EXTRA_20260630";
        Map<String, Object> extraDetails = new LinkedHashMap<>();
        extraDetails.put("approvalRequired", false);
        extraDetails.put("sideEffectBlocked", false);
        extraDetails.put("target", "forged-target token=" + secret);
        extraDetails.put("decisionType", "FINAL_ANSWER");
        extraDetails.put("externalNote", "token=" + secret);
        extraDetails.put("approvalPersisted", null);

        Map<String, Object> details = AgentRuntimeApprovalRequiredTraceDetails.from(
                capability("file-writer"),
                AgentRuntimeDecision.callAgent("file-writer", Map.of("path", "README.md"), "side effect"),
                null,
                null,
                approval(),
                extraDetails
        ).toMap();

        assertThat(details)
                .containsEntry("approvalRequired", true)
                .containsEntry("sideEffectBlocked", true)
                .containsEntry("target", "file-writer")
                .containsEntry("decisionType", "CALL_AGENT")
                .containsEntry("approvalPersisted", null);
        assertThat(details.get("externalNote").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.toString()).doesNotContain(secret);
    }

    @Test
    void redactsCapabilityNameAndArgumentKeysBeforeExportingApprovalRequiredTrace() {
        String secret = "TOKEN_SECRET_APPROVAL_REQUIRED_TRACE_20260630";
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put(secret, "unsafe argument key");
        arguments.put("goal", "Обновить файл token=" + secret);

        Map<String, Object> details = AgentRuntimeApprovalRequiredTraceDetails.from(
                capability("file-writer token=" + secret, Map.of("riskLevel", "HIGH token=" + secret)),
                AgentRuntimeDecision.callAgent("file-writer token=" + secret, arguments, "side effect"),
                null,
                null,
                approval(),
                Map.of()
        ).toMap();

        assertThat(details.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("target").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("argumentKeys").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("riskLevel").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("approvalGoal").toString()).contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void snapshotsNestedExtraDetailsAndExportsImmutableTraceDetails() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "initial");
        Map<String, Object> extraDetails = new LinkedHashMap<>();
        extraDetails.put("nested", nested);

        AgentRuntimeApprovalRequiredTraceDetails traceDetails = AgentRuntimeApprovalRequiredTraceDetails.from(
                capability("file-writer"),
                AgentRuntimeDecision.callAgent("file-writer", Map.of("path", "README.md"), "side effect"),
                null,
                null,
                approval(),
                extraDetails
        );
        nested.put("status", "mutated");

        Map<String, Object> details = traceDetails.toMap();

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedNested = (Map<String, Object>) details.get("nested");
        assertThat(exportedNested).containsEntry("status", "initial");
        assertThatThrownBy(() -> details.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedNested.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private AgentCapability capability(String name) {
        return capability(name, Map.of());
    }

    private AgentCapability capability(String name, Map<String, Object> metadata) {
        return new AgentCapability(
                name,
                AgentCapabilityType.RUNTIME_ACTION,
                "Запись файла",
                CapabilityProfile.AGENT,
                true,
                false,
                true,
                CapabilityAvailability.available(),
                metadata,
                List.of("side-effect")
        );
    }

    private PendingApproval approval() {
        return PendingApproval.builder()
                .id("approval-123")
                .status(ApprovalStatus.PENDING)
                .build();
    }
}
