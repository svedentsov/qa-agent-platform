package com.svedentsov.qa.pushquality.application.scoring;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.DisplayBand;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.EvaluatorWeight;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreFormulaSnapshot;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreGroup;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreState;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

final class PushNumericScoreAggregationSupport {
    static final int INTERNAL_SCALE = 12;
    static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    /** Uses the project's nearest-rank convention for P50/P95/P99. */
    static BigDecimal percentile(
        List<BigDecimal> values,
        double percentile
    ) {
        List<BigDecimal> sorted = values.stream()
            .sorted()
            .toList();
        int nearestRank = (int) Math.ceil(percentile * sorted.size());
        int index = Math.max(
            0,
            Math.min(sorted.size() - 1, nearestRank - 1)
        );
        return sorted.get(index);
    }
    static ScoreState state(
        BigDecimal applicable,
        BigDecimal completed,
        BigDecimal coverage,
        BigDecimal minimumCoverage,
        boolean suppressScore
    ) {
        if (applicable.signum() == 0 || completed.signum() == 0) {
            return ScoreState.UNAVAILABLE;
        }
        if (suppressScore || coverage.compareTo(minimumCoverage) < 0) {
            return ScoreState.INCOMPLETE;
        }
        return ScoreState.COMPLETE;
    }

    static DisplayBand band(
        ScoreFormulaSnapshot formula,
        BigDecimal score
    ) {
        return formula.definition().displayBands().stream()
            .filter(candidate -> score.compareTo(
                candidate.lowerInclusive()
            ) >= 0)
            .filter(candidate -> score.compareTo(
                candidate.upperExclusive()
            ) < 0 || score.compareTo(BigDecimal.ONE) == 0
                && candidate.upperExclusive().compareTo(BigDecimal.ONE) == 0)
            .findFirst()
            .orElseThrow(() -> new IllegalStateException(
                "score formula display bands do not cover the score"
            ));
    }
    static String localBandCode(
        ScoreFormulaSnapshot formula,
        PushScoreFormulaContracts.ScoreBandScope scope,
        String target,
        BigDecimal score
    ) {
        return formula.definition().scoreBandOverrides().stream()
            .filter(override -> override.scope() == scope)
            .filter(override -> override.target().equals(target))
            .findFirst()
            .map(override -> override.bandCode(score))
            .orElseGet(() -> band(formula, score).bandCode());
    }

    static ScoreGroup group(
        ScoreFormulaSnapshot formula,
        String groupId
    ) {
        return formula.definition().groups().stream()
            .filter(group -> group.groupId().equals(groupId))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException(
                "formula evaluator references an unknown group"
            ));
    }
    static BigDecimal configuredWeight(
        ScoreFormulaSnapshot formula,
        EvaluatorWeight evaluator
    ) {
        if (evaluator.groupId() == null) {
            return percent(evaluator.weight());
        }
        return percent(group(formula, evaluator.groupId()).weight())
            .multiply(percent(evaluator.weight()));
    }

    static boolean isEffectiveParticipant(
        ScoreFormulaSnapshot formula,
        EvaluatorWeight evaluator
    ) {
        if (!isEffectivelyEnabled(formula, evaluator)) {
            return false;
        }
        if (!Boolean.TRUE.equals(evaluator.participatesInCalculation())) {
            return false;
        }
        return evaluator.groupId() == null
            || Boolean.TRUE.equals(group(formula, evaluator.groupId())
                .participatesInCalculation());
    }

    static boolean isEffectivelyEnabled(
        ScoreFormulaSnapshot formula,
        EvaluatorWeight evaluator
    ) {
        return formula.definition().isEnabled(evaluator)
            && (evaluator.groupId() == null
                || formula.definition().isEnabled(group(
                    formula,
                    evaluator.groupId()
                )));
    }
    static BigDecimal percent(int value) {
        return BigDecimal.valueOf(value).divide(
            ONE_HUNDRED,
            INTERNAL_SCALE,
            RoundingMode.UNNECESSARY
        );
    }

    static BigDecimal divide(
        BigDecimal numerator,
        BigDecimal denominator
    ) {
        return numerator.divide(
            denominator,
            INTERNAL_SCALE,
            RoundingMode.HALF_UP
        );
    }

    static BigDecimal canonical(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal normalized = value.stripTrailingZeros();
        if (normalized.scale() > INTERNAL_SCALE) {
            normalized = normalized.setScale(
                INTERNAL_SCALE,
                RoundingMode.HALF_UP
            ).stripTrailingZeros();
        }
        return normalized;
    }

}
