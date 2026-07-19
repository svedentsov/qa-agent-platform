package com.svedentsov.qa.orchestration.runtime.workspace;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class J7ProductionCompositionContractTest {

    @Test
    void productionCompositionHasSixNeutralPortsDurablePauseAndStatusPublication() throws Exception {
        Path release = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/journey/release");
        String composition = Files.readString(
            release.resolve("ReleaseGateProductionConfiguration.java"));
        String executor = Files.readString(Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/"
                + "J7WorkspaceJourneyExecutorConfiguration.java"));
        String publication = Files.readString(
            release.resolve("PostgresLocalReleasePublicationGateway.java"));

        assertTrue(composition.contains("j1ReleaseEvidencePort"));
        assertTrue(composition.contains("j2ReleaseEvidencePort"));
        assertTrue(composition.contains("j3ReleaseEvidencePort"));
        assertTrue(composition.contains("j4ReleaseEvidencePort"));
        assertTrue(composition.contains("j5ReleaseEvidencePort"));
        assertTrue(composition.contains("j6ReleaseEvidencePort"));
        assertTrue(executor.contains("WorkspaceJourneyApprovalPauseException"));
        assertTrue(executor.contains("ReleaseGateApprovalCoordinator.FLOW_ID"));
        assertTrue(executor.contains("receipt().releaseAuthorized()"));
        assertTrue(publication.contains("reviewedOutcome() != exactAssessment.decision().outcome()"));
        assertFalse(publication.contains("decision().outcome() != ReleaseOutcome.GO"));
        assertFalse(composition.contains("journey.requirement"));
        assertFalse(composition.contains("journey.regression"));
        assertFalse(composition.contains("journey.defect"));
        assertFalse(composition.contains("journey.exploratory"));
        assertFalse(composition.contains("journey.security"));
        assertFalse(composition.contains("journey.testdata"));
    }
}
