package com.svedentsov.qa.orchestration.architecture;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ImprovementBoundaryArchitectureTest {

    private static final Path POST_RUN = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/postrun");
    private static final Path CONTRACT = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/improvement/contract");

    @Test
    void postRunReviewUsesNeutralContractsInsteadOfRuntimeStorageInternals() throws Exception {
        assertThat(importsUnder(POST_RUN))
                .noneMatch(line -> line.contains(".runtime.trajectory."))
                .noneMatch(line -> line.contains(".runtime.learning."));
    }

    @Test
    void neutralImprovementContractsDoNotDependOnRuntimeImplementations() throws Exception {
        assertThat(importsUnder(CONTRACT))
                .noneMatch(line -> line.contains(".orchestration.runtime."));
    }

    private List<String> importsUnder(Path root) throws Exception {
        try (var paths = Files.walk(root)) {
            return paths
                    .filter(path -> path.toString().endsWith(".java"))
                    .flatMap(path -> importsOf(path).stream())
                    .sorted()
                    .toList();
        }
    }

    private List<String> importsOf(Path path) {
        try {
            return Files.readAllLines(path).stream()
                    .filter(line -> line.startsWith("import "))
                    .map(line -> path + ": " + line.trim())
                    .toList();
        } catch (Exception error) {
            throw new IllegalStateException("Could not inspect " + path, error);
        }
    }
}
