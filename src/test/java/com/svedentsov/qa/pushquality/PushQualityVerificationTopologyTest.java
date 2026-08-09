package com.svedentsov.qa.pushquality;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-topology")
class PushQualityVerificationTopologyTest {

    private static final Path TEST_ROOT =
            Path.of("src/test/java/com/svedentsov/qa/pushquality");
    private static final String POSTGRES_TAG =
            "@Tag(\"push-quality-postgres\")";
    private static final String MIGRATION_CONTRACT_TAG =
            "@Tag(\"push-quality-migration-contract\")";
    private static final String ARCHITECTURE_TAG =
            "@Tag(\"push-quality-architecture\")";
    private static final String SOAK_TAG =
            "@Tag(\"push-quality-soak\")";
    private static final String LIVE_TAG =
            "@Tag(\"push-quality-live\")";

    @Test
    void everyVerificationSuiteIsSelectedByAStableConvention()
            throws IOException {
        List<Source> sources = sources();

        assertTaggedExactly(
                sources,
                source -> source.text().contains("PostgreSQLContainer")
                        || source.text().contains("@Testcontainers"),
                POSTGRES_TAG,
                "PostgreSQL/Testcontainers"
        );
        assertTaggedExactly(
                sources,
                source -> source.path().getFileName().toString()
                        .endsWith("MigrationContractTest.java"),
                MIGRATION_CONTRACT_TAG,
                "migration contract"
        );
        assertTaggedExactly(
                sources,
                source -> source.path().getFileName().toString()
                        .endsWith("ArchitectureTest.java"),
                ARCHITECTURE_TAG,
                "architecture"
        );
        assertOptionalTagMatchesConvention(
                sources,
                source -> source.path().getFileName().toString()
                        .endsWith("LiveTest.java"),
                LIVE_TAG
        );

        List<Source> soakSuites = tagged(sources, SOAK_TAG);
        assertThat(soakSuites)
                .as("at least one bounded soak suite must be discoverable")
                .isNotEmpty();

        List<Source> fastSuites = sources.stream()
                .filter(Source::isTest)
                .filter(source -> !source.hasAnyTag())
                .toList();
        assertThat(fastSuites)
                .as("package-convention fast suite must not be empty")
                .isNotEmpty();
    }

    private static void assertTaggedExactly(
            List<Source> sources,
            Predicate<Source> convention,
            String tag,
            String description
    ) {
        List<Path> conventional = sources.stream()
                .filter(Source::isTest)
                .filter(convention)
                .map(Source::path)
                .sorted()
                .toList();
        List<Path> tagged = tagged(sources, tag).stream()
                .map(Source::path)
                .sorted()
                .toList();

        assertThat(conventional)
                .as("%s convention must discover at least one suite", description)
                .isNotEmpty();
        assertThat(tagged)
                .as("%s tag must select every and only conventional suite", description)
                .containsExactlyElementsOf(conventional);
    }

    private static List<Source> tagged(List<Source> sources, String tag) {
        return sources.stream()
                .filter(Source::isTest)
                .filter(source -> source.text().contains(tag))
                .toList();
    }

    private static void assertOptionalTagMatchesConvention(
            List<Source> sources,
            Predicate<Source> convention,
            String tag
    ) {
        List<Path> conventional = sources.stream()
                .filter(Source::isTest)
                .filter(convention)
                .map(Source::path)
                .sorted()
                .toList();
        List<Path> tagged = tagged(sources, tag).stream()
                .map(Source::path)
                .sorted()
                .toList();

        assertThat(tagged)
                .as("optional live tag must select every and only conventional suite")
                .containsExactlyElementsOf(conventional);
    }

    private static List<Source> sources() throws IOException {
        try (Stream<Path> paths = Files.walk(TEST_ROOT)) {
            return paths.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> !path.getFileName().toString().equals(
                            "PushQualityVerificationTopologyTest.java"
                    ))
                    .map(PushQualityVerificationTopologyTest::read)
                    .toList();
        }
    }

    private static Source read(Path path) {
        try {
            return new Source(path, Files.readString(path));
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read " + path, exception);
        }
    }

    private record Source(Path path, String text) {

        private boolean isTest() {
            return path.getFileName().toString().endsWith("Test.java");
        }

        private boolean hasAnyTag() {
            return text.contains(POSTGRES_TAG)
                    || text.contains(MIGRATION_CONTRACT_TAG)
                    || text.contains(ARCHITECTURE_TAG)
                    || text.contains(SOAK_TAG)
                    || text.contains(LIVE_TAG)
                    || text.contains("@Tag(\"push-quality-topology\")");
        }
    }
}
