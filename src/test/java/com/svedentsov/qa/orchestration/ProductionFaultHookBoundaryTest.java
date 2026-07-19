package com.svedentsov.qa.orchestration;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class ProductionFaultHookBoundaryTest {

    private static final Path PRODUCTION_SOURCE_ROOT = Path.of("src/main/java");
    private static final Path FRONTEND_SOURCE_ROOT = Path.of("src/main/resources/frontend/src");
    private static final Pattern E2E_TRIGGER = Pattern.compile("\\bE2E(?:\\d|_)");
    private static final Pattern QUERY_MARKER_HELPER = Pattern.compile(
            "(?i)(hasQueryMarker|e2eMarker|fault.*query.*marker|codexE2EChatSend|useCodexE2EChatAutosend)"
    );

    @Test
    void productionSourcesDoNotContainRequestActivatedTestFaultHooks() throws IOException {
        List<String> violations = new ArrayList<>();

        try (var files = Files.walk(PRODUCTION_SOURCE_ROOT)) {
            files.filter(path -> path.toString().endsWith(".java"))
                    .forEach(path -> inspect(path, violations));
        }
        try (var files = Files.walk(FRONTEND_SOURCE_ROOT)) {
            files.filter(ProductionFaultHookBoundaryTest::isExecutableFrontendSource)
                    .forEach(path -> inspect(path, violations));
        }

        assertThat(violations)
                .as("Fault injection must live in test-only code/profile and must never be activated by user query text")
                .isEmpty();
    }

    private static boolean isExecutableFrontendSource(Path path) {
        String normalized = path.toString().replace('\\', '/');
        return (normalized.endsWith(".ts") || normalized.endsWith(".tsx"))
                && !normalized.contains(".test.")
                && !normalized.contains(".spec.")
                && !normalized.contains("/__tests__/");
    }

    private static void inspect(Path path, List<String> violations) {
        try {
            List<String> lines = Files.readAllLines(path);
            for (int index = 0; index < lines.size(); index++) {
                String line = lines.get(index);
                if (E2E_TRIGGER.matcher(line).find() || QUERY_MARKER_HELPER.matcher(line).find()) {
                    violations.add(path + ":" + (index + 1) + ": " + line.strip());
                }
            }
        } catch (IOException error) {
            throw new IllegalStateException("Cannot inspect production source " + path, error);
        }
    }
}
