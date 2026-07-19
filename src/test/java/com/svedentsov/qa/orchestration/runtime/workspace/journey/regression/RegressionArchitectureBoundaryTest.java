package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RegressionArchitectureBoundaryTest {

    @Test
    void j2UsesNeutralPortsAndDoesNotReachIntoWorkspaceImplementations() throws Exception {
        Path packagePath = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/journey/regression"
        );
        List<Path> sources;
        try (var paths = Files.walk(packagePath)) {
            sources = paths.filter(path -> path.toString().endsWith(".java"))
                .filter(path -> !path.getFileName().toString().endsWith("Adapter.java"))
                .sorted().toList();
        }
        String allSources = sources.stream().map(path -> {
            try {
                return Files.readString(path);
            } catch (java.io.IOException error) {
                throw new IllegalStateException(error);
            }
        }).reduce("", (left, right) -> left + "\n" + right);

        assertThat(sources).isNotEmpty();
        assertThat(Files.readString(packagePath.resolve("RegressionScmPort.java")))
            .contains("interface RegressionScmPort")
            .contains("Mono<RegressionContracts.DiffSnapshot> freeze");
        assertThat(allSources)
            .doesNotContain(
                "AgentTaskWorkspaceService",
                "AgentTaskWorkspaceGitService",
                ".runtime.workspace.scm",
                ".runtime.workspace.route",
                ".runtime.workspace.execution",
                ".runtime.workspace.verification",
                ".block(",
                ".subscribe(",
                "Thread.sleep("
            );
    }
}
