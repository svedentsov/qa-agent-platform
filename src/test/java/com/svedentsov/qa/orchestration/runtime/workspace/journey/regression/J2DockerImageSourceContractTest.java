package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class J2DockerImageSourceContractTest {

    private static final String BASE_DIGEST =
            "gradle@sha256:dae150d9066fc04a791ec7f0adc1a0eb4e867f11d76d03063ee0a60e5da56149";

    @Test
    void dockerfilePinsBaseBuildsVerifiedReadOnlyCacheAndEndsNonRoot() throws Exception {
        String dockerfile = Files.readString(Path.of("docker/j2-ci/Dockerfile"));

        assertThat(dockerfile)
                .contains("ARG BASE_IMAGE=" + BASE_DIGEST)
                .contains("--dependency-verification strict")
                .contains("orchestrationDependencyIntegrityGate")
                .contains("cache-manifest.sha256", "cache-manifest.digest")
                .contains("chmod -R a-w /j2-read-only-cache")
                .contains("COPY --from=dependency-seed /j2-read-only-cache /opt/j2-read-only-cache")
                .contains("com.svedentsov.qa.j2.sandbox=\"v1\"")
                .endsWith("USER gradle\nWORKDIR /workspace\n")
                .doesNotContain("COPY .", "ADD http://", "ADD https://", "curl ", "wget ",
                        "--mount=type=bind", "/var/run/docker.sock");
        assertThat(count(dockerfile, "FROM ${BASE_IMAGE}" )).isEqualTo(2);
    }

    @Test
    void buildContextWhitelistsOnlyBuildConfigurationLocksAndContractSchema() throws Exception {
        List<String> lines = Files.readAllLines(
                Path.of("docker/j2-ci/Dockerfile.dockerignore")).stream()
                .map(String::trim).filter(line -> !line.isBlank()).toList();

        assertThat(lines.getFirst()).isEqualTo("**");
        assertThat(lines).containsExactly(
                "**", "!build.gradle", "!settings.gradle", "!gradle.properties",
                "!gradle.lockfile", "!gradle/", "!gradle/**", "!config/", "!config/**",
                "!src/", "!src/main/", "!src/main/resources/",
                "!src/main/resources/assistant-contract/",
                "!src/main/resources/assistant-contract/**");
        assertThat(String.join("\n", lines)).doesNotContain(
                "src/main/java", "src/test", "build/", ".git", "!.gradle/");
    }

    private int count(String value, String token) {
        return (value.length() - value.replace(token, "").length()) / token.length();
    }
}
