package com.svedentsov.qa.shared;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class SystemMetricsDeploymentContractTest {

    @Test
    void applicationContainerCanReadGpuMetrics() throws IOException {
        String compose = Files.readString(Path.of("docker-compose.yml"), StandardCharsets.UTF_8)
                .replace("\r\n", "\n");
        String applicationService = compose.substring(
                compose.indexOf("  rag-app:"),
                compose.indexOf("\n  postgres:")
        );

        assertThat(applicationService).contains(
                "deploy:\n",
                "driver: nvidia",
                "count: all",
                "capabilities: [gpu]"
        );
    }

    @Test
    void ollamaReleasesIdleModelMemoryPromptly() throws IOException {
        String compose = Files.readString(Path.of("docker-compose.yml"), StandardCharsets.UTF_8)
                .replace("\r\n", "\n");
        String ollamaService = compose.substring(
                compose.indexOf("  ollama:"),
                compose.indexOf("\n  ollama-init:")
        );

        assertThat(ollamaService).contains("OLLAMA_KEEP_ALIVE=30s");
    }
}
