package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceCanonicalPathPolicyTest {

    @TempDir
    Path tempDir;

    @Test
    void explicitAllowedRootsDoNotImplicitlyAddCurrentDirectory() throws Exception {
        Path allowed = Files.createDirectory(tempDir.resolve("allowed"));
        AgentWorkflowProperties properties = properties(allowed);
        WorkspaceCanonicalPathPolicy policy = new WorkspaceCanonicalPathPolicy(properties);

        assertThat(policy.resolveRepositoryRoot(allowed.toString())).isEqualTo(allowed.toRealPath());
        assertThatThrownBy(() -> policy.resolveRepositoryRoot(Path.of("").toString()))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsRelativeWorktreeEscapeBeforeCreatingOutsideDirectory() throws Exception {
        Path allowed = Files.createDirectory(tempDir.resolve("relative-root"));
        Path escaped = tempDir.resolve("escaped-worktrees");
        AgentWorkflowProperties properties = properties(allowed);
        properties.setTaskWorkspacesRoot("../escaped-worktrees");
        WorkspaceCanonicalPathPolicy policy = new WorkspaceCanonicalPathPolicy(properties);

        assertThatThrownBy(() -> policy.prepareWorktreeRoot(allowed.toRealPath()))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("escaped repository root");
        assertThat(Files.exists(escaped, LinkOption.NOFOLLOW_LINKS)).isFalse();
    }

    @Test
    void rejectsSymbolicLinkEscapeAndRejectsItAgainAfterDirectorySwap() throws Exception {
        Path allowed = Files.createDirectory(tempDir.resolve("allowed"));
        Path outside = Files.createDirectory(tempDir.resolve("outside"));
        Path work = Files.createDirectory(allowed.resolve("work"));
        WorkspaceCanonicalPathPolicy policy = new WorkspaceCanonicalPathPolicy(properties(allowed));

        policy.revalidateExistingWithin(allowed, work, "work");
        Files.move(work, allowed.resolve("work-original"));
        assumeSymbolicLink(allowed.resolve("work"), outside);

        assertThatThrownBy(() -> policy.revalidateExistingWithin(allowed, allowed.resolve("work"), "work"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> policy.resolveRepositoryRoot(allowed.resolve("work").toString()))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsWindowsJunctionWhenPlatformAllowsCreatingOne() throws Exception {
        Assumptions.assumeTrue(isWindows(), "junction check is Windows-specific");
        Path allowed = Files.createDirectory(tempDir.resolve("allowed"));
        Path outside = Files.createDirectory(tempDir.resolve("outside"));
        Path junction = allowed.resolve("junction");
        Process process = new ProcessBuilder(
            "cmd.exe", "/d", "/c", "mklink", "/J", junction.toString(), outside.toString()
        ).redirectErrorStream(true).start();
        boolean finished = process.waitFor(10, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            process.waitFor(5, TimeUnit.SECONDS);
        }
        Assumptions.assumeTrue(finished && process.exitValue() == 0, "junction creation is not permitted");
        Assumptions.assumeTrue(Files.exists(junction, LinkOption.NOFOLLOW_LINKS), "junction was not created");

        WorkspaceCanonicalPathPolicy policy = new WorkspaceCanonicalPathPolicy(properties(allowed));
        assertThatThrownBy(() -> policy.resolveRepositoryRoot(junction.toString()))
            .isInstanceOf(IllegalArgumentException.class);
    }

    private AgentWorkflowProperties properties(Path allowed) {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setTaskWorkspacesAllowedRepositoryRoots(allowed.toString());
        properties.setTaskWorkspacesRoot(allowed.resolve("worktrees").toString());
        return properties;
    }

    private void assumeSymbolicLink(Path link, Path target) throws IOException {
        try {
            Files.createSymbolicLink(link, target);
        } catch (IOException | UnsupportedOperationException | SecurityException error) {
            Assumptions.assumeTrue(false, "symbolic links are not available: " + error.getMessage());
        }
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}
