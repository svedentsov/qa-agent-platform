package com.svedentsov.qa.agent.git.tools;

import com.svedentsov.qa.agent.git.model.GitMetricsReport;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GitMetricsClientTest {

    @TempDir
    Path repo;

    @Test
    void fetchesMetricsFromLocalGitRepository() throws Exception {
        Assumptions.assumeTrue(gitAvailable());
        runChecked(repo, Map.of(), "git", "init");
        runChecked(repo, Map.of(), "git", "config", "user.email", "qa@example.com");
        runChecked(repo, Map.of(), "git", "config", "user.name", "QA Tester");

        Files.writeString(repo.resolve("README.md"), "one\n");
        runChecked(repo, Map.of(), "git", "add", "README.md");
        runChecked(repo, Map.of(
                "GIT_AUTHOR_DATE", "2026-07-07T10:00:00+03:00",
                "GIT_COMMITTER_DATE", "2026-07-07T10:00:00+03:00"
        ), "git", "commit", "-m", "Add readme");

        Files.writeString(repo.resolve("README.md"), "one\ntwo\n");
        runChecked(repo, Map.of(), "git", "add", "README.md");
        runChecked(repo, Map.of(
                "GIT_AUTHOR_DATE", "2026-07-08T10:00:00+03:00",
                "GIT_COMMITTER_DATE", "2026-07-08T10:00:00+03:00"
        ), "git", "commit", "-m", "Extend readme");

        GitMetricsClient client = new GitMetricsClient(WebClient.builder());

        GitMetricsReport report = client.fetchMetrics(
                repo.toString(),
                Instant.parse("2026-07-01T00:00:00Z"),
                Instant.parse("2026-07-09T00:00:00Z")
        ).block(Duration.ofSeconds(10));

        assertThat(report).isNotNull();
        assertThat(report.getTotalPRs()).isEqualTo(2);
        assertThat(report.getMergedPRs()).isEqualTo(2);
        assertThat(report.getMergeRate()).isEqualTo(1.0);
        assertThat(report.getAvgPRSize()).isGreaterThan(0);
        assertThat(report.getTopAuthors()).contains("QA Tester");
    }

    private boolean gitAvailable() {
        try {
            return run(null, Map.of(), "git", "--version").exitCode() == 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    private void runChecked(Path workingDirectory, Map<String, String> environment, String... command) throws IOException, InterruptedException {
        CommandResult result = run(workingDirectory, environment, command);
        assertThat(result.exitCode()).as(String.join(" ", command)).isEqualTo(0);
    }

    private CommandResult run(Path workingDirectory, Map<String, String> environment, String... command) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command);
        if (workingDirectory != null) {
            builder.directory(workingDirectory.toFile());
        }
        builder.environment().putAll(environment);
        Process process = builder.redirectErrorStream(true).start();
        int exitCode = process.waitFor();
        return new CommandResult(exitCode);
    }

    private record CommandResult(int exitCode) {
    }
}
