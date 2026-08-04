package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.agentops.domain.scoring.service.HardGateEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricAggregationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricNormalizationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricThresholdEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import com.svedentsov.qa.agentops.domain.scoring.service.VerdictResolver;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .RowInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer
        .RowDuplicateSignal;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticCompletion;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushProfileRowScoringTest {

    @Test
    void forwardsSavedRowThresholdIntoGenericEvaluatorVerdict() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        PersistedRowEvaluation source = source(aggregator, rowId);
        List<EvaluatorResultEnvelope> results = List.of(
                completed("CHECK_CLARITY", 75),
                completed("CHECK_BREVITY", 75)
        );
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(results);
        when(semantic.reviewRequired()).thenReturn(false);

        PersistedRowEvaluation lower = PushProfileRowScoring.apply(
                aggregator,
                source,
                semantic,
                profile(policy(70))
        );
        PersistedRowEvaluation higher = PushProfileRowScoring.apply(
                aggregator,
                source,
                semantic,
                profile(policy(80))
        );

        assertThat(lower.decision().softScore().total())
                .isEqualByComparingTo(higher.decision().softScore().total());
        assertThat(lower.decision().verdict()).isEqualTo(Verdict.PASS);
        assertThat(higher.decision().verdict()).isEqualTo(Verdict.REVIEW);
    }

    @Test
    void applicableFailureWithoutAnyScoreCannotInheritSourcePass() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        PersistedRowEvaluation source = source(aggregator, rowId);
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(List.of(
                unavailable("CHECK_CLARITY"),
                unavailable("CHECK_BREVITY")
        ));

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
                aggregator,
                source,
                semantic,
                profile(policy(0))
        );

        assertThat(source.decision().verdict()).isEqualTo(Verdict.PASS);
        assertThat(result.decision().softScore().total())
                .isEqualByComparingTo(source.decision().softScore().total());
        assertThat(result.decision().verdict()).isEqualTo(Verdict.REVIEW);
        assertThat(result.decision().requiresHumanReview()).isTrue();
    }

    private static ProfileRuntimeSnapshot profile(ProfileScorePolicy policy) {
        ProfileRuntimeSnapshot profile = mock(ProfileRuntimeSnapshot.class);
        when(profile.managed()).thenReturn(true);
        when(profile.scorePolicy()).thenReturn(policy);
        return profile;
    }

    private static ProfileScorePolicy policy(int rowThreshold) {
        return new ProfileScorePolicy(
                Map.of(
                        "CHECK_CLARITY", 1,
                        "CHECK_BREVITY", 1
                ),
                rowThreshold,
                75,
                "REVIEW"
        );
    }

    private static PersistedRowEvaluation source(
            PushEvaluationAggregator aggregator,
            UUID rowId
    ) {
        var initial = aggregator.aggregateRow(new RowInput(
                rowId,
                List.of(),
                scores(100),
                false
        ));
        return new PersistedRowEvaluation(
                rowId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                "a".repeat(64),
                "b".repeat(64),
                "c".repeat(64),
                List.of(),
                initial,
                new RowDuplicateSignal(rowId, null, 1, null, 1),
                Instant.parse("2026-08-09T00:00:00Z")
        );
    }

    private static Map<String, BigDecimal> scores(int value) {
        BigDecimal score = BigDecimal.valueOf(value);
        return Map.of(
                PushSoftScoringAdapter.CLARITY, score,
                PushSoftScoringAdapter.BREVITY, score,
                PushSoftScoringAdapter.TITLE_BODY_CONSISTENCY, score,
                PushSoftScoringAdapter.TITLE_BODY_COMPLEMENTARITY, score,
                PushSoftScoringAdapter.LANGUAGE_STYLE, score
        );
    }

    private static EvaluatorResultEnvelope completed(
            String code,
            int score
    ) {
        return new EvaluatorResultEnvelope(
                code,
                UUID.nameUUIDFromBytes(code.getBytes(StandardCharsets.UTF_8)),
                1,
                "d".repeat(64),
                "CONTENT_QUALITY",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                EvaluatorResultStatus.COMPLETED,
                true,
                EvaluatorResultEnvelope.RESULT_SCHEMA_VERSION,
                "COMPLIANT",
                "RULE_COMPLIANT",
                BigDecimal.valueOf(score),
                null,
                null,
                "DECISION_ELIGIBLE"
        );
    }

    private static EvaluatorResultEnvelope unavailable(String code) {
        return new EvaluatorResultEnvelope(
                code,
                UUID.nameUUIDFromBytes(code.getBytes(StandardCharsets.UTF_8)),
                1,
                "d".repeat(64),
                "CONTENT_QUALITY",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                EvaluatorResultStatus.UNAVAILABLE,
                true,
                EvaluatorResultEnvelope.RESULT_SCHEMA_VERSION,
                null,
                "EVALUATOR_NOT_CALLED",
                null,
                null,
                null,
                "NOT_AVAILABLE"
        );
    }

    private static PushEvaluationAggregator aggregator() {
        MetricThresholdEvaluator thresholdEvaluator =
                new MetricThresholdEvaluator();
        ScoringEngine engine = new ScoringEngine(
                new MetricNormalizationService(),
                new MetricAggregationService(),
                new HardGateEvaluator(thresholdEvaluator),
                thresholdEvaluator,
                new VerdictResolver(
                        BigDecimal.valueOf(80),
                        BigDecimal.valueOf(65),
                        BigDecimal.ZERO
                )
        );
        return new PushEvaluationAggregator(new PushSoftScoringAdapter(engine));
    }
}
