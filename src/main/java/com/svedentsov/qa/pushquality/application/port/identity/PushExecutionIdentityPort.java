package com.svedentsov.qa.pushquality.application.port.identity;

import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

/**
 * Platform-owned identity boundaries used by trusted Push Quality workflows.
 */
public interface PushExecutionIdentityPort {

    /**
     * Runs an operation with a scoped, server-internal actor identity.
     */
    <T> Mono<T> underServerInternalActor(
        String actorId,
        UUID projectId,
        Mono<T> operation
    );

    /**
     * Applies the durable approval's minimal server-fixed identity and ACL grant.
     */
    Map<String, Object> applyApprovedAgentIdentity(
        Map<String, Object> businessContext,
        UUID projectId,
        String workloadIdentity,
        String executePermission,
        String batchReadScope,
        String stageWriteScope,
        String approvalProvenance
    );
}
