package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacket;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketException;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketFailureCode;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeApprovalContextFactorySecurityTest {

    @Test
    void rejectsContextCreationWhenTheSignedPacketBoundaryIsDisabledOrReturnsNoPacket() {
        UUID taskId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        AgentContextPacketService disabledPacketService = mock(AgentContextPacketService.class);
        when(disabledPacketService.enabled()).thenReturn(false);

        StepVerifier.create(factory(disabledPacketService).contextJson(
                        capability(), decision(), state(), taskId, approvalId, Instant.parse("2026-07-12T10:00:00Z")))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOfSatisfying(AgentContextPacketException.class,
                                packetError -> assertThat(packetError.failureCode())
                                        .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_KEY_NOT_CONFIGURED)))
                .verify();

        AgentContextPacketService emptyPacketService = mock(AgentContextPacketService.class);
        when(emptyPacketService.enabled()).thenReturn(true);
        when(emptyPacketService.approvalCheckpointDigest(any())).thenReturn("a".repeat(64));
        when(emptyPacketService.issueForApproval(any(), any(), any(), any(), anyString()))
                .thenReturn(Mono.empty());

        StepVerifier.create(factory(emptyPacketService).contextJson(
                        capability(), decision(), state(), taskId, approvalId, Instant.parse("2026-07-12T10:00:00Z")))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("returned no packet"))
                .verify();
    }

    @Test
    void failsClosedWhenSignedContextSerializationFails() throws Exception {
        ObjectMapper failingMapper = mock(ObjectMapper.class);
        when(failingMapper.writeValueAsString(any())).thenThrow(new JsonProcessingException("broken") { });
        AgentContextPacketService packetService = mock(AgentContextPacketService.class);
        when(packetService.enabled()).thenReturn(true);
        when(packetService.approvalCheckpointDigest(any())).thenReturn("a".repeat(64));
        when(packetService.issueForApproval(any(), any(), any(), any(), anyString()))
                .thenReturn(Mono.just(mock(AgentContextPacket.class)));

        StepVerifier.create(new AgentRuntimeApprovalContextFactory(failingMapper, packetService).contextJson(
                        capability(), decision(), state(), UUID.randomUUID(), UUID.randomUUID(),
                        Instant.parse("2026-07-12T10:00:00Z")))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOfSatisfying(AgentContextPacketException.class,
                                packetError -> assertThat(packetError.failureCode())
                                        .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD)))
                .verify();
    }

    private AgentRuntimeApprovalContextFactory factory(AgentContextPacketService packetService) {
        return new AgentRuntimeApprovalContextFactory(new ObjectMapper(), packetService);
    }

    private AgentCapability capability() {
        return new AgentCapability(
                "safe-agent",
                AgentCapabilityType.SYSTEM_AGENT,
                "Safe capability",
                CapabilityProfile.AGENT,
                true,
                true,
                true,
                CapabilityAvailability.available(),
                Map.of(),
                List.of("safe")
        );
    }

    private AgentRuntimeDecision decision() {
        return AgentRuntimeDecision.callAgent("safe-agent", Map.of("query", "check"), "approval");
    }

    private AgentRuntimeState state() {
        UUID sessionId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "check", sessionId, null, null, List.of(), null, null, List.of(), List.of(), List.of(), List.of(),
                null, InteractionMode.AGENT
        );
        return new AgentRuntimeState(
                request,
                new AgentContext(sessionId, "trace-approval", Map.of("requestSource", "chat")),
                null,
                List.of(),
                0
        );
    }
}
