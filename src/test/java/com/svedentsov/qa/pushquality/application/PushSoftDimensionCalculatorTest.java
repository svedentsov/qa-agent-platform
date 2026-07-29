package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .ProviderLimitProfile;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .Severity;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.BREVITY;
import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.CLARITY;
import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.LANGUAGE_STYLE;
import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.TITLE_BODY_COMPLEMENTARITY;
import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.TITLE_BODY_CONSISTENCY;
import static org.assertj.core.api.Assertions.assertThat;

class PushSoftDimensionCalculatorTest {

    @Test
    void calculatesAllFiveDimensionsForClearContent() {
        Map<String, BigDecimal> scores = calculate(
                "Заказ готов к выдаче",
                "Заберите его в пункте на Лесной улице до 20:00."
        );

        assertThat(scores).containsOnlyKeys(
                CLARITY,
                BREVITY,
                TITLE_BODY_CONSISTENCY,
                TITLE_BODY_COMPLEMENTARITY,
                LANGUAGE_STYLE
        );
        assertThat(scores.values())
                .allSatisfy(value -> assertThat(value)
                        .isEqualByComparingTo("100"));
    }

    @Test
    void lowersClarityAndStyleForUnresolvedPressureMessage() {
        Map<String, BigDecimal> scores = calculate(
                "Сделайте это",
                "Сделайте это прямо сейчас — вы обязаны купить это."
        );

        assertThat(scores.get(CLARITY)).isEqualByComparingTo("55");
        assertThat(scores.get(LANGUAGE_STYLE))
                .isEqualByComparingTo("60");
        assertThat(scores.values()).anySatisfy(value ->
                assertThat(value).isLessThan(BigDecimal.valueOf(100)));
    }

    @Test
    void lowersConsistencyForTemporalAndPercentageConflicts() {
        Map<String, BigDecimal> temporal = calculate(
                "Скидка начнётся завтра",
                "Скидка закончилась вчера — предложение недоступно."
        );
        Map<String, BigDecimal> percentage = calculate(
                "Скидка 30%",
                "Оформите заказ со скидкой 15%."
        );

        assertThat(temporal.get(TITLE_BODY_CONSISTENCY))
                .isEqualByComparingTo("40");
        assertThat(percentage.get(TITLE_BODY_CONSISTENCY))
                .isEqualByComparingTo("40");
    }

    @Test
    void lowersComplementarityForRepeatedTitle() {
        Map<String, BigDecimal> scores = calculate(
                "Скидка 90% гарантирована",
                "Скидка 90% гарантирована. Скидка 90% гарантирована."
        );

        assertThat(scores.get(TITLE_BODY_COMPLEMENTARITY))
                .isEqualByComparingTo("35");
    }

    @Test
    void lowersBrevityAndStyleForLongOrNoisyContent() {
        Map<String, BigDecimal> longContent = calculate(
                "Подробности предложения",
                "Очень длинное описание условий предложения ".repeat(8)
        );
        Map<String, BigDecimal> noisy = calculate(
                "СРОЧНО!!! ПОСЛЕДНИЙ ШАНС!!!",
                "ОФОРМИТЕ ЗАКАЗ НЕМЕДЛЕННО!!!"
        );

        assertThat(longContent.get(BREVITY))
                .isLessThan(BigDecimal.valueOf(100));
        assertThat(noisy.get(LANGUAGE_STYLE))
                .isLessThanOrEqualTo(BigDecimal.valueOf(55));
    }

    @Test
    void verifiedSemanticFindingCanOnlyLowerItsDimension() {
        Map<String, BigDecimal> baseline = calculate(
                "Новое предложение",
                "Посмотрите условия в приложении."
        );
        RuleFinding finding = finding(
                "TITLE_BODY_CONTRADICTION",
                Severity.HIGH
        );

        Map<String, BigDecimal> merged = PushSoftDimensionCalculator.merge(
                baseline,
                PushSoftDimensionCalculator.scoreCaps(List.of(finding))
        );

        assertThat(merged.get(TITLE_BODY_CONSISTENCY))
                .isEqualByComparingTo("45");
        assertThat(merged.get(CLARITY)).isEqualByComparingTo("100");
    }

    private static Map<String, BigDecimal> calculate(
            String title,
            String description
    ) {
        return PushSoftDimensionCalculator.calculate(
                new NormalizedContent(title, description),
                ProviderLimitProfile.unbounded(),
                List.of()
        );
    }

    private static RuleFinding finding(String code, Severity severity) {
        return new RuleFinding(
                code,
                "semantic-test-v1",
                severity,
                false,
                true,
                List.<RuleEvidence>of(),
                null,
                Map.of()
        );
    }
}
