package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifact;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactContent;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactResolutionStatus;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactStore;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeArtifactControllerTest {

    private static final String INTERNAL_MARKER = "__INTERNAL_ARTIFACT_VERIFICATION__";

    @Test
    void readsOnlyAfterTrustedIdentityScopeVerification() {
        AgentRuntimeArtifactStore store = mock(AgentRuntimeArtifactStore.class);
        OrchestrationResourceScopeAuthorizer authorizer = realAuthorizer();
        AgentRuntimeArtifact artifact = artifact("tenant-a", "project-a");
        when(store.inspect(artifact.artifactId()))
                .thenReturn(new AgentRuntimeArtifactContent(
                        AgentRuntimeArtifactResolutionStatus.RESOLVED, artifact, ""));
        when(store.resolve(artifact.artifactId(), "tenant-a", "project-a", null))
                .thenReturn(new AgentRuntimeArtifactContent(
                        AgentRuntimeArtifactResolutionStatus.RESOLVED, artifact, "xxx"));
        AgentRuntimeArtifactController controller = new AgentRuntimeArtifactController(store, authorizer);

        StepVerifier.create(controller.get(artifact.artifactId(), null, null, null)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity())))
                .assertNext(response -> {
                    assertThat(response.content().length()).isEqualTo(3);
                    assertThat(response.checksum()).isEqualTo(artifact.contentHash());
                    assertThat(response.size()).isEqualTo(artifact.originalLength());
                    assertThat(response.verificationStatus())
                            .isEqualTo(AgentRuntimeArtifactResolutionStatus.RESOLVED);
                })
                .verifyComplete();

        verify(store).resolve(artifact.artifactId(), "tenant-a", "project-a", null);
    }

    @Test
    void clientProjectCannotAuthorizeAnUnscopedArtifact() {
        AgentRuntimeArtifactStore store = mock(AgentRuntimeArtifactStore.class);
        AgentRuntimeArtifact artifact = artifact(null, null);
        when(store.inspect(artifact.artifactId()))
                .thenReturn(new AgentRuntimeArtifactContent(
                        AgentRuntimeArtifactResolutionStatus.RESOLVED, artifact, ""));
        AgentRuntimeArtifactController controller = new AgentRuntimeArtifactController(store, realAuthorizer());

        StepVerifier.create(controller.get(artifact.artifactId(), "tenant-a", "project-a", null)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity())))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(store, never()).resolve(
                eq(artifact.artifactId()), eq(null), eq(null), eq(null));
    }

    @Test
    void rejectsForeignProjectBeforeReadingArtifact() {
        AgentRuntimeArtifactStore store = mock(AgentRuntimeArtifactStore.class);
        AgentRuntimeArtifactController controller = new AgentRuntimeArtifactController(store, realAuthorizer());

        StepVerifier.create(controller.get(
                                "runtime-artifact-v2-foreign", "tenant-a", "project-b", null)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity())))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(store, never()).resolve(
                eq("runtime-artifact-v2-foreign"), eq("tenant-a"), eq("project-b"), eq(null));
    }

    @Test
    void rejectsInternalVerificationMarkerAsClientScope() {
        AgentRuntimeArtifactStore store = mock(AgentRuntimeArtifactStore.class);
        AgentRuntimeArtifactController controller = new AgentRuntimeArtifactController(store, realAuthorizer());

        StepVerifier.create(controller.get(
                                "runtime-artifact-v2-marker", "tenant-a", INTERNAL_MARKER, null)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity())))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(store, never()).resolve(
                eq("runtime-artifact-v2-marker"), eq("tenant-a"), eq(INTERNAL_MARKER), eq(null));
    }

    private OrchestrationResourceScopeAuthorizer realAuthorizer() {
        return new OrchestrationResourceScopeAuthorizer(
                new SecurityContextAccessor(""),
                mock(com.svedentsov.qa.chat.domain.ChatSessionRepository.class)
        );
    }

    private RequestIdentity identity() {
        return RequestIdentity.authenticated(
                "alice", "alice", List.of("ROLE_USER"), List.of("ORCHESTRATION_VIEW"),
                List.of("project-a"), List.of("tenant-a")
        );
    }

    private AgentRuntimeArtifact artifact(String tenantId, String projectId) {
        Map<String, Object> metadata = tenantId == null && projectId == null
                ? Map.of()
                : Map.of("tenantId", tenantId, "projectId", projectId);
        return new AgentRuntimeArtifact(
                "runtime-artifact-v2-controller-test",
                "test-report",
                "a".repeat(64),
                3,
                "preview",
                Instant.parse("2026-09-19T00:00:00Z"),
                metadata,
                "text/plain; charset=UTF-8",
                "runtime-artifact-v1",
                "db://agent-runtime-artifacts/runtime-artifact-v2-controller-test",
                Instant.parse("2026-10-19T00:00:00Z"),
                AgentRuntimeArtifactResolutionStatus.RESOLVED
        );
    }
}
