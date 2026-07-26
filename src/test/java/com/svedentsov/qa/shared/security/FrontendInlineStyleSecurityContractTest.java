package com.svedentsov.qa.shared.security;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class FrontendInlineStyleSecurityContractTest {

    private static final Path FRONTEND_SOURCE = Path.of("src/main/resources/frontend/src");
    private static final Pattern JSX_INLINE_STYLE = Pattern.compile("\\bstyle\\s*=\\s*\\{");
    private static final Pattern DOM_STYLE_ASSIGNMENT = Pattern.compile("\\.style\\.");
    private static final long INLINE_STYLE_BASELINE = 541;

    @Test
    void inlineStyleDebtMustNotGrowWhileCspExceptionIsBeingRetired() throws IOException {
        long inlineStyleOperations;
        try (Stream<Path> files = Files.walk(FRONTEND_SOURCE)) {
            inlineStyleOperations = files
                    .filter(Files::isRegularFile)
                    .filter(FrontendInlineStyleSecurityContractTest::isTypeScriptSource)
                    .mapToLong(FrontendInlineStyleSecurityContractTest::countInlineStyleOperations)
                    .sum();
        }

        assertThat(inlineStyleOperations)
                .as("inline style operations must stay at or below the migration baseline")
                .isLessThanOrEqualTo(INLINE_STYLE_BASELINE);
    }

    private static boolean isTypeScriptSource(Path path) {
        String fileName = path.getFileName().toString();
        return fileName.endsWith(".ts") || fileName.endsWith(".tsx");
    }

    private static long countInlineStyleOperations(Path path) {
        try {
            String source = Files.readString(path, StandardCharsets.UTF_8);
            return JSX_INLINE_STYLE.matcher(source).results().count()
                    + DOM_STYLE_ASSIGNMENT.matcher(source).results().count();
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to inspect frontend source " + path, exception);
        }
    }
}
