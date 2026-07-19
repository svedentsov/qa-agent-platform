package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceProcessRunnerTest {

    @TempDir
    Path tempDir;

    @Test
    void passesOnlyAllowedEnvironmentAndForcesNonInteractiveGit() {
        AgentTaskWorkspaceScmProperties properties = properties();
        properties.setInheritedEnvironmentAllowList(List.of("PATH"));
        WorkspaceProcessRunner runner = new WorkspaceProcessRunner(properties, Map.of(
            "PATH", System.getenv().getOrDefault("PATH", ""),
            "ORCH_SECRET_SHOULD_NOT_LEAK", "very-secret"
        ));

        WorkspaceProcessResult result = runner.execute(request("environment", Duration.ofSeconds(10)));

        assertThat(result.succeeded()).isTrue();
        assertThat(result.outputComplete()).isTrue();
        assertThat(result.stdout())
            .contains("SECRET=null")
            .contains("PROMPT=0")
            .contains("INTERACTIVE=Never")
            .contains("NOSYSTEM=1")
            .contains("LFS_SKIP=1")
            .contains("ASKPASS=never")
            .doesNotContain("very-secret");
        assertThat(result.stdout()).contains(isWindows() ? "GLOBAL=NUL" : "GLOBAL=/dev/null");
    }

    @Test
    void drainsBothStreamsAndReportsBoundedTruncation() {
        AgentTaskWorkspaceScmProperties properties = properties();
        properties.setMaxStdoutBytes(1024);
        properties.setMaxStderrBytes(1536);
        WorkspaceProcessRunner runner = new WorkspaceProcessRunner(properties, Map.of());

        WorkspaceProcessResult result = runner.execute(request("large-output", Duration.ofSeconds(10)));

        assertThat(result.succeeded()).isTrue();
        assertThat(result.stdoutTruncated()).isTrue();
        assertThat(result.stderrTruncated()).isTrue();
        assertThat(result.stdout()).startsWith("OUT-BEGIN");
        assertThat(result.stderr()).startsWith("ERR-BEGIN");
        assertThat(result.stdout().getBytes(StandardCharsets.UTF_8)).hasSizeLessThanOrEqualTo(1024);
        assertThat(result.stderr().getBytes(StandardCharsets.UTF_8)).hasSizeLessThanOrEqualTo(1536);
    }

    @Test
    void timeoutTerminatesParentAndChildAndWaitsForThem() {
        AgentTaskWorkspaceScmProperties properties = properties();
        properties.setTerminationGrace(Duration.ofMillis(400));
        properties.setOutputDrainTimeout(Duration.ofSeconds(2));
        WorkspaceProcessRunner runner = new WorkspaceProcessRunner(properties, Map.of());

        WorkspaceProcessResult result = runner.execute(request("spawn-child", Duration.ofMillis(700)));

        long childPid = childPid(result);
        assertThat(result.timedOut()).isTrue();
        assertThat(result.processTreeTerminated()).isTrue();
        assertThat(ProcessHandle.of(childPid).map(ProcessHandle::isAlive).orElse(false)).isFalse();
    }

    @Test
    void completedParentCannotLeaveObservedChildRunning() {
        AgentTaskWorkspaceScmProperties properties = properties();
        WorkspaceProcessRunner runner = new WorkspaceProcessRunner(properties, Map.of());

        WorkspaceProcessResult result = runner.execute(request("spawn-child-and-exit", Duration.ofSeconds(5)));

        long childPid = childPid(result);
        assertThat(result.timedOut()).isFalse();
        assertThat(result.processTreeTerminated()).isTrue();
        assertThat(result.succeeded()).isTrue();
        assertThat(ProcessHandle.of(childPid).map(ProcessHandle::isAlive).orElse(false)).isFalse();
    }

    private AgentTaskWorkspaceScmProperties properties() {
        AgentTaskWorkspaceScmProperties properties = new AgentTaskWorkspaceScmProperties();
        properties.setCommandTimeout(Duration.ofSeconds(10));
        properties.setTerminationGrace(Duration.ofSeconds(1));
        properties.setOutputDrainTimeout(Duration.ofSeconds(2));
        return properties;
    }

    private WorkspaceProcessRequest request(String mode, Duration timeout) {
        return new WorkspaceProcessRequest(
            List.of(javaExecutable(), "-cp", probeClasspath(), WorkspaceProcessProbe.class.getName(), mode),
            tempDir,
            timeout
        );
    }

    private long childPid(WorkspaceProcessResult result) {
        return result.stdout().lines()
            .filter(line -> line.startsWith("CHILD_PID="))
            .map(line -> line.substring("CHILD_PID=".length()))
            .mapToLong(Long::parseLong)
            .findFirst()
            .orElseThrow();
    }

    private String probeClasspath() {
        try {
            return Path.of(WorkspaceProcessProbe.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                .toString();
        } catch (URISyntaxException error) {
            throw new IllegalStateException(error);
        }
    }

    private String javaExecutable() {
        return Path.of(System.getProperty("java.home"), "bin", isWindows() ? "java.exe" : "java").toString();
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}
