package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticDeterministicClaimEvidenceScannerTest {

    private static final String HASH = "a".repeat(64);

    @Test
    void findsExactBoundedDiscountAndFreeDeliveryEvidence() {
        SemanticContentItem item = item(
                "Скидка 15% завтра",
                "За доставку — 0 ₽ · подробности"
        );

        var hints = PushSemanticDeterministicClaimEvidenceScanner.scan(
                item
        );

        assertThat(hints).hasSize(2);
        assertThat(hints).anySatisfy(hint -> {
            assertThat(hint.claimType()).isEqualTo(ClaimType.DISCOUNT);
            assertThat(hint.evidence().field())
                    .isEqualTo(SemanticContentField.TITLE);
            assertThat(hint.evidence().startCodePoint()).isZero();
            assertThat(hint.evidence().endCodePoint()).isEqualTo(10);
            assertThat(hint.evidence().excerpt())
                    .isEqualTo("Скидка 15%");
            assertThat(hint.normalizedLiteral()).isEqualTo("15%");
        });
        assertThat(hints).anySatisfy(hint -> {
            assertThat(hint.claimType())
                    .isEqualTo(ClaimType.FREE_DELIVERY);
            assertThat(hint.evidence().field())
                    .isEqualTo(SemanticContentField.DESCRIPTION);
            assertThat(hint.evidence().excerpt())
                    .isEqualTo("За доставку — 0 ₽");
            assertThat(hint.normalizedLiteral()).isNull();
        });
    }

    @Test
    void ignoresUnsupportedLocalesAndNearMisses() {
        SemanticContentItem nearMiss = item(
                "Цена 15% завтра",
                "Доставка по тарифу"
        );
        SemanticContentItem unsupported = new SemanticContentItem(
                nearMiss.itemRef(),
                nearMiss.contentHash(),
                "en-US",
                nearMiss.campaignType(),
                nearMiss.platformProfileVersion(),
                "Discount 15% tomorrow",
                "Free delivery",
                List.of()
        );

        assertThat(PushSemanticDeterministicClaimEvidenceScanner.scan(
                nearMiss
        )).isEmpty();
        assertThat(PushSemanticDeterministicClaimEvidenceScanner.scan(
                item("Без акции", "Небесплатная доставка")
        )).isEmpty();
        assertThat(PushSemanticDeterministicClaimEvidenceScanner.scan(
                item("Скидка 15%%", "Без изменений")
        )).isEmpty();
        assertThat(PushSemanticDeterministicClaimEvidenceScanner.scan(
                item(
                        "Без скидки 15%",
                        "Это не бесплатная доставка"
                )
        )).isEmpty();
        assertThat(PushSemanticDeterministicClaimEvidenceScanner.scan(
                unsupported
        )).isEmpty();
    }

    @Test
    void usesNfcEvidenceCoordinatesRequiredByGroundingContract() {
        SemanticContentItem decomposed = item(
                "Без изменений",
                "Доставка с нулевои\u0306 стоимостью"
        );

        var hints = PushSemanticDeterministicClaimEvidenceScanner.scan(
                decomposed
        );

        assertThat(hints).singleElement().satisfies(hint -> {
            assertThat(hint.claimType())
                    .isEqualTo(ClaimType.FREE_DELIVERY);
            assertThat(hint.evidence().startCodePoint()).isZero();
            assertThat(hint.evidence().endCodePoint()).isEqualTo(29);
            assertThat(hint.evidence().excerpt())
                    .isEqualTo("Доставка с нулевой стоимостью");
        });
    }

    private static SemanticContentItem item(
            String title,
            String description
    ) {
        return new SemanticContentItem(
                "item-1",
                HASH,
                "ru-RU",
                "PROMO",
                "android-v1",
                title,
                description,
                List.of()
        );
    }
}
