package com.svedentsov.qa.pushquality.integration.platform.identity;

import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrant;
import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContext;
import com.svedentsov.qa.pushquality.application.port.identity.PushExecutionIdentityPort;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Keeps platform RequestIdentity construction at the Push Quality integration edge.
 */
@Component
public final class PlatformPushExecutionIdentityAdapter
    implements PushExecutionIdentityPort {

    @Override
    public <T> Mono<T> underServerInternalActor(
        String actorId,
        UUID projectId,
        Mono<T> operation
    ) {
        return Mono.defer(() -> {
            String actor = requiredText(actorId, "actorId");
            UUID project = Objects.requireNonNull(projectId, "projectId");
            Mono<T> requiredOperation = Objects.requireNonNull(
                operation,
                "operation"
            );
            RequestIdentity identity = new RequestIdentity(
                actor,
                actor,
                List.of(),
                List.of(),
                List.of(project.toString()),
                List.of(),
                RequestIdentity.TrustLevel.SERVER_INTERNAL
            );
            return requiredOperation.contextWrite(context ->
                context.put(RequestIdentity.CONTEXT_KEY, identity)
            );
        });
    }

    @Override
    public Map<String, Object> applyApprovedAgentIdentity(
        Map<String, Object> businessContext,
        UUID projectId,
        String workloadIdentity,
        String executePermission,
        String batchReadScope,
        String stageWriteScope,
        String approvalProvenance
    ) {
        UUID project = Objects.requireNonNull(projectId, "projectId");
        String workload = requiredText(workloadIdentity, "workloadIdentity");
        String permission = requiredText(executePermission, "executePermission");
        String readScope = requiredText(batchReadScope, "batchReadScope");
        String writeScope = requiredText(stageWriteScope, "stageWriteScope");
        String provenance = requiredText(
            approvalProvenance,
            "approvalProvenance"
        );
        RequestIdentity identity = RequestIdentity.serverFixed(
            workload,
            workload,
            List.of(),
            List.of(permission),
            List.of(project.toString()),
            List.of()
        );
        WorkflowAclGrant grant = new WorkflowAclGrant(
            List.of(permission),
            List.of(readScope),
            List.of(writeScope),
            List.of(provenance)
        );
        return WorkflowSecurityContext.applyAuthoritativeIdentity(
            businessContext,
            identity,
            grant
        );
    }

    private static String requiredText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
        return value.strip();
    }
}
