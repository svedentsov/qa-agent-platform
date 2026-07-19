package com.svedentsov.qa.orchestration.architecture;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ImprovementInputBoundaryArchitectureTest {

    private static final List<Path> FEATURES = List.of(
            Path.of("src/main/java/com/svedentsov/qa/orchestration/memory"),
            Path.of("src/main/java/com/svedentsov/qa/orchestration/skillcurator"),
            Path.of("src/main/java/com/svedentsov/qa/orchestration/doctor")
    );

    @Test
    void improvementFeaturesUseNeutralRunEvidenceInsteadOfRuntimeTrajectoryStorage() throws Exception {
        for (Path feature : FEATURES) {
            assertThat(importsUnder(feature))
                    .noneMatch(line -> line.contains(".runtime.trajectory."));
            assertThat(sourceUnder(feature))
                    .doesNotContain(
                            "AgentRuntimeTrajectoryRepository",
                            "AgentRuntimeTrajectoryService",
                            "AgentRuntimeTrajectory"
                    );
        }
    }

    @Test
    void completedRunReadsAreOwnedByTheSharedNeutralPort() throws Exception {
        List<Path> readers = List.of(
                Path.of("src/main/java/com/svedentsov/qa/orchestration/memory/AgentExperienceMemoryService.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/skillcurator/AgentSkillCuratorService.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/doctor/AgentDoctorService.java")
        );
        for (Path reader : readers) {
            assertThat(Files.readString(reader))
                    .contains("CompletedRunEvidenceQueryPort")
                    .doesNotContain("AgentRuntimeTrajectory");
        }
    }

    @Test
    void neutralRunEvidenceContractDoesNotImportRuntimeImplementations() throws Exception {
        assertThat(importsUnder(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/improvement/contract")))
                .noneMatch(line -> line.contains(".orchestration.runtime."));
    }

    @Test
    void featureJsonFacadesAndStoreDelegateToOneCodec() throws Exception {
        List<Path> files = List.of(
                Path.of("src/main/java/com/svedentsov/qa/orchestration/memory/AgentExperienceJson.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/doctor/AgentDoctorJson.java"),
                Path.of("src/main/java/com/svedentsov/qa/orchestration/skillcurator/AgentSkillCuratorStore.java")
        );
        for (Path file : files) {
            String source = Files.readString(file);
            assertThat(source).contains("ImprovementJsonCodec");
            assertThat(source).doesNotContain(".readValue(", ".writeValueAsString(");
        }
    }

    @Test
    void noImprovementFeatureIntroducesAnotherJsonParser() throws Exception {
        for (Path feature : FEATURES) {
            assertThat(sourceUnder(feature))
                    .doesNotContain(
                            ".readValue(",
                            ".readTree(",
                            ".writeValueAsString(",
                            "JsonParser",
                            "JsonNode"
                    );
        }
    }

    private List<String> importsUnder(Path root) throws Exception {
        try (var paths = Files.walk(root)) {
            return paths
                    .filter(path -> path.toString().endsWith(".java"))
                    .flatMap(path -> importsOf(path).stream())
                    .sorted()
                    .toList();
        }
    }

    private List<String> importsOf(Path path) {
        try {
            return Files.readAllLines(path).stream()
                    .filter(line -> line.startsWith("import "))
                    .map(line -> path + ": " + line.trim())
                    .toList();
        } catch (Exception error) {
            throw new IllegalStateException("Could not inspect " + path, error);
        }
    }

    private String sourceUnder(Path root) throws Exception {
        StringBuilder source = new StringBuilder();
        try (var paths = Files.walk(root)) {
            for (Path path : paths.filter(item -> item.toString().endsWith(".java")).sorted().toList()) {
                source.append(Files.readString(path)).append('\n');
            }
        }
        return source.toString();
    }
}
