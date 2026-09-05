package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushExportPorts
    .ExportRepository;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .RowDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
    .InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts
    .ExportRunContext;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushExportRowSourceDecisionPolicyTest {

    private static final String POLICY_DIGEST = "d".repeat(64);
    private static final String POLICY_SNAPSHOT_VERSION =
        "push-score-decision-policy-snapshot-v1";

    @Test
    void legacyRequiresAbsentOutcomeAndPolicyAcceptsHumanEffectiveOverride() {
        assertThatCode(() -> PushExportRowSource
            .requireDecisionPolicyLineage(legacyContext(), row(
                null,
                "PASS",
                "PASS",
                "90"
            ))).doesNotThrowAnyException();
        assertThatCode(() -> PushExportRowSource
            .requireDecisionPolicyLineage(policyContext(), row(
                outcome(POLICY_SNAPSHOT_VERSION, POLICY_DIGEST),
                "PASS",
                "REVIEW",
                "90"
            ))).doesNotThrowAnyException();

        assertThatThrownBy(() -> PushExportRowSource
            .requireDecisionPolicyLineage(legacyContext(), row(
                outcome(POLICY_SNAPSHOT_VERSION, POLICY_DIGEST),
                "PASS",
                "PASS",
                "90"
            )))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("decision policy lineage");
    }

    @Test
    void policyAcceptsCanonicalUnavailableScoreProvenance() {
        assertThatCode(() -> PushExportRowSource
            .requireDecisionPolicyLineage(policyContext(), row(
                unavailableOutcome(),
                "REVIEW",
                "REVIEW",
                "0"
            ))).doesNotThrowAnyException();
    }

    @Test
    void policyComparesPersistedPercentageWithRuntimeRounding() {
        assertThatCode(() -> PushExportRowSource
            .requireDecisionPolicyLineage(policyContext(), row(
                scoredOutcome("0.799999", Verdict.PASS),
                "PASS",
                "PASS",
                "80.000"
            ))).doesNotThrowAnyException();
    }

    @Test
    void policyRejectsMissingOrMismatchedRowLineage() {
        ExportRunContext context = policyContext();

        assertRejected(context, row(null, "PASS", "PASS", "90"));
        assertRejected(context, row(
            outcome(POLICY_SNAPSHOT_VERSION, "e".repeat(64)),
            "PASS",
            "PASS",
            "90"
        ));
        assertRejected(context, row(
            outcome(POLICY_SNAPSHOT_VERSION, POLICY_DIGEST),
            "REVIEW",
            "REVIEW",
            "90"
        ));
        assertRejected(context, row(
            outcome(POLICY_SNAPSHOT_VERSION, POLICY_DIGEST),
            "PASS",
            "PASS",
            "91"
        ));
    }

    @Test
    void commonPagingBoundaryRejectsInvalidPolicyRow() {
        ExportRepository repository = mock(ExportRepository.class);
        ExportRunContext context = policyContext();
        ExportSnapshot snapshot = new ExportSnapshot(
            context,
            List.of(),
            "f".repeat(64)
        );
        when(repository.loadRowPage(
            context.projectId(),
            context.runId(),
            0,
            PushExportReportService.ROW_PAGE_SIZE
        )).thenReturn(Mono.just(List.of(row(
            null,
            "PASS",
            "PASS",
            "90"
        ))));

        assertThatThrownBy(() -> new PushExportRowSource(repository)
            .loadRows(snapshot, 0)
            .block())
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("decision policy lineage");
    }

    private static void assertRejected(
        ExportRunContext context,
        ExportRow row
    ) {
        assertThatThrownBy(() -> PushExportRowSource
            .requireDecisionPolicyLineage(context, row))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("decision policy lineage");
    }

    private static ExportRunContext legacyContext() {
        return context(null, null);
    }

    private static ExportRunContext policyContext() {
        return context("push-score-decision-policy-v1", POLICY_DIGEST);
    }

    private static ExportRunContext context(
        String policyVersion,
        String policyDigest
    ) {
        return new ExportRunContext(
            UUID.fromString("10000000-0000-0000-0000-000000000001"),
            UUID.fromString("10000000-0000-0000-0000-000000000002"),
            "a".repeat(64),
            "AVAILABLE",
            InputSchemaSnapshot.v2(),
            1,
            1,
            47,
            "b".repeat(64),
            policyVersion,
            policyDigest
        );
    }

    private static RowDecisionProvenance outcome(
        String snapshotVersion,
        String digest
    ) {
        return RowDecisionProvenance.fromPolicyEvaluation(
            snapshotVersion,
            digest,
            new BigDecimal("0.90"),
            Verdict.PASS,
            Verdict.PASS,
            false,
            List.of(),
            List.of()
        );
    }

    private static RowDecisionProvenance unavailableOutcome() {
        return RowDecisionProvenance.fromPolicyEvaluation(
            POLICY_SNAPSHOT_VERSION,
            POLICY_DIGEST,
            null,
            null,
            Verdict.REVIEW,
            true,
            List.of(),
            List.of()
        );
    }

    private static RowDecisionProvenance scoredOutcome(
        String score,
        Verdict verdict
    ) {
        return RowDecisionProvenance.fromPolicyEvaluation(
            POLICY_SNAPSHOT_VERSION,
            POLICY_DIGEST,
            new BigDecimal(score),
            verdict,
            verdict,
            false,
            List.of(),
            List.of()
        );
    }

    private static ExportRow row(
        RowDecisionProvenance outcome,
        String systemVerdict,
        String effectiveVerdict,
        String qualityScore
    ) {
        return new ExportRow(
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            1,
            "c".repeat(64),
            "e".repeat(64),
            systemVerdict,
            effectiveVerdict,
            new BigDecimal(qualityScore),
            null,
            List.of(),
            "[]",
            List.of(),
            null,
            "REVIEW".equals(effectiveVerdict),
            47,
            "rules-v1",
            null,
            null,
            null,
            outcome
        );
    }
}
