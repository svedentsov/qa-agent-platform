package com.svedentsov.qa.pushquality.dataset;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushDatasetModuleArchitectureTest {

    private static final Path ROOT = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/dataset"
    );
    private static final Path DOMAIN = ROOT.resolve("domain");
    private static final Path APPLICATION = ROOT.resolve("application");
    private static final Path API = ROOT.resolve("api");
    private static final Path INFRASTRUCTURE = ROOT.resolve("infrastructure");

    @Test
    void moduleOwnsTheFourExplicitLayers() throws IOException {
        for (String layer : List.of("domain", "application", "api", "infrastructure")) {
            Path directory = ROOT.resolve(layer);
            assertThat(Files.isDirectory(directory)).as("%s directory", layer).isTrue();
            assertThat(javaSources(directory)).as("%s sources", layer).isNotEmpty();
            for (Path source : javaSources(directory)) {
                assertThat(Files.readString(source)).as("package %s", source)
                    .contains("package com.svedentsov.qa.pushquality.dataset." + layer);
            }
        }
    }

    @Test
    void domainRemainsIndependentOfOuterLayersAndReactiveFrameworks()
        throws IOException {
        for (Path source : javaSources(DOMAIN)) {
            String content = Files.readString(source);
            assertThat(content).as("domain source %s", source.getFileName())
                .doesNotContain(
                    "com.svedentsov.qa.pushquality.dataset.application",
                    "com.svedentsov.qa.pushquality.dataset.api",
                    "com.svedentsov.qa.pushquality.dataset.infrastructure",
                    "org.springframework",
                    "reactor."
                );
        }
    }

    @Test
    void applicationAndApiDoNotReachAcrossTheirOwnedBoundaries()
        throws IOException {
        assertDoesNotReference(
            APPLICATION,
            "com.svedentsov.qa.pushquality.dataset.api",
            "com.svedentsov.qa.pushquality.dataset.infrastructure",
            "org.springframework.r2dbc.core.DatabaseClient"
        );
        assertDoesNotReference(
            API,
            "com.svedentsov.qa.pushquality.dataset.infrastructure",
            "org.springframework.r2dbc.core.DatabaseClient",
            "PostgresPushDataset"
        );
        assertDoesNotReference(
            INFRASTRUCTURE,
            "com.svedentsov.qa.pushquality.dataset.api"
        );
    }

    @Test
    void databaseAdaptersImplementApplicationPortsWhileApiBoundaryStaysPersistenceFree()
        throws IOException {
        assertThat(read(INFRASTRUCTURE.resolve("PostgresPushDatasetRepository.java")))
            .contains("implements PushDatasetPort")
            .contains("DatabaseClient database");
        assertThat(read(INFRASTRUCTURE.resolve("PostgresPushDatasetMutationRepository.java")))
            .contains("implements PushDatasetMutationPort");
        assertThat(read(INFRASTRUCTURE.resolve("PostgresPushDatasetTestRunRepository.java")))
            .contains("implements PushDatasetTestRunPort");
        assertThat(read(INFRASTRUCTURE.resolve("PostgresPushDatasetInputProjection.java")))
            .contains("implements PushDatasetInputProjectionPort");
        assertThat(read(INFRASTRUCTURE.resolve("CanonicalPushDatasetAuditAdapter.java")))
            .contains("implements PushDatasetAuditPort");

        for (Path source : javaSources(API)) {
            String content = Files.readString(source);
            assertThat(content).as("api boundary %s", source.getFileName())
                .doesNotContain("DatabaseClient", "PostgresPushDataset");
            if (source.getFileName().toString().endsWith("Controller.java")) {
                assertThat(content).as("controller %s", source.getFileName())
                    .contains("@RestController");
            }
        }
    }

    private static void assertDoesNotReference(Path directory, String... forbidden)
        throws IOException {
        for (Path source : javaSources(directory)) {
            assertThat(Files.readString(source)).as("source %s", source.getFileName())
                .doesNotContain(forbidden);
        }
    }

    private static List<Path> javaSources(Path directory) throws IOException {
        try (Stream<Path> paths = Files.walk(directory)) {
            return paths.filter(path -> path.toString().endsWith(".java")).toList();
        }
    }

    private static String read(Path source) throws IOException {
        return Files.readString(source);
    }
}
