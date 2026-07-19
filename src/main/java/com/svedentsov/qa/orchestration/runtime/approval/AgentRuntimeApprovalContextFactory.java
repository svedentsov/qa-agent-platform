package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketException;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketFailureCode;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.time.Instant;

import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;

/**
 * Формирует JSON-контекст подтверждения побочного эффекта агентской среды.
 */
final class AgentRuntimeApprovalContextFactory {

    private final ObjectMapper objectMapper;
    private final AgentContextPacketService contextPacketService;

    AgentRuntimeApprovalContextFactory(
            ObjectMapper objectMapper,
            AgentContextPacketService contextPacketService
    ) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.contextPacketService = Objects.requireNonNull(contextPacketService, "contextPacketService");
    }

    Mono<String> contextJson(
            AgentCapability capability,
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId
    ) {
        return contextJson(
                capability,
                decision,
                state,
                taskId,
                new SystemOrchestrationIdSource().next("approval-context"),
                new SystemOrchestrationTimeSource().now());
    }

    Mono<String> contextJson(
            AgentCapability capability,
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            UUID approvalId
    ) {
        return contextJson(
                capability,
                decision,
                state,
                taskId,
                approvalId,
                new SystemOrchestrationTimeSource().now());
    }

    Mono<String> contextJson(
            AgentCapability capability,
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            UUID approvalId,
            Instant requestedAt
    ) {
        Map<String, Object> context = new AgentRuntimeApprovalPendingContextPayload(
                capability,
                decision,
                state,
                taskId,
                approvalId,
                requestedAt
        ).toMap();
        Map<String, Object> redactedContext = new LinkedHashMap<>(AgentRuntimeRedactor.redactMap(context));
        redactedContext.put("approvalId", approvalId.toString());
        if (!contextPacketService.enabled()) {
            return Mono.error(new AgentContextPacketException(
                    AgentContextPacketFailureCode.CONTEXT_PACKET_KEY_NOT_CONFIGURED,
                    "Persisted approval requires signed ContextPacket support"
            ));
        }
        String checkpointDigest = contextPacketService.approvalCheckpointDigest(redactedContext);
        return contextPacketService.issueForApproval(
                        decision, state, taskId, approvalId, checkpointDigest)
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Signed approval ContextPacket issuance returned no packet while enabled"
                )))
                .map(packet -> {
                    Map<String, Object> signedContext = new LinkedHashMap<>(redactedContext);
                    signedContext.put(AgentContextPacketService.CONTEXT_KEY, packet);
                    return serialize(signedContext);
                });
    }

    private String serialize(Map<String, Object> context) {
        try {
            return objectMapper.writeValueAsString(context);
        } catch (JsonProcessingException error) {
            throw new AgentContextPacketException(
                    AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                    "Signed approval ContextPacket could not be serialized",
                    error
            );
        }
    }

}
