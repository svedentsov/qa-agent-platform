package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalCiDockerSandboxPropertiesTest {

    @Test
    void acceptsOnlyCompleteExplicitPinnedConfiguration() {
        LocalCiDockerSandboxProperties properties = valid();

        assertThat(properties.enabled()).isTrue();
        assertThat(properties.image()).endsWith("@sha256:" + "a".repeat(64));
        assertThat(properties.readOnlyCacheManifestSha256()).isEqualTo("b".repeat(64));
        assertThat(properties.user()).isEqualTo("1000:1000");
    }

    @Test
    void rejectsTagInsteadOfDigestAndRootUser() {
        assertThatThrownBy(() -> properties("gradle:8.14.5", "1000:1000"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exact sha256 digest");
        assertThatThrownBy(() -> properties(
                "qa/j2@sha256:" + "a".repeat(64), "0:0"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("non-root numeric");
    }

    @Test
    void rejectsUnboundedResourcesAndWrongCacheReceipt() {
        assertThatThrownBy(() -> new LocalCiDockerSandboxProperties(
                true, "docker", "qa/j2@sha256:" + "a".repeat(64),
                "sha256:" + "a".repeat(64), "8.14.5", "21.0.11+10-LTS",
                "/tmp/cache", "not-a-hash", "1000:1000", 1, 1, 99,
                2, Duration.ZERO, Duration.ZERO, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void applicationDefaultsToDisabledAndPinsVerifiedLocalImageReceipt() throws Exception {
        String application = Files.readString(Path.of("src/main/resources/application.yml"));

        assertThat(application)
                .contains("QA_ORCHESTRATION_J2_DOCKER_SANDBOX_ENABLED:false")
                .contains("qa-agent-platform/j2-ci-sandbox@sha256:"
                        + "c05a03dbd9dc0fe0f0b7e8a0d20355eb4dd343538e153e4cff8c189553046d8f")
                .contains("expected-image-id: \"sha256:"
                        + "c05a03dbd9dc0fe0f0b7e8a0d20355eb4dd343538e153e4cff8c189553046d8f\"")
                .contains("read-only-cache-manifest-sha256: \""
                        + "3b75b3e907f028a58022b7056460aa73003775534bdcd017d4613fb00d080309\"");
    }

    private LocalCiDockerSandboxProperties valid() {
        return properties("qa/j2@sha256:" + "a".repeat(64), "1000:1000");
    }

    private LocalCiDockerSandboxProperties properties(String image, String user) {
        return new LocalCiDockerSandboxProperties(
                true, "docker", image, "sha256:" + "a".repeat(64),
                "8.14.5", "21.0.11+10-LTS", "/opt/j2-read-only-cache",
                "b".repeat(64), user, 256, 4_294_967_296L, 2.0d,
                2_147_483_648L, Duration.ofMinutes(2), Duration.ofMinutes(30),
                Duration.ofSeconds(10));
    }
}
