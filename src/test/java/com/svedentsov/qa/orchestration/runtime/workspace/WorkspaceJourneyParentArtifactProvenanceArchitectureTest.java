package com.svedentsov.qa.orchestration.runtime.workspace;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceJourneyParentArtifactProvenanceArchitectureTest {

    @Test
    void everyProductionJourneyRereadsParentsThroughTheSameExactVerifier() throws Exception {
        for (int journey = 1; journey <= 7; journey++) {
            Path source = Path.of(
                    "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace",
                    "J" + journey + "WorkspaceJourneyExecutorConfiguration.java");
            String java = Files.readString(source);

            assertThat(java)
                    .as("J%s parent artifact verifier", journey)
                    .contains("WorkspaceJourneyParentArtifactProvenance.requireExact(");
        }
    }

    @Test
    void theGuardCoversExactlyTheSevenUserJourneys() {
        assertThat(IntStream.rangeClosed(1, 7)
                .mapToObj(index -> Path.of(
                        "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace",
                        "J" + index + "WorkspaceJourneyExecutorConfiguration.java"))
                .filter(path -> Files.isRegularFile(path)))
                .hasSize(7);
    }
}
