package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.audit.entity.AgentOpsAuditEvent;
import reactor.core.publisher.Mono;

public interface AgentOpsCanonicalAuditProducer {

    Mono<Void> emit(AgentOpsAuditEvent sourceEvent);

    static AgentOpsCanonicalAuditProducer noop() {
        return sourceEvent -> Mono.empty();
    }
}
