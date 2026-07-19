package com.svedentsov.qa.orchestration.architecture;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ImprovementFeatureDeterminismBoundaryTest {

    private static final List<Path> FEATURES = List.of(
            Path.of("src/main/java/com/svedentsov/qa/orchestration/memory"),
            Path.of("src/main/java/com/svedentsov/qa/orchestration/skillcurator"),
            Path.of("src/main/java/com/svedentsov/qa/orchestration/doctor")
    );

    @Test
    void improvementFeaturesDoNotHideSystemTimeOrRandomIds() throws Exception {
        for (Path feature : FEATURES) {
            assertThat(sourceUnder(feature))
                    .doesNotContain("Instant.now()", "UUID.randomUUID()");
        }
    }

    @Test
    void stateChangingFeatureServicesReceiveTimeAndIdSources() throws Exception {
        assertThat(Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/memory/AgentExperienceMemoryService.java")))
                .contains("OrchestrationTimeSource", "OrchestrationIdSource");
        assertThat(Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/doctor/AgentDoctorService.java")))
                .contains("OrchestrationTimeSource", "OrchestrationIdSource");
        assertThat(Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/skillcurator/AgentSkillCandidateFactory.java")))
                .contains("Clock", "OrchestrationIdSource");
        assertThat(Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/skillcurator/AgentSkillCuratorService.java")))
                .contains("Clock", "OrchestrationIdSource");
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
