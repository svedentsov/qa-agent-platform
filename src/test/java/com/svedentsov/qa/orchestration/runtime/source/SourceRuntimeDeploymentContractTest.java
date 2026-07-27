package com.svedentsov.qa.orchestration.runtime.source;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class SourceRuntimeDeploymentContractTest {

    @Test
    void productionComposeEnablesCanonicalRegistryAndIngestionWorkerTogether() throws IOException {
        String compose = Files.readString(Path.of("docker-compose.yml"), StandardCharsets.UTF_8);

        assertThat(compose).contains(
                "APP_AGENT_WORKFLOW_SOURCE_REGISTRY_ENABLED=${APP_AGENT_WORKFLOW_SOURCE_REGISTRY_ENABLED:-true}",
                "APP_AGENT_WORKFLOW_SOURCE_INGESTION_WORKER_ENABLED=${APP_AGENT_WORKFLOW_SOURCE_INGESTION_WORKER_ENABLED:-true}"
        );
    }
}
