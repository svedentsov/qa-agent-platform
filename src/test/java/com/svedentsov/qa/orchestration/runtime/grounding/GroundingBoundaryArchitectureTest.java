package com.svedentsov.qa.orchestration.runtime.grounding;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GroundingBoundaryArchitectureTest {

    private static final Path BOUNDARY = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/grounding"
    );

    @Test
    void neutralBoundaryDoesNotImportAdaptersOrApplicationFrameworks() throws IOException {
        List<String> forbidden = List.of(
                "org.springframework",
                "io.r2dbc",
                ".rag.",
                ".chat.",
                ".ingestion.",
                ".runtime.evidence.",
                ".runtime.source."
        );
        try (var files = Files.walk(BOUNDARY)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                assertThat(forbidden)
                        .as("forbidden imports in %s", file)
                        .noneMatch(source::contains);
            }
        }
    }

    @Test
    void neutralCitationContractHasNoRagProjectionType() throws IOException {
        String source = Files.readString(BOUNDARY.resolve("GroundingCitation.java"));
        assertThat(source).doesNotContain("SourceCitation");
    }
}
