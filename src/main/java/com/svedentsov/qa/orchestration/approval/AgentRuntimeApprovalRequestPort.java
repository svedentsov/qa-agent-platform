package com.svedentsov.qa.orchestration.approval;

import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Граница создания подтверждения, не привязанная к реализации хранения и возобновления. */
public interface AgentRuntimeApprovalRequestPort {

    Mono<PendingApproval> createPendingApproval(
            AgentCapability capability,
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId
    );
}
