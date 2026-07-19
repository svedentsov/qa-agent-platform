package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class J2DockerSandboxPolicyTest {

    @Test
    void grantsChownOnlyToShortLivedOwnershipHelper() {
        CliJ2DockerSandbox sandbox = sandbox();

        List<String> command = sandbox.ownershipHelperCreateArguments(
                "owner", "source", Map.of("role", "owner"));

        assertThat(command).containsSubsequence("--network", "none")
                .containsSubsequence("--read-only", "--cap-drop", "ALL")
                .containsSubsequence("--cap-add", "CHOWN")
                .containsSubsequence("--security-opt", "no-new-privileges:true")
                .containsSubsequence("--user", "0:0")
                .containsSubsequence("--tmpfs",
                        "/home/gradle/.gradle:ro,noexec,nosuid,nodev,size=16777216,mode=0555")
                .containsSubsequence("--mount", "type=volume,source=source,target=/workspace")
                .containsSubsequence("--entrypoint", "/usr/bin/chown", image(),
                        "-R", "1000:1000", "/workspace");
        assertThat(command).doesNotContain("--privileged");
    }

    @Test
    void executionContainerIsNonRootReadOnlyAndHasNoAddedCapability() {
        CliJ2DockerSandbox sandbox = sandbox();

        List<String> command = sandbox.runContainerCreateArguments(
                "run", "source", Map.of("role", "run"));

        assertThat(command).containsSubsequence("--network", "none")
                .contains("--read-only")
                .containsSubsequence("--cap-drop", "ALL")
                .containsSubsequence("--security-opt", "no-new-privileges:true")
                .containsSubsequence("--user", "1000:1000")
                .containsSubsequence("--pids-limit", "256")
                .containsSubsequence("--memory", "4294967296")
                .containsSubsequence("--cpus", "2.0")
                .containsSubsequence("--tmpfs",
                        "/home/gradle/.gradle:ro,noexec,nosuid,nodev,size=16777216,mode=0555")
                .containsSubsequence("--tmpfs",
                        "/run:rw,nosuid,nodev,size=2147483648,uid=1000,gid=1000,mode=0700")
                .containsSubsequence("--env",
                        "GRADLE_RO_DEP_CACHE=/opt/j2-read-only-cache")
                .containsSubsequence("--env", "JAVA_OPTS=-Djava.io.tmpdir=/run/tmp")
                .containsSubsequence("--mount",
                        "type=volume,source=source,target=/input,readonly")
                .doesNotContain("--cap-add", "CHOWN", "--privileged");
    }

    @Test
    void gradleExecutionUsesExactOfflineReadOnlyCachePolicyAndTests() {
        List<String> command = sandbox().gradleExecArguments(
                "run", List.of("example.FirstTest", "example.SecondTest"));
        String rendered = String.join("\n", command);

        assertThat(command).containsSubsequence("container", "exec", "--user", "1000:1000")
                .containsSubsequence("--env",
                        "GRADLE_RO_DEP_CACHE=/opt/j2-read-only-cache")
                .containsSubsequence("--tests", "example.FirstTest", "--tests",
                        "example.SecondTest");
        assertThat(rendered).contains("gradle --offline --dependency-verification strict")
                .contains("mkdir -p /run/home /run/gradle-home /run/project-cache /run/tmp /run/workspace")
                .doesNotContain("cp -a /opt/j2-read-only-cache/modules-2");
    }

    @Test
    void markerCheckCanOnlyReadOwnedVolumeAndRejectsDifferentHash() {
        CliJ2DockerSandbox sandbox = sandbox();
        List<String> command = sandbox.volumeMarkerVerificationArguments("source");

        assertThat(command).containsSubsequence("--network", "none")
                .contains("--read-only")
                .containsSubsequence("--cap-drop", "ALL")
                .containsSubsequence("--user", "0:0")
                .containsSubsequence("--mount",
                        "type=volume,source=source,target=/input,readonly")
                .containsSubsequence("--entrypoint", "/usr/bin/sha256sum", image(),
                        "/input/.j2-owner-marker")
                .doesNotContain("--cap-add", "--privileged");
        String expected = "a".repeat(64);
        CliJ2DockerSandbox.requireVolumeMarkerOutput(
                expected + "  /input/.j2-owner-marker\n", expected);
        assertThatThrownBy(() -> CliJ2DockerSandbox.requireVolumeMarkerOutput(
                "b".repeat(64) + "  /input/.j2-owner-marker\n", expected))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("J2_DOCKER_VOLUME_MARKER_MISMATCH");
    }

    private CliJ2DockerSandbox sandbox() {
        String executable = Path.of(System.getProperty("java.home"), "bin",
                isWindows() ? "java.exe" : "java").toAbsolutePath().toString();
        return new CliJ2DockerSandbox(new LocalCiDockerSandboxProperties(
                true, executable, image(), "sha256:" + "a".repeat(64),
                "8.14.5", "21.0.11+10-LTS", "/opt/j2-read-only-cache",
                "b".repeat(64), "1000:1000", 256, 4_294_967_296L, 2.0d,
                2_147_483_648L, Duration.ofMinutes(2), Duration.ofMinutes(30),
                Duration.ofSeconds(10)), new ObjectMapper());
    }

    private String image() {
        return "qa-agent-platform/j2-ci-sandbox@sha256:" + "a".repeat(64);
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }
}
