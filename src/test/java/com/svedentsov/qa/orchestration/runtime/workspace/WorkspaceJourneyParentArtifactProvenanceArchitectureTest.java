package com.svedentsov.qa.orchestration.runtime.workspace;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceJourneyParentArtifactProvenanceArchitectureTest {

    @Test
    void everyProductionJourneyRereadsParentsThroughTheSameExactVerifier() throws Exception {
        for (int journey : List.of(1, 2, 3, 5, 6, 7)) {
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
    void theGuardCoversExactlyTheSixSupportedUserJourneys() {
        assertThat(List.of(1, 2, 3, 5, 6, 7).stream()
                .map(index -> Path.of(
                        "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace",
                        "J" + index + "WorkspaceJourneyExecutorConfiguration.java"))
                .filter(path -> Files.isRegularFile(path)))
                .hasSize(6);
    }
}
