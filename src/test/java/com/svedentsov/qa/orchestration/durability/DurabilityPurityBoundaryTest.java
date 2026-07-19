package com.svedentsov.qa.orchestration.durability;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DurabilityPurityBoundaryTest {

    private static final Path SOURCE_ROOT = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/durability");

    @Test
    void storageNeutralPrimitivesDependOnlyOnTheJdk() throws Exception {
        List<Path> sources;
        try (var paths = Files.list(SOURCE_ROOT)) {
            sources = paths
                    .filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java"))
                    .toList();
        }
        assertThat(sources).isNotEmpty();
        for (Path source : sources) {
            List<String> imports = Files.readAllLines(source).stream()
                    .map(String::trim)
                    .filter(line -> line.startsWith("import "))
                    .toList();
            assertThat(imports)
                    .as(source.toString())
                    .allMatch(line -> line.startsWith("import java."))
                    .noneMatch(line -> line.contains("org.springframework")
                            || line.contains("com.fasterxml.jackson")
                            || line.contains("reactor.")
                            || line.contains("io.r2dbc"));
        }
    }
}
