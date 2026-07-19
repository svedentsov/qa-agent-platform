package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifact;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactStore;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import reactor.test.StepVerifier;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeArtifactControllerTest {

    @Test
    void returnsContentOnlyForMatchingArtifactScope() {
        AgentRuntimeArtifactStore store = new AgentRuntimeArtifactStore();
        AgentRuntimeArtifact artifact = store.store(
                "test-report", "durable report payload", "preview",
                Map.of("tenantId", "tenant-a", "projectId", "project-a", "sessionId", "session-a")
        );
        AgentRuntimeArtifactController controller = new AgentRuntimeArtifactController(store);

        StepVerifier.create(controller.get(artifact.artifactId(), "tenant-a", "project-a", "session-a"))
                .assertNext(response -> {
                    assertThat(response.content()).isEqualTo("durable report payload");
                    assertThat(response.checksum()).hasSize(64);
                    assertThat(response.verificationStatus().name()).isEqualTo("RESOLVED");
                })
                .verifyComplete();

        StepVerifier.create(controller.get(artifact.artifactId(), "tenant-b", "project-a", "session-a"))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("403 FORBIDDEN"))
                .verify();
    }
}
