package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class OllamaSemanticEmbeddingDeploymentContractTest {

    private static final String EMBEDDING_DIGEST =
            "468836162de7f81e041c43663fedbbba921dcea9b9fefea135685a39b2d83dd8";
    private static final String GPT_OSS_DIGEST =
            "17052f91a42e97930aa6e28a6c6c06a983e6a58dbb00434885a0cf5313e376f7";

    @Test
    void composePinsModelsAcrossApplicationInitializerAndHealthcheck()
            throws IOException {
        String compose = read("docker-compose.yml");

        assertThat(compose)
                .contains(
                        "APP_PUSHQUALITY_CLUSTERING_EMBEDDING_MODEL_DIGEST="
                                + "${APP_PUSHQUALITY_CLUSTERING_"
                                + "EMBEDDING_MODEL_DIGEST:-"
                                + EMBEDDING_DIGEST
                                + "}"
                )
                .contains(
                        "OLLAMA_EMBEDDING_MODEL_DIGEST="
                                + "${APP_PUSHQUALITY_CLUSTERING_"
                                + "EMBEDDING_MODEL_DIGEST:-"
                                + EMBEDDING_DIGEST
                                + "}"
                )
                .contains(
                        "OLLAMA_GPT_OSS_MODEL_DIGEST="
                                + "${OLLAMA_GPT_OSS_MODEL_DIGEST:-"
                                + GPT_OSS_DIGEST
                                + "}"
                )
                .contains(
                        "/root/.ollama/models/manifests/"
                                + "registry.ollama.ai/library/"
                                + "mxbai-embed-large/latest"
                )
                .contains(
                        "/root/.ollama/models/manifests/"
                                + "registry.ollama.ai/library/gpt-oss/20b"
                )
                .contains("condition: service_started");
    }

    @Test
    void bootstrapBoundsRegistryCallsAndAlwaysRemovesTemporaryEgress()
            throws IOException {
        String initializer = read("scripts/init-models.sh");
        String bootstrap = read("scripts/Bootstrap-OllamaModels.ps1");

        assertThat(initializer)
                .contains("OLLAMA_CONNECT_TIMEOUT_SECONDS")
                .contains("OLLAMA_PULL_TIMEOUT_SECONDS")
                .contains("--connect-timeout")
                .contains("--max-time")
                .contains("--speed-limit")
                .contains("--speed-time")
                .contains("OLLAMA_EMBEDDING_MODEL_DIGEST");
        assertThat(bootstrap)
                .contains("\"--project-directory\"")
                .contains("\"network\"")
                .contains("\"disconnect\"")
                .contains("\"--force\"")
                .contains("if (Test-NetworkAttached)");
    }

    @Test
    void iamBootstrapPasswordIsAConfigTreeSecretNotContainerEnvironment()
            throws IOException {
        String compose = read("docker-compose.yml");
        String application = read("src/main/resources/application.yml");

        assertThat(compose)
                .doesNotContain(
                        "- APP_SECURITY_IAM_BOOTSTRAP_PASSWORD="
                )
                .contains("source: iam_bootstrap_password")
                .contains(
                        "target: app.security.iam.bootstrap.password"
                );
        assertThat(application)
                .doesNotContain(
                        "password: \"${APP_SECURITY_IAM_"
                                + "BOOTSTRAP_PASSWORD:}\""
                );
    }

    private static String read(String path) throws IOException {
        return Files.readString(
                Path.of(path),
                StandardCharsets.UTF_8
        );
    }
}
