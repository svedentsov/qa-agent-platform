package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushExportPorts
    .ExportRepository;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .BatchDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .FloorEvaluation;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .FloorEvaluationState;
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
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ReviewAction;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreFloorScope;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreThresholdOperator;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushExportSummaryWriterDecisionPolicyTest {

    @Test
    void summarizesFiredFloorsWithExactLineageAndBoundedCounts() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID evaluatorVersionId = UUID.randomUUID();
        String policyDigest = "d".repeat(64);
        FloorEvaluation floor = new FloorEvaluation(
            ScoreFloorScope.EVALUATOR,
            "CHECK_POLICY",
            evaluatorVersionId,
            new BigDecimal("0.75"),
            ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
            new BigDecimal("0.70"),
            ReviewAction.REVIEW,
            FloorEvaluationState.BREACHED,
            true,
            false
        );
        RowDecisionProvenance outcome = RowDecisionProvenance.fromPolicyEvaluation(
            "push-score-decision-policy-snapshot-v1",
            policyDigest,
            new BigDecimal("0.90"),
            Verdict.PASS,
            Verdict.REVIEW,
            false,
            List.of(floor),
            List.of()
        );
        ExportRow row = new ExportRow(
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            1,
            "a".repeat(64),
            "b".repeat(64),
            "REVIEW",
            "REVIEW",
            new BigDecimal("90"),
            "MEDIUM",
            List.of("CHECK_POLICY"),
            "[]",
            List.of(),
            null,
            true,
            47,
            "rules-v1",
            "model-profile-v1",
            "c".repeat(64),
            null,
            outcome
        );
        ExportRunContext context = new ExportRunContext(
            projectId,
            runId,
            "e".repeat(64),
            "AVAILABLE",
            InputSchemaSnapshot.v2(),
            1,
            1,
            47,
            "f".repeat(64),
            "push-score-decision-policy-v1",
            policyDigest,
            new BatchDecisionProvenance(
                "push-score-decision-policy-snapshot-v1",
                policyDigest,
                new BigDecimal("0.90"),
                new BigDecimal("0.80"),
                Verdict.WARN,
                true,
                false,
                false,
                Verdict.REVIEW
            )
        );
        ExportSnapshot snapshot = new ExportSnapshot(
            context,
            List.of(),
            "1".repeat(64)
        );
        ExportRepository repository = mock(ExportRepository.class);
        when(repository.loadRowPage(
            eq(projectId),
            eq(runId),
            eq(0),
            anyInt()
        )).thenReturn(Mono.just(List.of(row)));
        when(repository.loadRowPage(
            eq(projectId),
            eq(runId),
            eq(1),
            anyInt()
        )).thenReturn(Mono.just(List.of()));
        when(repository.findCompletedRun(runId)).thenReturn(Mono.just(context));
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        new PushExportSummaryWriter(repository).writeHumanSummary(
            snapshot,
            "2".repeat(64),
            output
        ).block();

        String text = output.toString(StandardCharsets.UTF_8);
        assertThat(text)
            .contains("schemaVersion: push-human-summary-v2")
            .contains("decisionPolicyVersion: "
                + "push-score-decision-policy-v1")
            .contains("decisionPolicyDigest: " + policyDigest)
            .contains("SCORE_BAND: 1")
            .contains("EVALUATOR_FLOOR: 1")
            .contains("EVALUATOR:CHECK_POLICY")
            .contains("evaluatorVersionId=" + evaluatorVersionId)
            .contains("minimum=0.75")
            .contains("action=REVIEW")
            .contains("state=BREACHED")
            .contains("advisory=true")
            .contains("rows=1; observedMin=0.70; observedMax=0.70")
            .contains("Решение batch policy:")
            .contains("observedScore: 0.90")
            .contains("minimumScore: 0.80")
            .contains("inheritedWorstRowVerdict: WARN")
            .contains("policyVerdict: REVIEW")
            .contains("PARTIAL_FAILURE");
    }
}
