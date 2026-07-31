package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .Availability;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .CampaignObjectiveRule;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .ProductCatalogEntry;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .ProductOffer;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .ReferenceSnapshotPayload;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushReferenceContractsTest {

    private static final Instant START =
            Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant END =
            Instant.parse("2027-01-01T00:00:00Z");

    @Test
    void rejectsOverlappingOffersForOneProduct() {
        ProductCatalogEntry product = new ProductCatalogEntry(
                "product.one",
                "Product One",
                List.of(),
                true
        );

        assertThatThrownBy(() -> payload(
                List.of(product),
                List.of(
                        offer("offer.one", START, END),
                        offer(
                                "offer.two",
                                Instant.parse("2026-06-01T00:00:00Z"),
                                Instant.parse("2027-06-01T00:00:00Z")
                        )
                ),
                List.of()
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("overlapping");
    }

    @Test
    void permitsAdjacentOfferWindows() {
        ProductCatalogEntry product = new ProductCatalogEntry(
                "product.one",
                "Product One",
                List.of(),
                true
        );

        payload(
                List.of(product),
                List.of(
                        offer("offer.one", START, END),
                        offer(
                                "offer.two",
                                END,
                                Instant.parse("2028-01-01T00:00:00Z")
                        )
                ),
                List.of()
        );
    }

    @Test
    void rejectsAmbiguousCampaignObjectiveKey() {
        CampaignObjectiveRule first = objective("objective.one");
        CampaignObjectiveRule second = objective("objective.two");

        assertThatThrownBy(() -> payload(
                List.of(),
                List.of(),
                List.of(first, second)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("objective code");
    }

    private static ProductOffer offer(
            String ref,
            Instant from,
            Instant to
    ) {
        return new ProductOffer(
                ref,
                "product.one",
                10_000L,
                "RUB",
                Availability.AVAILABLE,
                from,
                to
        );
    }

    private static CampaignObjectiveRule objective(String ref) {
        return new CampaignObjectiveRule(
                ref,
                "PROMO",
                "CONVERSION",
                List.of("PRICE"),
                List.of()
        );
    }

    private static ReferenceSnapshotPayload payload(
            List<ProductCatalogEntry> products,
            List<ProductOffer> offers,
            List<CampaignObjectiveRule> objectives
    ) {
        return new ReferenceSnapshotPayload(
                PushReferenceContracts.SCHEMA_VERSION,
                null,
                List.of(),
                List.of(),
                products,
                offers,
                List.of(),
                objectives,
                List.of()
        );
    }
}
