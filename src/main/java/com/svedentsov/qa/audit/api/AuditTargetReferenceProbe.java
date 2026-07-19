package com.svedentsov.qa.audit.api;

import reactor.core.publisher.Mono;

import java.util.UUID;

/** Fail-closed existence checks used before exposing target-specific Audit links. */
public interface AuditTargetReferenceProbe {

    Mono<Boolean> agentOpsRunExists(UUID runId);

    Mono<Boolean> trajectoryExists(UUID sessionId);
}
