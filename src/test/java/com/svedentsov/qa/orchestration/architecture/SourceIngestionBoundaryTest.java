package com.svedentsov.qa.orchestration.architecture;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SourceIngestionBoundaryTest {

    private static final String WORKER_IMPORT =
            "com.svedentsov.qa.orchestration.runtime.source.ingestion.worker";
    private static final String BACKFILL_IMPORT =
            "com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill";

    @Test
    void runtimeConsumersDoNotImportWorkerOrBackfillImplementations() throws Exception {
        Path runtimeRoot = Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime");
        List<String> violations;
        try (var paths = Files.walk(runtimeRoot)) {
            violations = paths
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> !insideImplementation(path, "worker"))
                    .filter(path -> !insideImplementation(path, "backfill"))
                    .flatMap(path -> importsOf(path).stream())
                    .filter(line -> line.contains(WORKER_IMPORT) || line.contains(BACKFILL_IMPORT))
                    .sorted()
                    .toList();
        }
        assertThat(violations)
                .as("runtime consumers must use source-ingestion contracts, not worker/backfill classes")
                .isEmpty();
    }

    private boolean insideImplementation(Path path, String implementation) {
        String normalized = path.toString().replace('\\', '/');
        return normalized.contains("/source/ingestion/" + implementation + "/");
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
