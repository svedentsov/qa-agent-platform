package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeLegacyBoundaryTest {

    private static final Path RUNTIME_SOURCE_ROOT = Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime");
    private static final Pattern RAW_LEGACY_CONTEXT_KEY = Pattern.compile("\"(?:userQuestion|technicalContext)\"");
    private static final Pattern LEGACY_CHILD_PATH = Pattern.compile("\\bexecuteLegacyChildAgent\\b");
    private static final Pattern LEGACY_JSON_LLM_CALL = Pattern.compile("\\.\\s*callForJson\\s*\\(");
    private static final Pattern LEGACY_TEXT_LLM_CALL = Pattern.compile("\\bllmClient\\s*\\.\\s*call\\s*\\(");
    private static final Set<String> LEGACY_LLM_CALL_FILES = Set.of();

    @Test
    void productionRuntimeKeepsNoLegacyLlmCallsAndNoRawContextKeys() throws IOException {
        List<String> violations;
        try (Stream<Path> paths = Files.walk(RUNTIME_SOURCE_ROOT)) {
            violations = paths
                    .filter(path -> path.toString().endsWith(".java"))
                    .flatMap(AgentRuntimeLegacyBoundaryTest::legacyBoundaryViolations)
                    .toList();
        }

        assertThat(violations)
                .as("legacy-ключи context и устаревшие LLM-вызовы должны быть удалены из production runtime")
                .isEmpty();
    }

    private static Stream<String> legacyBoundaryViolations(Path path) {
        try {
            String fileName = path.getFileName().toString();
            List<String> lines = Files.readAllLines(path);
            return java.util.stream.IntStream.range(0, lines.size())
                    .filter(index -> isCodeLine(lines.get(index)))
                    .filter(index -> isViolation(fileName, lines.get(index)))
                    .mapToObj(index -> path + ":" + (index + 1) + " " + lines.get(index).trim());
        } catch (IOException error) {
            throw new IllegalStateException("Не удалось прочитать Java-файл: " + path, error);
        }
    }

    private static boolean isViolation(String fileName, String line) {
        if (LEGACY_CHILD_PATH.matcher(line).find()) {
            return true;
        }
        if (RAW_LEGACY_CONTEXT_KEY.matcher(line).find()) {
            return true;
        }
        return (LEGACY_JSON_LLM_CALL.matcher(line).find() || LEGACY_TEXT_LLM_CALL.matcher(line).find())
                && !LEGACY_LLM_CALL_FILES.contains(fileName);
    }

    private static boolean isCodeLine(String line) {
        String trimmed = line == null ? "" : line.trim();
        return !trimmed.isBlank()
                && !trimmed.startsWith("*")
                && !trimmed.startsWith("//")
                && !trimmed.startsWith("/*");
    }
}
