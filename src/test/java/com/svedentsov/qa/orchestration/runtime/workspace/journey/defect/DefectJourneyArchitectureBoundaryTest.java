package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DefectJourneyArchitectureBoundaryTest {

    @Test
    void j3DependsOnlyOnItsNeutralPorts() throws Exception {
        Path packagePath = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/journey/defect"
        );
        List<Path> sources;
        try (var paths = Files.walk(packagePath)) {
            sources = paths.filter(path -> path.toString().endsWith(".java")).sorted().toList();
        }
        String source = sources.stream().map(path -> {
            try {
                return Files.readString(path);
            } catch (java.io.IOException error) {
                throw new IllegalStateException(error);
            }
        }).reduce("", (left, right) -> left + "\n" + right);

        assertThat(sources).isNotEmpty();
        assertThat(Files.readString(packagePath.resolve("OfficialTestRunGateway.java")))
            .contains("interface OfficialTestRunGateway")
            .contains("fetchOfficial")
            .contains("start");
        assertThat(Files.readString(packagePath.resolve("DefectTrackerGateway.java")))
            .contains("interface DefectTrackerGateway")
            .contains("fetchOfficial");
        assertThat(source).doesNotContain(
            "AgentTaskWorkspaceService",
            ".runtime.workspace.route",
            ".runtime.workspace.execution",
            ".runtime.workspace.verification",
            ".runtime.workspace.readiness",
            ".block(",
            ".subscribe(",
            "Thread.sleep(",
            "@Service"
        );
    }
}
