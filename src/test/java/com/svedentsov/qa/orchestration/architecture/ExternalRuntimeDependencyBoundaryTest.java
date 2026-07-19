package com.svedentsov.qa.orchestration.architecture;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ExternalRuntimeDependencyBoundaryTest {

    private static final List<String> EXTERNAL_AREAS = List.of("agent", "chat", "rag", "skills", "web");
    private static final String FORBIDDEN_REFERENCE = "com.svedentsov.qa.orchestration";

    @Test
    void externalAssistantAreasDoNotReferenceOrchestrationImplementation() throws IOException {
        Path sourceRoot = Path.of("src/main/java/com/svedentsov/qa");
        List<String> violations = EXTERNAL_AREAS.stream()
                .flatMap(area -> javaFiles(sourceRoot.resolve(area)).stream())
                .flatMap(path -> forbiddenReferences(path).stream())
                .sorted()
                .toList();

        assertThat(violations)
                .as("agent/chat/rag/skills/web must use neutral contracts and ports; orchestration references must be zero")
                .isEmpty();
    }

    private static List<Path> javaFiles(Path root) {
        try (var files = Files.walk(root)) {
            return files.filter(path -> path.toString().endsWith(".java")).toList();
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    private static List<String> forbiddenReferences(Path file) {
        try {
            return Files.readAllLines(file).stream()
                    .filter(line -> line.contains(FORBIDDEN_REFERENCE))
                    .map(line -> file.toString().replace('\\', '/') + ": " + line.trim())
                    .toList();
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }
}
