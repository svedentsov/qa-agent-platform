package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeLogSanitizerTest {

    private static final Pattern LOG_STATEMENT = Pattern.compile(
            "log\\.(?:trace|debug|info|warn|error)\\s*\\((?s:.*?)\\);"
    );
    private static final Pattern RAW_THROWABLE_LOG_ARGUMENT = Pattern.compile(
            "(?s),\\s*(?:error|ex|throwable|cause)\\s*\\)\\s*;?"
    );

    @Test
    void redactsSecretsInExceptionMessage() {
        String summary = AgentRuntimeLogSanitizer.errorSummary(
                new IllegalStateException("provider returned token=TOKEN_SECRET_LOG_20260630")
        );

        assertThat(summary)
                .contains("IllegalStateException")
                .contains("diagnostic=runtime-error-")
                .doesNotContain("TOKEN_SECRET_LOG_20260630");
    }

    @Test
    void usesExceptionTypeWhenMessageIsNull() {
        String summary = AgentRuntimeLogSanitizer.errorSummary(new IllegalStateException((String) null));

        assertThat(summary).startsWith("IllegalStateException [diagnostic=runtime-error-");
    }

    @Test
    void runtimeLogStatementsDoNotUseRawThrowableMessages() throws IOException {
        Path runtimeSources = Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime");
        List<String> violations = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(runtimeSources)) {
            paths.filter(path -> path.toString().endsWith(".java"))
                    .forEach(path -> collectUnsafeLogStatements(path, violations));
        }

        assertThat(violations)
                .as("runtime-логи должны использовать AgentRuntimeLogSanitizer вместо raw Throwable/error.getMessage")
                .isEmpty();
    }

    private void collectUnsafeLogStatements(Path path, List<String> violations) {
        try {
            String source = Files.readString(path, StandardCharsets.UTF_8);
            Matcher matcher = LOG_STATEMENT.matcher(source);
            while (matcher.find()) {
                String statement = matcher.group();
                if (statement.contains(".getMessage()") || RAW_THROWABLE_LOG_ARGUMENT.matcher(statement).find()) {
                    violations.add(path + ": " + compact(statement));
                }
            }
        } catch (IOException error) {
            violations.add(path + ": " + AgentRuntimeLogSanitizer.errorSummary(error));
        }
    }

    private String compact(String statement) {
        return statement.replaceAll("\\s+", " ").trim();
    }
}
