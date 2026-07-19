package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacket;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeApprovalRuntimeContextTest {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    @Test
    void copiesOnlyApprovalResumeRuntimeKeys() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(AgentRuntimeApprovalRuntimeContext.PARENT_EXECUTION_ID, "parent-1");
        payload.put(AgentRuntimeApprovalRuntimeContext.CHILD_EXECUTION_ID, "child-1");
        payload.put(AgentRuntimeApprovalRuntimeContext.SUBAGENT_TARGET, "root-cause-analyzer");
        payload.put(AgentRuntimeApprovalRuntimeContext.AGENT_TASK_ID, null);
        payload.put("rawPrompt", "secret prompt");
        payload.put("authorization", "Bearer secret");

        AgentRuntimeApprovalRuntimeContext context = AgentRuntimeApprovalRuntimeContext.from(
                new AgentRuntimeState(null, new AgentContext(payload), null, List.of(), 0)
        );

        assertThat(context.toMap())
                .containsEntry(AgentRuntimeApprovalRuntimeContext.PARENT_EXECUTION_ID, "parent-1")
                .containsEntry(AgentRuntimeApprovalRuntimeContext.CHILD_EXECUTION_ID, "child-1")
                .containsEntry(AgentRuntimeApprovalRuntimeContext.SUBAGENT_TARGET, "root-cause-analyzer")
                .doesNotContainKeys(
                        AgentRuntimeApprovalRuntimeContext.AGENT_TASK_ID,
                        "rawPrompt",
                        "authorization"
                );
        assertThatThrownBy(() -> context.values().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> context.toMap().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsWhitelistedRuntimeContextValuesBeforeExportingMap() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(AgentRuntimeApprovalRuntimeContext.PARENT_TRACE_ID, "trace token=TOKEN_APPROVAL_RUNTIME_TRACE");
        payload.put(AgentRuntimeApprovalRuntimeContext.SUBAGENT_TARGET, "agent token=TOKEN_APPROVAL_RUNTIME_TARGET");
        payload.put(AgentRuntimeApprovalRuntimeContext.SUBTASK, "subtask password=PASSWORD_APPROVAL_RUNTIME_SUBTASK");
        payload.put(AgentRuntimeApprovalRuntimeContext.AGENT_TASK_ASSIGNED_AGENT, "worker token=TOKEN_APPROVAL_RUNTIME_AGENT");

        AgentRuntimeApprovalRuntimeContext context = AgentRuntimeApprovalRuntimeContext.from(
                new AgentRuntimeState(null, new AgentContext(payload), null, List.of(), 0)
        );

        assertThat(context.toMap().toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(
                        "TOKEN_APPROVAL_RUNTIME_TRACE",
                        "TOKEN_APPROVAL_RUNTIME_TARGET",
                        "PASSWORD_APPROVAL_RUNTIME_SUBTASK",
                        "TOKEN_APPROVAL_RUNTIME_AGENT"
                );
    }

    @Test
    void snapshotsNestedWhitelistedRuntimeContextValues() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "initial");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(AgentRuntimeApprovalRuntimeContext.REQUEST_SOURCE, nested);

        AgentRuntimeApprovalRuntimeContext context = AgentRuntimeApprovalRuntimeContext.from(
                new AgentRuntimeState(null, new AgentContext(payload), null, List.of(), 0)
        );
        nested.put("status", "mutated");

        Map<String, Object> exported = context.toMap();

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedNested = (Map<String, Object>) exported.get(AgentRuntimeApprovalRuntimeContext.REQUEST_SOURCE);
        assertThat(exportedNested).containsEntry("status", "initial");
        assertThatThrownBy(() -> exportedNested.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void factoryPersistsOnlyWhitelistedRuntimeContextInsideResumePayload() throws Exception {
        UUID sessionId = UUID.randomUUID();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(AgentRuntimeApprovalRuntimeContext.REQUEST_SOURCE, "chat");
        payload.put(AgentRuntimeApprovalRuntimeContext.PARENT_EXECUTION_ID, "parent-2");
        payload.put(AgentRuntimeApprovalRuntimeContext.CHILD_EXECUTION_ID, "child-2");
        payload.put(AgentRuntimeApprovalRuntimeContext.SUBAGENT_TARGET, "read-only-checklist");
        payload.put("rawPrompt", "SECRET_APPROVAL_RUNTIME_CONTEXT_20260630");

        AgentRuntimeState state = new AgentRuntimeState(
                request(sessionId),
                new AgentContext(sessionId, "trace-approval", payload),
                null,
                List.of(),
                0
        );

        AgentContextPacketService packetService = mock(AgentContextPacketService.class);
        when(packetService.enabled()).thenReturn(true);
        when(packetService.approvalCheckpointDigest(any())).thenReturn("a".repeat(64));
        when(packetService.issueForApproval(any(), any(), any(), any(), anyString()))
                .thenReturn(Mono.just(mock(AgentContextPacket.class)));

        String json = new AgentRuntimeApprovalContextFactory(new ObjectMapper(), packetService).contextJson(
                capability(),
                AgentRuntimeDecision.callAgent("read-only-checklist", Map.of("query", "check release"), "approval"),
                state,
                UUID.randomUUID()
        ).block();

        Map<String, Object> context = new ObjectMapper().readValue(json, MAP_TYPE);
        Map<String, Object> resume = map(context.get("resume"));
        Map<String, Object> runtimeContext = map(resume.get("runtimeContext"));

        assertThat(runtimeContext)
                .containsEntry(AgentRuntimeApprovalRuntimeContext.REQUEST_SOURCE, "chat")
                .containsEntry(AgentRuntimeApprovalRuntimeContext.PARENT_EXECUTION_ID, "parent-2")
                .containsEntry(AgentRuntimeApprovalRuntimeContext.CHILD_EXECUTION_ID, "child-2")
                .containsEntry(AgentRuntimeApprovalRuntimeContext.SUBAGENT_TARGET, "read-only-checklist")
                .doesNotContainKey("rawPrompt");
        assertThat(json).doesNotContain("SECRET_APPROVAL_RUNTIME_CONTEXT_20260630");
    }

    private UniversalRequest request(UUID sessionId) {
        return new UniversalRequest(
                "approve runtime action",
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
    }

    private AgentCapability capability() {
        return new AgentCapability(
                "read-only-checklist",
                AgentCapabilityType.SYSTEM_AGENT,
                "Checklist",
                CapabilityProfile.AGENT,
                false,
                true,
                true,
                CapabilityAvailability.available(),
                Map.of(),
                List.of("agent")
        );
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> raw ? (Map<String, Object>) raw : Map.of();
    }
}
