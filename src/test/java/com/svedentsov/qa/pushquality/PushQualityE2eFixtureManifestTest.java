package com.svedentsov.qa.pushquality;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PushQualityE2eFixtureManifestTest {

    private static final Path REPOSITORY_ROOT = Path.of("")
            .toAbsolutePath()
            .normalize();
    private static final Path E2E_ROOT = REPOSITORY_ROOT.resolve(
            "src/main/resources/frontend/e2e-real/push-quality"
    );
    private static final Pattern REMOVED_FILE_PATH = Pattern.compile(
            "(?i)(fixtures[/\\\\](?:v1|v2)|generate-large-fixture\\.ps1)"
    );
    private static final List<String> REMOVED_PATH_VARIABLES = List.of(
            "fixturePath",
            "fixtureManifestPath",
            "expectedManifestPath",
            "disposableFixturePath"
    );

    @Test
    void e2eSuiteHasNoRemovedFileFixturesOrGenerator() throws IOException {
        assertThat(Files.notExists(E2E_ROOT.resolve("fixtures/v1"))).isTrue();
        assertThat(Files.notExists(E2E_ROOT.resolve("fixtures/v2"))).isTrue();

        try (Stream<Path> files = Files.walk(E2E_ROOT)) {
            List<Path> stalePaths = files
                    .filter(Files::isRegularFile)
                    .filter(path -> REMOVED_FILE_PATH.matcher(
                            path.toString().replace('\\', '/')
                    ).find())
                    .toList();
            assertThat(stalePaths).isEmpty();
        }

        try (Stream<Path> files = Files.walk(E2E_ROOT)) {
            List<Path> staleConsumers = files
                    .filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".ts"))
                    .filter(path -> {
                        try {
                            String source = Files.readString(path);
                            return REMOVED_FILE_PATH.matcher(source).find()
                                    || REMOVED_PATH_VARIABLES.stream()
                                    .anyMatch(source::contains);
                        } catch (IOException exception) {
                            throw new IllegalStateException(
                                    "Cannot inspect E2E source: " + path,
                                    exception
                            );
                        }
                    })
                    .toList();
            assertThat(staleConsumers).isEmpty();
        }

        String apiHelper = Files.readString(E2E_ROOT.resolve("support/apiCsv.ts"));
        assertThat(apiHelper)
                .doesNotContain("readFileSync")
                .doesNotContain("FormData")
                .doesNotContain("multipart");
    }
}
