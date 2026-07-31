package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .Severity;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .Availability;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .BoundReferenceSnapshot;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .BrandGuide;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .CampaignObjectiveRule;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .DeliverySlaRule;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .EligibilityRule;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .ProductCatalogEntry;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .ProductOffer;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .PromotionRule;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .ReferenceSnapshot;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .ReferenceSnapshotPayload;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .TerminologyMode;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .TerminologyRule;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class PushReferenceEvaluationEngineTest {

    private static final Instant START =
            Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant END =
            Instant.parse("2027-01-01T00:00:00Z");
    private static final Instant EVALUATED_AT =
            Instant.parse("2026-07-01T00:00:00Z");
    private static final String HASH = "a".repeat(64);

    @Test
    void evaluatesEveryReferenceFamilyWithoutMintingCriticalFinding() {
        PushReferenceEvaluationEngine.EvaluationResult result =
                new PushReferenceEvaluationEngine().evaluate(
                        binding(),
                        new NormalizedContent(
                                "Лучший товар даром",
                                "Супертовар в наличии за 199 руб. "
                                        + "Скидка 30% по акции ЛЕТО. "
                                        + "Доставка бесплатно за 30 минут."
                        )
                );

        assertThat(result.findings())
                .extracting(RuleFinding::ruleCode)
                .contains(
                        "BRAND_GUIDE_FORBIDDEN_PHRASE",
                        "TERMINOLOGY_DENYLIST_MATCH",
                        "PRODUCT_AVAILABILITY_MISMATCH",
                        "PRODUCT_PRICE_MISMATCH",
                        "PROMOTION_DISCOUNT_MISMATCH",
                        "PROMOTION_QUALIFIER_MISSING",
                        "ELIGIBILITY_QUALIFIER_MISSING",
                        "CAMPAIGN_OBJECTIVE_CLAIM_NOT_ALLOWED",
                        "DELIVERY_SLA_MISMATCH",
                        "DELIVERY_FEE_MISMATCH",
                        "DELIVERY_SLA_QUALIFIER_MISSING"
                );
        assertThat(result.findings())
                .noneMatch(finding -> finding.severity()
                        == Severity.CRITICAL);
        assertThat(result.referenceEvidence())
                .isNotEmpty()
                .allMatch(evidence -> HASH.equals(
                        evidence.snapshotHash()
                ));
    }

    @Test
    void evaluatesMinimumOrderAndDeliveryFeeWithoutTreatingThemAsPrice() {
        PushReferenceEvaluationEngine.EvaluationResult result =
                new PushReferenceEvaluationEngine().evaluate(
                        binding(),
                        new NormalizedContent(
                                "Супертовар по акции ЛЕТО",
                                "Минимальный заказ от 200 руб. "
                                        + "Стоимость доставки 50 руб."
                        )
                );

        assertThat(result.findings())
                .extracting(RuleFinding::ruleCode)
                .contains(
                        "PROMOTION_MINIMUM_ORDER_MISMATCH",
                        "DELIVERY_FEE_AMOUNT_MISMATCH"
                )
                .doesNotContain("PRODUCT_PRICE_MISMATCH");
    }

    @Test
    void evaluatesPromotionProductScopeAndRequiredCta() {
        ReferenceSnapshotPayload base = payload();
        ReferenceSnapshotPayload scoped = new ReferenceSnapshotPayload(
                base.schemaVersion(),
                base.brandGuide(),
                base.terminology(),
                base.promotions(),
                List.of(
                        base.products().getFirst(),
                        new ProductCatalogEntry(
                                "product.other",
                                "Другой товар",
                                List.of(),
                                true
                        )
                ),
                base.offers(),
                base.eligibility(),
                List.of(new CampaignObjectiveRule(
                        "objective.conversion",
                        "PROMO",
                        "CONVERSION",
                        List.of("DISCOUNT"),
                        List.of("Оформить заказ")
                )),
                base.deliverySlas()
        );

        PushReferenceEvaluationEngine.EvaluationResult result =
                new PushReferenceEvaluationEngine().evaluate(
                        binding(scoped),
                        new NormalizedContent(
                                "Другой товар по акции ЛЕТО",
                                "Скидка 10%"
                        )
                );

        assertThat(result.findings())
                .extracting(RuleFinding::ruleCode)
                .contains(
                        "PROMOTION_PRODUCT_MISMATCH",
                        "CAMPAIGN_OBJECTIVE_CTA_MISSING"
                );
        assertThat(result.referenceEvidence())
                .allMatch(evidence -> evidence.factValue().length() <= 512);
    }

    @Test
    void boundsAndDeterministicallyOrdersRedactedReferenceEvidence() {
        List<TerminologyRule> terminology = IntStream.range(0, 40)
                .mapToObj(index -> new TerminologyRule(
                        "term." + index,
                        TerminologyMode.DENY,
                        "secret-%03d-unique".formatted(index),
                        "allowed-" + index,
                        Severity.MEDIUM
                ))
                .toList();
        ReferenceSnapshotPayload references =
                new ReferenceSnapshotPayload(
                        "push-reference-snapshot-v1",
                        null,
                        terminology,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of()
                );
        NormalizedContent content = new NormalizedContent(
                "Терминология",
                IntStream.range(0, 40)
                        .mapToObj(index -> "secret-%03d-unique".formatted(index))
                        .collect(java.util.stream.Collectors.joining(" "))
        );
        PushReferenceEvaluationEngine engine =
                new PushReferenceEvaluationEngine();

        PushReferenceEvaluationEngine.EvaluationResult first =
                engine.evaluate(binding(references), content);
        PushReferenceEvaluationEngine.EvaluationResult second =
                engine.evaluate(binding(references), content);

        assertThat(first.referenceEvidence()).hasSize(32);
        assertThat(first.referenceEvidence())
                .isEqualTo(second.referenceEvidence());
        assertThat(first.findings()).hasSize(40);
        assertThat(first.findings())
                .flatExtracting(RuleFinding::evidence)
                .allMatch(evidence ->
                        evidence.excerptHash().matches("[0-9a-f]{64}"));
        assertThat(first.toString()).doesNotContain("secret-000-unique");
    }

    private static BoundReferenceSnapshot binding() {
        return binding(payload());
    }

    private static BoundReferenceSnapshot binding(
            ReferenceSnapshotPayload payload
    ) {
        ReferenceSnapshot snapshot = new ReferenceSnapshot(
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                "Reference fixture",
                START,
                END,
                payload,
                HASH,
                "test",
                START
        );
        return new BoundReferenceSnapshot(
                snapshot,
                "PROMO",
                "CONVERSION MOSCOW",
                EVALUATED_AT
        );
    }

    private static ReferenceSnapshotPayload payload() {
        return new ReferenceSnapshotPayload(
                "push-reference-snapshot-v1",
                new BrandGuide(
                        "brand.main",
                        "Brand",
                        "ru-RU",
                        List.of("Brand"),
                        List.of("лучший"),
                        List.of("CLEAR")
                ),
                List.of(new TerminologyRule(
                        "term.free",
                        TerminologyMode.DENY,
                        "даром",
                        "бесплатно",
                        Severity.MEDIUM
                )),
                List.of(new PromotionRule(
                        "promotion.summer",
                        List.of("ЛЕТО"),
                        List.of("PROMO"),
                        START,
                        END,
                        BigDecimal.TEN,
                        10_000L,
                        "RUB",
                        List.of("product.main"),
                        "eligibility.members",
                        List.of("по промокоду")
                )),
                List.of(new ProductCatalogEntry(
                        "product.main",
                        "Супертовар",
                        List.of(),
                        true
                )),
                List.of(new ProductOffer(
                        "offer.main",
                        "product.main",
                        9_900L,
                        "RUB",
                        Availability.UNAVAILABLE,
                        START,
                        END
                )),
                List.of(new EligibilityRule(
                        "eligibility.members",
                        "LOYALTY_MEMBERS",
                        List.of("PROMO"),
                        List.of("для участников"),
                        true
                )),
                List.of(new CampaignObjectiveRule(
                        "objective.conversion",
                        "PROMO",
                        "CONVERSION",
                        List.of("DISCOUNT"),
                        List.of()
                )),
                List.of(new DeliverySlaRule(
                        "sla.moscow",
                        List.of("PROMO"),
                        60,
                        9_900L,
                        "RUB",
                        List.of("MOSCOW"),
                        List.of("при наличии слота"),
                        START,
                        END
                ))
        );
    }
}
