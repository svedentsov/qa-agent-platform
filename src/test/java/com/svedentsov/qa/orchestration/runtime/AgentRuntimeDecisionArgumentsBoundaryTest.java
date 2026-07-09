package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeDecisionArgumentsBoundaryTest {

    private static final Path RUNTIME_SOURCE_ROOT = Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime");
    private static final Pattern ARGUMENTS_ACCESS = Pattern.compile("\\.\\s*arguments\\s*\\(");
    private static final Set<String> ALLOWED_FILES = Set.of(
            "AgentRuntimeDecisionArgumentsSnapshot.java",
            "AgentRuntimePlannerDecisionArguments.java"
    );

    @Test
    void productionRuntimeReadsDecisionArgumentsOnlyThroughBoundaryAdapters() throws IOException {
        List<String> violations;
        try (Stream<Path> paths = Files.walk(RUNTIME_SOURCE_ROOT)) {
            violations = paths
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> !ALLOWED_FILES.contains(path.getFileName().toString()))
                    .flatMap(AgentRuntimeDecisionArgumentsBoundaryTest::argumentsAccessLines)
                    .toList();
        }

        assertThat(violations)
                .as("Прямой доступ к arguments() должен оставаться только в boundary adapters: %s", ALLOWED_FILES)
                .isEmpty();
    }

    private static Stream<String> argumentsAccessLines(Path path) {
        try {
            List<String> lines = Files.readAllLines(path);
            return java.util.stream.IntStream.range(0, lines.size())
                    .filter(index -> isCodeLine(lines.get(index)))
                    .filter(index -> ARGUMENTS_ACCESS.matcher(lines.get(index)).find())
                    .mapToObj(index -> path + ":" + (index + 1) + " " + lines.get(index).trim());
        } catch (IOException error) {
            throw new IllegalStateException("Не удалось прочитать Java-файл: " + path, error);
        }
    }

    private static boolean isCodeLine(String line) {
        String trimmed = line == null ? "" : line.trim();
        return !trimmed.isBlank()
                && !trimmed.startsWith("*")
                && !trimmed.startsWith("//")
                && !trimmed.startsWith("/*");
    }
}
