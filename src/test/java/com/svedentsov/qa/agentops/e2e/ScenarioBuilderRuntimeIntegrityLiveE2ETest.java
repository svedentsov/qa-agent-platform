package com.svedentsov.qa.agentops.e2e;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Duration;

@EnabledIfSystemProperty(named = "agentops.e2e.live", matches = "true")
class ScenarioBuilderRuntimeIntegrityLiveE2ETest {

    @Test
    void shouldReadRuntimeIntegrityFromLiveBackend() {
        String runId = System.getProperty("agentops.e2e.run-id");
        Assumptions.assumeTrue(runId != null && !runId.isBlank(), "Укажите -Dagentops.e2e.run-id=<UUID существующего запуска>");

        String baseUrl = System.getProperty("agentops.e2e.base-url", "http://127.0.0.1:8080");
        WebTestClient client = WebTestClient.bindToServer()
                .baseUrl(baseUrl)
                .defaultHeader("X-User-Id", "agentops-live-e2e")
                .defaultHeader("X-User-Name", "agentops-live-e2e@example.test")
                .defaultHeader("X-AgentOps-Permissions", "AGENTOPS_VIEW,AGENTOPS_MODEL_EDIT")
                .responseTimeout(Duration.ofSeconds(15))
                .build();

        client.get()
                .uri("/api/v1/agentops/scenario-builder/runs/{runId}/steps", runId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$").isArray();

        client.get()
                .uri("/api/v1/agentops/scenario-builder/runs/{runId}/diagnostics", runId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.runId").isEqualTo(runId)
                .jsonPath("$.qualityGate.status").exists()
                .jsonPath("$.completeness.traceCompletenessPercent").exists()
                .jsonPath("$.expectedSteps").isArray()
                .jsonPath("$.actualSteps").isArray();

        client.get()
                .uri("/api/v1/agentops/scenario-builder/audit/runtime-integrity?limit=1")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.runCount").exists()
                .jsonPath("$.averageTraceCompletenessPercent").exists()
                .jsonPath("$.diagnosticSql").exists();
    }
}
