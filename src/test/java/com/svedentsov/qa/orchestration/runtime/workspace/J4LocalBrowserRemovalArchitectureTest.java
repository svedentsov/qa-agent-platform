package com.svedentsov.qa.orchestration.runtime.workspace;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class J4LocalBrowserRemovalArchitectureTest {

    private static final Path WORKSPACE_SOURCE = Path.of(
        "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace");
    private static final Path RELEASE_SOURCE = Path.of(
        "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/journey/release");

    @Test
    void localBrowserExecutionAndFilesystemEvidenceSourcesAreAbsent() throws IOException {
        List<String> removedFiles = List.of(
            "exploratory/local/LocalExploratoryRunStorage.java",
            "exploratory/local/SanitizedExploratoryArtifactStore.java",
            "exploratory/local/LocalIsolatedPlaywrightBrowserAdapter.java",
            "exploratory/local/ExploratoryBrowserReceiptLedger.java",
            "journey/exploratory/ExploratoryBrowserPort.java",
            "journey/exploratory/PostgresExploratoryJourneyRepository.java",
            "journey/J4ExplorationContextController.java",
            "journey/J4FindingReviewController.java");

        for (String removedFile : removedFiles) {
            assertThat(WORKSPACE_SOURCE.resolve(removedFile))
                .as("removed J4 source %s", removedFile)
                .doesNotExist();
        }
    }

    @Test
    void workspaceProductionSourcesContainNoJ4BrowserExecutionOrArtifactRoute() throws IOException {
        try (Stream<Path> paths = Files.walk(WORKSPACE_SOURCE)) {
            List<String> source = paths
                .filter(path -> path.toString().endsWith(".java"))
                .map(this::read)
                .toList();

            assertThat(source).allSatisfy(text -> assertThat(text)
                .doesNotContain(
                    "J4_EXPLORATORY_UI",
                    "EXPLORATION_CHARTER",
                    "LocalExploratoryRunStorage",
                    "SanitizedExploratoryArtifactStore",
                    "LocalIsolatedPlaywrightBrowserAdapter",
                    "j4.browser-action-trace",
                    "j4.browser-artifacts",
                    "launchPersistentContext",
                    "requiresBrowserUiProof",
                    "/api/v1/orchestrator/j4/"));
        }
    }

    @Test
    void releaseProductionSourcesContainNoJ4SourceOrExploratoryDimension() throws IOException {
        try (Stream<Path> paths = Files.walk(RELEASE_SOURCE)) {
            List<String> source = paths
                .filter(path -> path.toString().endsWith(".java"))
                .map(this::read)
                .toList();

            assertThat(source).allSatisfy(text -> assertThat(text)
                .doesNotContain(
                    "J4_EXPLORATORY_UI",
                    "J4_EXPLORATORY_RUN",
                    "J4_HUMAN_FINDING_REVIEW",
                    "QualityDimension.EXPLORATORY",
                    "EXPLORATORY"));
        }
    }

    private String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("J4_LOCAL_SOURCE_SCAN_FAILED", error);
        }
    }
}
