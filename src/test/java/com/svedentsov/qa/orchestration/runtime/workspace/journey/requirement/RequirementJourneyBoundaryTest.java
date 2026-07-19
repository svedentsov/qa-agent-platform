package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class RequirementJourneyBoundaryTest {

    private static final Path ROOT = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/journey/requirement");

    @Test
    void publicationHasNoTextualOrSyntheticSuccessPath() throws IOException {
        String publisher = Files.readString(ROOT.resolve("PublishRequirementChangeSetUseCase.java"));
        String contracts = Files.readString(ROOT.resolve("RequirementJourneyContracts.java"));

        assertThat(publisher)
                .contains("RequirementTmsPublisher")
                .contains("TmsServerConfirmation")
                .contains("confirmPublication")
                .doesNotContain("AgentRuntimeResult")
                .doesNotContain("completed()")
                .doesNotContain("Mono.just(true)");
        assertThat(contracts)
                .contains("NEEDS_CLARIFICATION")
                .contains("DuplicateScan")
                .contains("QualityReview")
                .contains("ChangeSet")
                .contains("PublicationReceipt");
    }

    @Test
    void sliceDoesNotDependOnRestrictedWorkspaceImplementations() throws IOException {
        String all = Files.walk(ROOT)
                .filter(path -> path.toString().endsWith(".java"))
                .map(path -> {
                    try {
                        return Files.readString(path);
                    } catch (IOException error) {
                        throw new IllegalStateException(error);
                    }
                })
                .reduce("", (left, right) -> left + right);

        assertThat(all)
                .doesNotContain("AgentTaskWorkspaceService")
                .doesNotContain("AgentTaskWorkspaceRouteFactory")
                .doesNotContain("RequirementsToTestsRouteProvider")
                .doesNotContain("runtime.workspace.execution")
                .doesNotContain("runtime.workspace.verification");
    }
}
