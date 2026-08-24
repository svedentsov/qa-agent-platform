package com.svedentsov.qa.pushquality.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;

import static com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.coProblemRate;
import static com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.jaccard;
import static com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.lift;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushProblemAssociationContractsTest {

    @Test
    void formulasUseOneExplicitEligibleDenominator() {
        assertThat(jaccard(4, 4)).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(jaccard(0, 8)).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(coProblemRate(3, 12))
            .isEqualByComparingTo(new BigDecimal("0.25"));
        assertThat(lift(2, 4, 5, 10))
            .isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    void undefinedMetricsRemainNullInsteadOfMasqueradingAsZero() {
        assertThat(jaccard(0, 0)).isNull();
        assertThat(coProblemRate(0, 0)).isNull();
        assertThat(lift(0, 0, 3, 10)).isNull();
        assertThat(lift(0, 3, 0, 10)).isNull();
        assertThat(lift(0, 3, 3, 0)).isNull();
    }

    @Test
    void pairFactsRequireCanonicalOrdinalsAndSharedCounts() {
        var valid = new PushProblemAssociationContracts.PairFacts(
            1,
            2,
            12,
            5,
            4,
            3,
            6,
            2,
            Instant.parse("2026-08-29T09:00:00Z")
        );

        assertThat(valid.leftOrdinal()).isLessThan(valid.rightOrdinal());
        assertThatThrownBy(() -> new PushProblemAssociationContracts.PairFacts(
            2,
            1,
            12,
            5,
            4,
            3,
            6,
            2,
            null
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("canonical upper triangle");
        assertThatThrownBy(() -> new PushProblemAssociationContracts.PairFacts(
            1,
            2,
            4,
            5,
            4,
            3,
            6,
            2,
            null
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("eligible denominator");
    }

    @Test
    void requestRejectsInvalidRangesAndUnsupportedPopulationFilters() {
        Instant from = Instant.parse("2026-08-01T00:00:00Z");
        Instant to = Instant.parse("2026-08-29T00:00:00Z");

        assertThatThrownBy(() -> new PushProblemAssociationContracts.AssociationRequest(
            from,
            to,
            null,
            null,
            null,
            Set.of("INCREMENTAL"),
            Set.of(),
            10,
            3,
            true
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("runTypes");
        assertThatThrownBy(() -> new PushProblemAssociationContracts.AssociationRequest(
            from,
            to,
            null,
            null,
            null,
            Set.of(),
            Set.of(),
            0,
            3,
            true
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("minimumSupportRows");
    }
}
