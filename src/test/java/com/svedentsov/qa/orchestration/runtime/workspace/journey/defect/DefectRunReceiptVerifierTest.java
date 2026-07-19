package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DefectRunReceiptVerifierTest {

    private final DefectRunReceiptVerifier verifier = new DefectRunReceiptVerifier();

    @Test
    void verifiesAnExactlyBoundOfficialRun() {
        RunBinding binding = verifier.binding(
            DefectJourneyTestFixtures.SCOPE,
            RunPurpose.ORIGINAL,
            DefectJourneyTestFixtures.ORIGINAL_COMMIT,
            DefectJourneyTestFixtures.ORIGINAL_TESTS,
            DefectJourneyTestFixtures.sha("original-config"),
            DefectJourneyTestFixtures.sha("code-snapshot")
        );

        VerifiedRunReceipt receipt = verifier.verifyExisting(
            UUID.fromString("21000000-0000-0000-0000-000000000001"),
            DefectJourneyTestFixtures.SCOPE,
            DefectJourneyTestFixtures.locator("1001"),
            binding,
            DefectJourneyTestFixtures.ORIGINAL_TESTS,
            DefectJourneyTestFixtures.NOW,
            DefectJourneyTestFixtures.originalOfficial(binding)
        );

        assertThat(receipt.binding()).isEqualTo(binding);
        assertThat(receipt.receiptHash()).isEqualTo(DefectJourneyHashing.runReceiptHash(receipt));
        assertThat(receipt.observations()).anyMatch(item -> item.outcome() == TestOutcome.FAILED);
    }

    @Test
    void rejectsAnOfficialResultFromAnotherDataScope() {
        DataScope other = new DataScope(
            "tenant:other", "project:shop",
            UUID.fromString("22000000-0000-0000-0000-000000000002")
        );
        RunBinding binding = verifier.binding(
            DefectJourneyTestFixtures.SCOPE, RunPurpose.ORIGINAL,
            DefectJourneyTestFixtures.ORIGINAL_COMMIT, DefectJourneyTestFixtures.ORIGINAL_TESTS,
            DefectJourneyTestFixtures.sha("original-config"),
            DefectJourneyTestFixtures.sha("code-snapshot")
        );
        AuthoritativeRun original = DefectJourneyTestFixtures.originalOfficial(binding);
        AuthoritativeRun leaked = new AuthoritativeRun(
            original.locator(), original.binding(), original.executedTestIds(), original.observations(),
            original.outcome(), original.exitCode(), original.resultDigest(),
            List.of(DefectJourneyTestFixtures.evidence(
                other, "foreign-result", EvidenceKind.RUN_RESULT, original.resultDigest(),
                EvidenceIntegrity.VERIFIED, original.fetchedAt()
            )),
            original.startedAt(), original.finishedAt(), original.fetchedAt()
        );

        assertThatThrownBy(() -> verifier.verifyExisting(
            UUID.fromString("23000000-0000-0000-0000-000000000003"),
            DefectJourneyTestFixtures.SCOPE,
            original.locator(), binding, DefectJourneyTestFixtures.ORIGINAL_TESTS,
            DefectJourneyTestFixtures.NOW, leaked
        ))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("RUN_RESULT_EVIDENCE_INVALID");
    }

    @Test
    void rejectsAStartedRunThatExecutedAnotherSet() {
        RunBinding binding = verifier.binding(
            DefectJourneyTestFixtures.SCOPE, RunPurpose.REPRODUCTION,
            DefectJourneyTestFixtures.ORIGINAL_COMMIT,
            List.of(DefectJourneyTestFixtures.ORDERS_TEST),
            DefectJourneyTestFixtures.sha("repro-config"),
            DefectJourneyTestFixtures.sha("recipe")
        );
        RunStartRequest request = verifier.request(
            UUID.fromString("24000000-0000-0000-0000-000000000004"),
            "reproduce:j3:test",
            binding,
            List.of(DefectJourneyTestFixtures.ORDERS_TEST),
            new RunExecutionSpec(
                "junit5:orders",
                DefectJourneyTestFixtures.sha("reproduction-environment"),
                DefectJourneyTestFixtures.sha("reproduction-inputs")
            ),
            DefectJourneyTestFixtures.NOW.plusSeconds(20)
        );
        RunStartHandle handle = new RunStartHandle(
            DefectJourneyTestFixtures.locator("2001"), binding.bindingHash(),
            request.requestedAt().plusSeconds(1)
        );
        AuthoritativeRun official = DefectJourneyTestFixtures.officialForRequest(
            request, handle.locator(), handle.acceptedAt()
        );
        AuthoritativeRun altered = new AuthoritativeRun(
            official.locator(), official.binding(),
            List.of(DefectJourneyTestFixtures.HEALTH_TEST),
            List.of(DefectJourneyTestFixtures.passedObservation(
                DefectJourneyTestFixtures.HEALTH_TEST, "altered", 1, official.finishedAt()
            )),
            RunOutcome.PASSED, 0, official.resultDigest(), official.evidence(),
            official.startedAt(), official.finishedAt(), official.fetchedAt()
        );

        assertThatThrownBy(() -> verifier.verifyStarted(
            UUID.fromString("25000000-0000-0000-0000-000000000005"),
            DefectJourneyTestFixtures.SCOPE, request, handle, altered
        ))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("RUN_EXECUTED_TEST_SET_MISMATCH");
    }
}
