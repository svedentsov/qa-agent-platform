package com.svedentsov.qa.pushquality;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushSemanticProviderProductionInventoryArchitectureTest {

    private static final Path MAIN_JAVA = Path.of("src/main/java");
    private static final Pattern PROVIDER_IMPLEMENTATION = Pattern.compile(
            "implements\\s+PushSemanticProviderPort"
    );

    @Test
    void productionContainsOnlyTheRealHttpSemanticProvider()
            throws IOException {
        List<Path> implementations;
        try (Stream<Path> paths = Files.walk(MAIN_JAVA)) {
            implementations = paths
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(this::implementsProvider)
                    .map(MAIN_JAVA::relativize)
                    .toList();
        }

        assertThat(implementations).containsExactly(Path.of(
                "com/svedentsov/qa/pushquality/infrastructure/"
                        + "HttpPushSemanticProviderAdapter.java"
        ));
    }

    private boolean implementsProvider(Path path) {
        try {
            String source = Files.readString(path, StandardCharsets.UTF_8);
            return PROVIDER_IMPLEMENTATION.matcher(source).find();
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot inspect " + path, exception);
        }
    }
}
