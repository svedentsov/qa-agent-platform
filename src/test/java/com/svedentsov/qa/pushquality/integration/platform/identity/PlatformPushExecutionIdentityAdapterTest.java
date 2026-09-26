package com.svedentsov.qa.pushquality.integration.platform.identity;

import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContextKeys;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PlatformPushExecutionIdentityAdapterTest {

    private final PlatformPushExecutionIdentityAdapter adapter =
        new PlatformPushExecutionIdentityAdapter();

    @Test
    void workerContextIsServerInternalAndLimitedToRequestedProject() {
        UUID projectId = UUID.randomUUID();

        StepVerifier.create(adapter.underServerInternalActor(
                "worker-actor",
                projectId,
                Mono.deferContextual(context -> Mono.just(
                    context.<RequestIdentity>get(RequestIdentity.CONTEXT_KEY)
                ))
            ))
            .assertNext(identity -> {
                assertThat(identity.userId()).isEqualTo("worker-actor");
                assertThat(identity.username()).isEqualTo("worker-actor");
                assertThat(identity.trustLevel()).isEqualTo(
                    RequestIdentity.TrustLevel.SERVER_INTERNAL
                );
                assertThat(identity.permissions()).isEmpty();
                assertThat(identity.projectIds()).containsExactly(
                    projectId.toString()
                );
            })
            .verifyComplete();
    }

    @Test
    void approvedAgentContextUsesServerFixedGrantAndKeepsBusinessContext() {
        UUID projectId = UUID.randomUUID();
        Map<String, Object> result = adapter.applyApprovedAgentIdentity(
            Map.of("projectId", projectId.toString(), "runId", "run-ref"),
            projectId,
            "pushquality-semantic-workload",
            "PUSH_QUALITY_SEMANTIC_EXECUTE",
            "PUSH_QUALITY_SEMANTIC_BATCH_READ",
            "PUSH_QUALITY_SEMANTIC_STAGE_WRITE",
            "push-semantic-execution-approval-v1"
        );

        @SuppressWarnings("unchecked")
        Map<String, Object> identity = (Map<String, Object>) result.get(
            WorkflowSecurityContextKeys.REQUEST_IDENTITY
        );
        assertThat(identity)
            .containsEntry("trustLevel", "SERVER_FIXED")
            .containsEntry("username", "pushquality-semantic-workload")
            .containsEntry("userId", "pushquality-semantic-workload")
            .containsEntry(
                "basePermissions",
                List.of("PUSH_QUALITY_SEMANTIC_EXECUTE")
            )
            .containsEntry(
                "workflowGrantPermissions",
                List.of("PUSH_QUALITY_SEMANTIC_EXECUTE")
            )
            .containsEntry(
                "workflowAclGrantProvenance",
                List.of("push-semantic-execution-approval-v1")
            );
        assertThat(result)
            .containsEntry("projectId", projectId.toString())
            .containsEntry("runId", "run-ref")
            .containsEntry(
                WorkflowSecurityContextKeys.AUTHORIZED_PROJECT_IDS,
                List.of(projectId.toString())
            )
            .containsEntry(
                WorkflowSecurityContextKeys.AUTHORIZED_READ_SCOPES,
                List.of("PUSH_QUALITY_SEMANTIC_BATCH_READ")
            )
            .containsEntry(
                WorkflowSecurityContextKeys.AUTHORIZED_WRITE_SCOPES,
                List.of("PUSH_QUALITY_SEMANTIC_STAGE_WRITE")
            );
    }

    @Test
    void workerOperationCannotUseBlankActor() {
        StepVerifier.create(adapter.underServerInternalActor(
                " ",
                UUID.randomUUID(),
                Mono.just("value")
            ))
            .expectError(IllegalArgumentException.class)
            .verify();
    }
}
